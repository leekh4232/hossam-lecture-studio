package kr.hossam.lecturestudio.android.engine.lesson

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kr.hossam.lecturestudio.android.core.data.files.DocumentFiles
import kr.hossam.lecturestudio.android.core.model.IntRect
import kr.hossam.lecturestudio.android.core.model.lesson.Fault
import kr.hossam.lecturestudio.android.core.model.lesson.Lesson
import kr.hossam.lecturestudio.android.core.model.lesson.LessonException
import kr.hossam.lecturestudio.android.core.model.lesson.LessonFiles
import kr.hossam.lecturestudio.android.core.model.lesson.LessonKind
import kr.hossam.lecturestudio.android.core.model.lesson.LessonTimes
import kr.hossam.lecturestudio.android.core.model.lesson.PlaceFinder
import kr.hossam.lecturestudio.android.core.model.lesson.TimedScene
import kr.hossam.lecturestudio.android.core.model.lesson.framesOf
import kr.hossam.lecturestudio.android.core.model.lesson.open
import kr.hossam.lecturestudio.android.core.model.lesson.parseLesson
import kr.hossam.lecturestudio.android.core.model.lesson.timesOf
import kr.hossam.lecturestudio.android.engine.api.DocumentEngine
import kr.hossam.lecturestudio.android.engine.api.OpenDocument
import kr.hossam.lecturestudio.android.engine.api.OpenResult
import kr.hossam.lecturestudio.android.engine.api.OpenSource
import java.io.File
import java.io.IOException
import java.io.Reader
import java.util.UUID

/** 강의 파일을 여는 곳. 풀어 놓는 음성과 문서는 [work] 폴더에 두고 닫을 때 지움 */
class LessonOpener(
    private val files: DocumentFiles,
    private val engine: DocumentEngine,
    private val work: File,
) {
    /** 앱이 꺼져 남은 파일을 지움. 아무 강의도 열기 전에 부름 */
    fun clean() {
        work.deleteRecursively()
    }

    /**
     * [uri]의 강의를 열고 전체를 검사함(docs/LESSON.md 「검사」). lesson.json을 열었는데 든 폴더를 읽을 수 없으면
     * 사용자가 고른 [folder]를 쓰고, 그것도 없으면 null
     */
    suspend fun open(
        uri: Uri,
        folder: Uri?,
    ): OpenedLesson? {
        val own = File(work, UUID.randomUUID().toString())
        var opened: OpenedLesson? = null
        try {
            withContext(Dispatchers.IO) {
                own.mkdirs()
                val source =
                    try {
                        files.lesson(uri, folder, File(own, "copy")) ?: return@withContext
                    } catch (e: LessonException) {
                        opened = OpenedLesson(null, engine, own).apply { fail(e) }
                        return@withContext
                    }
                opened = OpenedLesson(source, engine, own).apply { check() }
            }
        } catch (e: CancellationException) {
            opened?.close()
            throw e
        } finally {
            if (opened == null) own.deleteRecursively()
        }
        return opened
    }
}

/** 영상의 크기에 맞춰 그린 쪽. [scale]은 1pt의 px */
internal class Sheet(
    val picture: Bitmap,
    val scale: Double,
)

