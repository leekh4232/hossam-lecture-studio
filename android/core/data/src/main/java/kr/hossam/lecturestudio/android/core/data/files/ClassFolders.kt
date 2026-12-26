package kr.hossam.lecturestudio.android.core.data.files

import kr.hossam.lecturestudio.android.core.model.classroom.CLASS_BYTES
import kr.hossam.lecturestudio.android.core.model.classroom.CLASS_FRAMES
import kr.hossam.lecturestudio.android.core.model.classroom.ClassCut
import kr.hossam.lecturestudio.android.core.model.classroom.ClassHead
import kr.hossam.lecturestudio.android.core.model.classroom.ClassNote
import kr.hossam.lecturestudio.android.core.model.classroom.classLessonOf
import kr.hossam.lecturestudio.android.core.model.classroom.classNotesOf
import kr.hossam.lecturestudio.android.core.model.classroom.classWavHeader
import kr.hossam.lecturestudio.android.core.model.classroom.toLine
import kr.hossam.lecturestudio.android.core.model.lesson.LessonFiles
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

// 수업을 저장하는 강의 폴더(docs/LESSON.md 「수업을 강의로 저장하기」). 녹음과 들은 것을 들어오는 대로 적어 두고,
// 끝난 뒤 장면마다 잘라 강의를 만듦. 앱이 꺼졌으면 다음에 켤 때 같은 것에서 만듦

/** 강의 폴더가 다 될 때까지 있는 것 */
private const val PARTS = "recording"
private const val SOUND = "sound.pcm"
private const val NOTES = "notes.jsonl"

/** 마무리를 시작했다는 표시. 마무리하면 [PARTS]와 함께 사라짐 */
private const val TRIED = "tried"

