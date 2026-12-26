package kr.hossam.lecturestudio.android.core.data.files

import android.net.Uri
import kr.hossam.lecturestudio.android.core.model.lesson.LessonException
import kr.hossam.lecturestudio.android.core.model.lesson.LessonFiles
import kr.hossam.lecturestudio.android.core.model.lesson.PackedLesson
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

// 고친 강의 파일의 저장(docs/LESSON.md 「장면 편집」). 새 파일을 다 쓰고 확인한 뒤에 바꿔 넣어, 어느 때 멈춰도 원래 것이 남음

/** 연 때의 강의 파일. 그 뒤에 다른 프로그램이 고쳤는지 볼 때 씀 */
data class LessonStamp(
    val lesson: String,
    /** `.lecture`의 크기와 고친 때. 폴더면 보지 않음 */
    val size: Long = 0,
    val modifiedAt: Long = 0,
)

sealed interface LessonSaved {
    data class Done(
        val stamp: LessonStamp,
    ) : LessonSaved

    /** 연 뒤에 다른 프로그램이 고쳤음. 아무것도 쓰지 않음 */
    data object Changed : LessonSaved

    /** 바꿔 넣을 수 있는 실제 파일이 아님. 다른 이름으로 저장해야 함 */
    data object NoPlace : LessonSaved

    /** 쓰지 못했음. 원래 것은 그대로임 */
    data object Failed : LessonSaved
}

/** 고친 강의를 저장하는 곳 */
class LessonSaving(
    private val files: DocumentFiles,
    private val storage: SharedStorage,
) {
    /** [uri]의 강의를 [lesson]으로 읽기 직전의 크기와 고친 때 */
    fun stamp(uri: Uri): LessonStamp = storage.fileOf(uri)?.let { LessonStamp("", it.length(), it.lastModified()) } ?: LessonStamp("")

    /** [stamp]가 연 때와 같으면 [text]로 바꿔 넣음. [force]면 달라도 넣음 */
    fun save(
        uri: Uri,
        text: String,
        stamp: LessonStamp,
        force: Boolean,
    ): LessonSaved {
        val file = storage.fileOf(uri)?.takeIf { it.isFile } ?: return LessonSaved.NoPlace
        if (file.parentFile?.canWrite() != true) return LessonSaved.NoPlace
        val saved = replaceLesson(file, text, stamp.takeUnless { force })
        if (saved is LessonSaved.Done) storage.scan(file)
        return saved
    }

    /**
     * 강의 전체를 [text]로 고쳐 저장 창에서 고른 [target]에 `.lecture`로 묶음. 앱 안의 [work] 폴더에 다 만든 뒤에만 [target]을 건드림.
     * 저장 창은 이미 있는 파일도 고를 수 있으므로, 쓰지 못하면 쓰기 전에 비어 있던 [target]만 지우고 거짓
     */
    fun saveAs(
        uri: Uri,
        picked: Uri?,
        text: String,
        target: Uri,
        work: File,
    ): Boolean {
        val isNew = files.isEmpty(target)
        val made = File(work, "made")
        val done =
            try {
                work.mkdirs()
                files.lesson(uri, picked, File(work, "spare"))?.use { lesson ->
                    FileOutputStream(made).use { out ->
                        when (lesson) {
                            is PackedLesson -> lesson.repack(text.encodeToByteArray(), out)
                            is FolderLesson -> lesson.pack(text.encodeToByteArray(), out)
                            else -> throw IOException("unknown lesson")
                        }
                    }
                    // 상한을 넘은 묶음은 다시 열 수 없음
                    if (lessonIn(made, packed = true) != text) throw IOException("differs after writing")
                } != null &&
                    files.write(target, keep = 0, made) == Written.Done
            } catch (_: IOException) {
                false
            } catch (_: LessonException) {
                false
            } finally {
                work.deleteRecursively()
            }
        if (!done && isNew) files.delete(target)
        return done
    }
}