/** 연 강의 파일. 쪽 그림과 음성은 쓸 때 하나씩 만들어 몇 개만 들고 있음(PC판 desktop/src/lesson/load.ts를 옮김) */
class OpenedLesson internal constructor(
    private val files: LessonFiles?,
    private val engine: DocumentEngine,
    private val work: File,
) : AutoCloseable {
    /** 볼 장면이 없을 만큼 잘못됐으면 null */
    var lesson: Lesson? = null
        private set
    var times = LessonTimes(emptyList(), emptyList())
        private set
    private val mutableErrors = mutableListOf<Fault>()
    private val mutableWarnings = mutableListOf<Fault>()

    /** 하나라도 있으면 재생하지도 영상을 만들지도 않음 */
    val errors: List<Fault> get() = mutableErrors
    val warnings: List<Fault> get() = mutableWarnings

    /** 영상의 장 수 */
    val frames get() = framesOf(times.total, lesson!!.video.fps)

    private var document: OpenDocument? = null
    private val renderer by lazy { document!!.renderer() }
    private val voices = Kept<Int, Voice>(AutoCloseable::close) { decode(it) }
    private val sheets = Kept<Int, Sheet>({}) { draw(it) }

    /** [scene]번째 장면의 음성. 음성이 없는 장면이면 null */
    internal suspend fun voice(scene: Int): Voice? = if (lesson!!.scenes[scene].audio == null) null else voices.get(scene)

    /** [page]쪽(1부터) */
    internal suspend fun sheet(page: Int): Sheet = sheets.get(page)

    internal fun fail(error: Exception) {
        mutableErrors += Fault(null, error.message ?: error.toString())
    }

    internal suspend fun check() {
        try {
            val text = files!!.open(LessonFiles.LESSON).use { it.readBytes().decodeToString() }
            // 문서를 읽지 못하는 까닭은 [openDocument]가 알림
            val read = parseLesson(text) { runCatching { kindOf(it) }.getOrDefault(LessonKind.PAGES) }
            mutableErrors += read.errors
            mutableWarnings += read.warnings
            lesson = read.lesson
            read.lesson?.let { check(it) }
        } catch (e: LessonException) {
            fail(e)
        } catch (e: IOException) {
            fail(e)
        }
    }

    private suspend fun check(lesson: Lesson) {
        if (lesson.document.isNotEmpty()) {
            try {
                openDocument(lesson.document)
            } catch (e: LessonException) {
                fail(LessonException("document: ${e.message}"))
            } catch (e: IOException) {
                fail(LessonException("document: ${e.message}"))
            }
        }
        times = timesOf(lesson.scenes, lesson.scenes.indices.map { lengthOf(lesson, it) })
        mutableWarnings += times.warnings
        document?.let { document -> times.scenes.forEach { place(it, document) } }
        if (errors.isEmpty() && times.total <= 0) mutableErrors += Fault(null, "강의의 길이가 0입니다")
    }

    private fun kindOf(name: String) = LessonKind.of(name) { files!!.open(name).reader().use(::startOf) }

    /** 형식을 알아볼 만큼의 앞부분. 큰 파일이 메모리를 채우지 않게 함 */
    private fun startOf(file: Reader): String {
        val text = StringBuilder()
        val part = CharArray(DEFAULT_BUFFER_SIZE)
        while (text.length < LOOKED) {
            val count = file.read(part)
            if (count < 0) break
            text.appendRange(part, 0, count)
        }
        return text.toString()
    }

    private suspend fun openDocument(name: String) {
        if (kindOf(name) != LessonKind.PAGES) {
            throw LessonException("Android판은 아직 PDF 강의만 됩니다($name). Slidev html, html, md, ipynb 강의는 지원하지 않습니다")
        }
        val copy = copy(name, "document.pdf")
        val result =
            ParcelFileDescriptor.open(copy, ParcelFileDescriptor.MODE_READ_ONLY).use { engine.open(OpenSource(it), password = null) {} }
        val opened =
            when (result) {
                is OpenResult.Opened -> result.document
                OpenResult.NeedsPassword -> throw LessonException("암호가 걸린 PDF는 쓰지 못합니다($name)")
                is OpenResult.Failed -> throw LessonException("PDF를 읽지 못했습니다($name)")
            }
        document = opened
        opened.sizesKnown.first { it >= opened.pageCount }
    }

    /** [scene]번째 장면의 음성 길이(ms) */
    private suspend fun lengthOf(
        lesson: Lesson,
        scene: Int,
    ): Double {
        val said = lesson.scenes[scene]
        val audio = said.audio ?: return said.durationMs
        try {
            return voices.get(scene).frames * 1000.0 / RATE
        } catch (e: LessonException) {
            mutableErrors += Fault(said.id, "음성: ${e.message}")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // 해독기마다 던지는 예외가 다름
            mutableErrors += Fault(said.id, "음성을 읽지 못했습니다: $audio")
        }
        return 0.0
    }

    /** 장면의 판서가 가리키는 자리를 찾음 */
    private suspend fun place(
        timed: TimedScene,
        document: OpenDocument,
    ) {
        val scene = timed.scene
        if (scene.page == 0) return
        if (scene.page > document.pageCount) {
            mutableErrors += Fault(scene.id, "${scene.page}쪽이 없습니다. 문서는 ${document.pageCount}쪽까지 있습니다")
            return
        }
        val finder: PlaceFinder = document.finder(scene.page - 1)
        for (mark in timed.ownMarks) {
            try {
                mark.place(finder)
            } catch (e: LessonException) {
                mutableErrors += Fault(scene.id, "${mark.at + 1}번째 판서: ${e.message}")
            }
        }
    }

    private suspend fun decode(scene: Int): Voice =
        withContext(Dispatchers.IO) {
            val source = copy(lesson!!.scenes[scene].audio!!, "voice")
            try {
                decodeVoice(source, File(work, "voice-$scene.pcm")) { ensureActive() }
            } finally {
                source.delete()
            }
        }

    /** 강의에 든 파일 [name]을 [to]로 베낌. 해독기와 엔진은 앞뒤로 옮겨 다니며 읽을 수 있는 파일이 필요함 */
    private fun copy(
        name: String,
        to: String,
    ): File {
        val target = File(work, to)
        files!!.open(name).use { from -> target.outputStream().use(from::copyTo) }
        return target
    }

    private suspend fun draw(page: Int): Sheet {
        val video = lesson!!.video
        val size = document!!.pageSize(page - 1)
        val scale = minOf(video.width / size.width.toDouble(), video.height / size.height.toDouble())
        val width = (size.width * scale).toInt().coerceAtLeast(1)
        val height = (size.height * scale).toInt().coerceAtLeast(1)
        val picture = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        picture.eraseColor(Color.WHITE)
        val error = renderer.render(page - 1, scale.toFloat(), IntRect(0, 0, width, height), picture, annots = true, keep = false)
        if (error != null) throw IOException("${page}쪽을 그리지 못했습니다")
        return Sheet(picture, scale)
    }

    /** 다 쓴 뒤에 부름. 쪽을 그리거나 음성을 읽는 중이면 안 됨 */
    override fun close() {
        voices.clear()
        document?.close()
        files?.close()
        work.deleteRecursively()
    }

    private companion object {
        const val LOOKED = 1024 * 1024
    }
}

/** 마지막에 쓴 몇 개만 들고 있음. 보이는 것과 다음 것, 앞의 것까지면 됨 */
private class Kept<K, V : Any>(
    private val drop: (V) -> Unit,
    private val load: suspend (K) -> V,
) {
    private val all = LinkedHashMap<K, V>()
    private val lock = Mutex()

    suspend fun get(key: K): V =
        lock.withLock {
            val value = all.remove(key) ?: load(key)
            all[key] = value
            if (all.size > MOST) all.remove(all.keys.first())?.let(drop)
            value
        }

    fun clear() {
        all.values.forEach(drop)
        all.clear()
    }

    private companion object {
        const val MOST = 3
    }
}