/** 수업하는 동안 적는 녹음과 들은 것 */
class ClassParts internal constructor(
    folder: File,
    head: ClassHead,
) : Closeable {
    private val sound = FileOutputStream(File(folder, "$PARTS/$SOUND")).buffered(SOUND_BUFFER)
    private val notes = FileOutputStream(File(folder, "$PARTS/$NOTES"))

    init {
        write(head.toLine())
    }

    /** 한 스레드에서만 부름 */
    fun note(note: ClassNote) = write(note.toLine())

    private fun write(line: String) = notes.write("$line\n".toByteArray())

    /** [samples]의 [from]부터 [count]개. 한 번에 한 스레드에서만 부름 */
    fun sound(
        samples: ShortArray,
        from: Int,
        count: Int,
    ) {
        val bytes = ByteBuffer.allocate(count * CLASS_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        bytes.asShortBuffer().put(samples, from, count)
        sound.write(bytes.array())
    }

    override fun close() {
        notes.use { sound.close() }
    }

    private companion object {
        /** 0.1초 남짓. 앱이 꺼지면 이만큼까지 잃음 */
        const val SOUND_BUFFER = 16 * 1024
    }
}

/** 수업의 강의 폴더를 만들고 마무리함. 모두 IO 스레드에서 부름 */
class ClassFolders(
    private val storage: SharedStorage,
    /** 마무리하지 않은 폴더의 자리를 한 줄에 하나씩 적어 두는 파일 */
    private val list: File,
) {
    /** 앱을 지우면 강의도 함께 사라지는 자리인지 */
    val isPrivate get() = !storage.supported

    /** 마무리하지 않은 수업의 폴더. 먼저 한 것부터 */
    val left: List<File> get() = if (list.exists()) list.readLines().map(::File) else emptyList()

    /** 강의가 놓일 저장소의 남은 자리 */
    fun space(): Long = generateSequence(storage.lectures) { it.parentFile }.first { it.exists() }.usableSpace

    /** [title]의 새 강의 폴더. 이름이 겹치면 (2), (3)을 붙임. 이때부터 앱이 꺼지면 [finish]가 마무리함 */
    fun create(title: String): File {
        val top = storage.lectures
        top.mkdirs()
        val folder =
            (1..MOST_SAME).asSequence().map { File(top, if (it == 1) title else "$title ($it)") }.firstOrNull { it.mkdir() }
                ?: throw IOException("cannot create the folder")
        list.appendText("${folder.path}\n")
        if (!File(folder, PARTS).mkdir()) throw IOException("cannot create the folder")
        return folder
    }

    fun open(
        folder: File,
        head: ClassHead,
    ) = ClassParts(folder, head)

    /**
     * 끝났거나 앱이 꺼져 멈춘 수업의 [folder]를 강의로 만들고 그 lesson.json을 돌려줌. 담긴 것이 없으면 null.
     * lesson.json은 음성을 다 만든 뒤에 쓰고, 녹음은 그 뒤에만 지움. 도중에 막히면 던지고 다시 할 수 있음([hasTried])
     */
    fun finish(folder: File): File? {
        val parts = File(folder, PARTS)
        // 그 사이에 사용자가 옮겼거나 지웠음
        if (!parts.isDirectory) {
            forget(folder)
            return null
        }
        File(parts, TRIED).createNewFile()
        val sound = File(parts, SOUND)
        val total = sound.length() / CLASS_BYTES / CLASS_FRAMES
        if (total == 0L) {
            drop(folder)
            return null
        }
        val made =
            File(parts, NOTES).useLines(block = ::classNotesOf)?.let { (head, notes) -> classLessonOf(head, notes, total) }
                ?: throw IOException("nothing was told of the class")
        for (cut in made.cuts) cutOut(sound, cut, File(folder, cut.file))
        val lesson = File(folder, LessonFiles.LESSON)
        write(lesson) { out -> out.bufferedWriter().also(made::writeTo).flush() }
        forget(folder)
        parts.deleteRecursively()
        storage.scan(lesson)
        return lesson
    }

    /** 이미 마무리해 보다가 막혔거나 앱이 꺼졌는지. 앱을 켤 때마다 같은 자리에서 다시 꺼지지 않게 봄 */
    fun hasTried(folder: File) = File(folder, "$PARTS/$TRIED").exists()

    /** 시작하지 못했거나 소리가 하나도 없는 수업의 폴더를 지움. 녹음이 있으면 두고, 다음에 마무리함 */
    fun drop(folder: File) {
        if (File(folder, "$PARTS/$SOUND").length() > 0) return
        folder.deleteRecursively()
        forget(folder)
    }

    private fun forget(folder: File) {
        val rest = left - folder
        if (rest.isEmpty()) list.delete() else write(list) { out -> out.write(rest.joinToString("") { "$it\n" }.toByteArray()) }
    }

    /** 강의와 녹음이 쓰는 크기 */
    fun sizeOf(folder: File): Long = folder.walkTopDown().sumOf { it.length() }

    private fun cutOut(
        sound: File,
        cut: ClassCut,
        to: File,
    ) {
        to.parentFile?.mkdirs()
        val bytes = CLASS_FRAMES.toLong() * CLASS_BYTES
        val length = (cut.to - cut.from) * bytes
        RandomAccessFile(sound, "r").use { input ->
            input.seek(cut.from * bytes)
            write(to) { out ->
                out.write(classWavHeader(length.toInt()))
                val buffer = ByteArray(COPY_BYTES)
                var rest = length
                while (rest > 0) {
                    val count = input.read(buffer, 0, minOf(rest, buffer.size.toLong()).toInt())
                    if (count < 0) throw IOException("the sound is short")
                    out.write(buffer, 0, count)
                    rest -= count
                }
            }
        }
    }

    /** 다 쓴 뒤에만 [file]이 되게 함 */
    private fun write(
        file: File,
        block: (FileOutputStream) -> Unit,
    ) {
        val fresh = File(file.path + ".tmp")
        FileOutputStream(fresh).use {
            block(it)
            it.fd.sync()
        }
        if (!fresh.renameTo(file)) throw IOException("cannot rename the file")
    }

    private companion object {
        const val MOST_SAME = 9999
        const val COPY_BYTES = 256 * 1024
    }
}