/** 강의 파일 [file](`lesson.json`, `draft.json`, `.lecture`)을 고침. [stamp]가 있으면 그때와 같은지 먼저 봄 */
internal fun replaceLesson(
    file: File,
    text: String,
    stamp: LessonStamp?,
): LessonSaved {
    val folder = file.parentFile!!
    // 저장하다 앱이 꺼져 남은 것
    val prefix = ".${temporaryName(file.name)}."
    // 전에는 원래 이름을 넣었음
    val left = listOf(prefix, ".${file.name}.")
    folder.listFiles { it -> it.name.endsWith(TEMPORARY) && left.any(it.name::startsWith) }?.forEach { it.delete() }
    val fresh = File(folder, "$prefix${UUID.randomUUID()}$TEMPORARY")
    val packed = file.name !in LessonFiles.UNPACKED
    return try {
        val now = stampOf(file, packed)
        if (stamp != null && now != stamp.copy(size = if (packed) stamp.size else 0, modifiedAt = if (packed) stamp.modifiedAt else 0)) {
            return LessonSaved.Changed
        }
        val bytes = text.encodeToByteArray()
        if (packed) {
            write(fresh) { out -> open(file).use { it.repack(bytes, out) } }
        } else {
            keepBefore(file, fresh)
            write(fresh) { it.write(bytes) }
        }
        if (lessonIn(fresh, packed) != text) throw IOException("differs after writing")
        // 쓰는 사이에 다른 프로그램이 고쳤을 수 있음
        if (stampOf(file, packed) != now) return LessonSaved.Changed
        Files.move(fresh.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        LessonSaved.Done(stampOf(file, packed))
    } catch (_: IOException) {
        LessonSaved.Failed
    } catch (_: LessonException) {
        LessonSaved.Failed
    } finally {
        fresh.delete()
    }
}

/** 처음 저장할 때 원래 것을 옆에 남김. 이미 있으면 그대로 둠 */
private fun keepBefore(
    file: File,
    fresh: File,
) {
    val before = File(file.parentFile, if (file.name == LessonFiles.DRAFT) LessonFiles.DRAFT_BEFORE else LessonFiles.BEFORE)
    if (before.exists()) return
    write(fresh) { out -> file.inputStream().use { it.copyTo(out) } }
    try {
        Files.move(fresh.toPath(), before.toPath())
    } catch (_: FileAlreadyExistsException) {
        // 그사이에 생긴 것도 덮어쓰지 않음
    }
}

private fun write(
    file: File,
    block: (OutputStream) -> Unit,
) = FileOutputStream(file).use {
    val out = it.buffered()
    block(out)
    out.flush()
    it.fd.sync()
}

private fun open(file: File) = PackedLesson(FileInputStream(file).channel)

private fun lessonIn(
    file: File,
    packed: Boolean,
): String =
    if (packed) {
        open(file).use { it.open(listOf(LessonFiles.LESSON), LessonFiles.LESSON).readBytes().decodeToString() }
    } else {
        file.readText()
    }

private fun stampOf(
    file: File,
    packed: Boolean,
) = LessonStamp(lessonIn(file, packed), if (packed) file.length() else 0, if (packed) file.lastModified() else 0)

/** 임시 파일이 어느 파일의 것인지 가르는 짧은 이름. 원래 이름을 넣으면 긴 이름에서 저장소의 한도를 넘음 */
private fun temporaryName(name: String) =
    MessageDigest
        .getInstance("SHA-256")
        .digest(name.toByteArray())
        .toHexString()
        .take(TEMPORARY_LETTERS)

private const val TEMPORARY = ".tmp"
private const val TEMPORARY_LETTERS = 16

/** 폴더에 든 것을 모두 `.lecture`로 묶음. 이 폴더에 전에 묶어 둔 것과 지금 저장하는 파일은 뺌. [lesson]이 lesson.json을 대신하고 원래 것도 남김 */
private fun FolderLesson.pack(
    lesson: ByteArray,
    out: OutputStream,
) {
    val zip = ZipOutputStream(out.buffered())
    val all = list().filterNot { it.last().endsWith(".lecture", ignoreCase = true) }
    for (path in all) {
        zip.putNextEntry(ZipEntry(path.joinToString("/")))
        if (path == listOf(LessonFiles.LESSON)) zip.write(lesson) else open(path, path.last()).use { it.copyTo(zip) }
    }
    if (listOf(LessonFiles.BEFORE) !in all) {
        zip.putNextEntry(ZipEntry(LessonFiles.BEFORE))
        open(listOf(LessonFiles.LESSON), LessonFiles.LESSON).use { it.copyTo(zip) }
    }
    zip.finish()
    zip.flush()
}
