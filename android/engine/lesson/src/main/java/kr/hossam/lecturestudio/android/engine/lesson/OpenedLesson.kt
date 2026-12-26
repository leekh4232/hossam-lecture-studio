package kr.hossam.lecturestudio.android.engine.lesson

import android.net.Uri
import android.system.ErrnoException
import android.system.OsConstants
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kr.hossam.lecturestudio.android.core.data.files.DocumentFiles
import kr.hossam.lecturestudio.android.core.model.lesson.Fault
import kr.hossam.lecturestudio.android.core.model.lesson.Lesson
import kr.hossam.lecturestudio.android.core.model.lesson.LessonException
import kr.hossam.lecturestudio.android.core.model.lesson.LessonFiles
import kr.hossam.lecturestudio.android.core.model.lesson.LessonKind
import kr.hossam.lecturestudio.android.core.model.lesson.LessonMark
import kr.hossam.lecturestudio.android.core.model.lesson.LessonRead
import kr.hossam.lecturestudio.android.core.model.lesson.LessonScene
import kr.hossam.lecturestudio.android.core.model.lesson.LessonTimes
import kr.hossam.lecturestudio.android.core.model.lesson.LessonView
import kr.hossam.lecturestudio.android.core.model.lesson.PlaceFinder
import kr.hossam.lecturestudio.android.core.model.lesson.StagedView
import kr.hossam.lecturestudio.android.core.model.lesson.Step
import kr.hossam.lecturestudio.android.core.model.lesson.TimedScene
import kr.hossam.lecturestudio.android.core.model.lesson.chapterWarnings
import kr.hossam.lecturestudio.android.core.model.lesson.chaptersOf
import kr.hossam.lecturestudio.android.core.model.lesson.framesOf
import kr.hossam.lecturestudio.android.core.model.lesson.open
import kr.hossam.lecturestudio.android.core.model.lesson.parseLesson
import kr.hossam.lecturestudio.android.core.model.lesson.timesOf
import kr.hossam.lecturestudio.android.engine.api.DocumentEngine
import java.io.File
import java.io.IOException
import java.io.Reader
import java.util.UUID

/** 강의 파일을 여는 곳. 풀어 놓는 음성과 문서는 [work] 폴더에 두고 닫을 때 지움 */
class LessonOpener(
    private val files: DocumentFiles,
    private val engine: DocumentEngine,
    private val stage: LessonStage,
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
    ): OpenedLesson? = open(uri, folder, ::OpenedLesson)

    /** [uri]의 초안을 열고 전체를 검사함(docs/DRAFT.md 「검사」). 나머지는 [open]과 같음 */
    suspend fun openDraft(
        uri: Uri,
        folder: Uri?,
    ): OpenedDraft? = open(uri, folder, ::OpenedDraft)

    private suspend fun <T : OpenedLesson> open(
        uri: Uri,
        folder: Uri?,
        make: (LessonSource) -> T,
    ): T? {
        val own = File(work, UUID.randomUUID().toString())
        var opened: T? = null
        try {
            withContext(Dispatchers.IO) {
                own.mkdirs()
                val source =
                    try {
                        files.lesson(uri, folder, File(own, "copy")) ?: return@withContext
                    } catch (e: LessonException) {
                        opened = make(LessonSource(null, engine, stage, own)).apply { fail(e) }
                        return@withContext
                    }
                // 검사하다 그만두어도 닫을 수 있게 먼저 담음
                val made = make(LessonSource(source, engine, stage, own))
                opened = made
                made.check()
            }
        } catch (e: Exception) {
            opened?.close()
            throw e
        } finally {
            if (opened == null) own.deleteRecursively()
        }
        return opened
    }
}

/** 연 강의 파일. 화면 그림과 음성은 쓸 때 하나씩 만들어 몇 개만 들고 있음(PC판 desktop/src/lesson/load.ts를 옮김) */
open class OpenedLesson internal constructor(
    internal val source: LessonSource,
) : AutoCloseable {
    /** 문서와 음성을 뺀 모두를 말하는 파일 */
    internal open val file = LessonFiles.LESSON

    /** 음성의 길이가 어림한 것인지 */
    internal open val guessed = false

    /** 검사한 [file]의 글 */
    var text = ""
        private set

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

    /** [scene]번째 장면의 음성. 음성이 없는 장면이면 null */
    internal suspend fun voice(scene: Int): Voice? = lesson!!.scenes[scene].audio?.let { source.voices.get(it) }

    /** 멈춤 문제 [scene]의 화면 */
    internal fun quiz(scene: LessonScene): QuizSheet = source.quizzes.get(lesson!!.video, scene.quiz!!)

    /** 멈춤 문제 [scene]의 수식 */
    internal suspend fun formulas(scene: LessonScene): List<FormulaPicture> = source.quizzes.formulas(lesson!!.video, scene.quiz!!)

    /** 유튜브 설명란에 붙일 챕터. 하나도 없으면 비었음 */
    val chapters by lazy { chaptersOf(lesson!!.title, times) }

    internal suspend fun sheet(view: LessonView): Sheet = source.sheets.get(view)

    /** 쪽이 없는 문서인지 */
    val flows get() = source.shown?.hasPages == false

    /** 문서와 음성은 그대로 두고 [file]만 [text]로 바꾼 강의. 문서와 음성을 함께 쓰므로 둘 가운데 하나만 닫음 */
    open suspend fun revised(text: String): OpenedLesson = OpenedLesson(source).also { it.revise(text) }

    internal suspend fun revise(text: String) = withContext(Dispatchers.IO) { check(text) }

    /** [view]에서 글과 그림을 찾는 동안 [work]를 함. 볼 수 없는 화면이면 까닭을 던짐 */
    suspend fun <T> look(
        view: LessonView,
        work: suspend (PlaceFinder) -> T,
    ): T = source.shown!!.look(view, work)

    internal fun fail(error: Exception) {
        mutableErrors += Fault(null, error.message ?: error.toString())
    }

    internal suspend fun check() = telling { check(source.files!!.open(file).use { it.readBytes().decodeToString() }) }

    private suspend fun check(text: String) =
        telling {
            this.text = text
            // 문서를 읽지 못하는 까닭은 [LessonSource.show]가 알림
            val read = read(text) { runCatching { source.kindOf(it) }.getOrDefault(LessonKind.PAGES) }
            mutableErrors += read.errors
            mutableWarnings += read.warnings
            lesson = read.lesson
            read.lesson?.let { check(it) }
        }

    /** [work]가 막힌 까닭을 [errors]에 담음 */
    private suspend fun telling(work: suspend () -> Unit) {
        try {
            work()
        } catch (e: LessonException) {
            fail(e)
        } catch (e: IOException) {
            fail(e)
        } catch (_: OutOfMemoryError) {
            // 읽다 만 것을 놓아야 까닭을 보일 메모리가 남음
            lesson = null
            times = LessonTimes(emptyList(), emptyList())
            mutableErrors += Fault(null, "강의가 너무 커 기기의 메모리에 담지 못했습니다. 강의를 나누어 만드세요")
        }
    }

    internal open fun read(
        text: String,
        kindOf: (String) -> LessonKind,
    ): LessonRead = parseLesson(text, kindOf)

    internal fun warn(faults: List<Fault>) {
        mutableWarnings += faults
    }

    internal open suspend fun check(lesson: Lesson) {
        // 문서의 문제는 음성의 문제보다 앞에 알림
        val first = mutableErrors.size
        times = timesOf(lesson.scenes, lesson.scenes.indices.map { lengthOf(lesson, it) }, guessed)
        mutableWarnings += times.warnings
        mutableWarnings += chapterWarnings(chapters, times.total)
        source.quizzes.prepare(lesson.video, lesson.scenes.mapNotNull { it.quiz })?.let {
            mutableWarnings +=
                Fault(null, "멈춤 문제의 수식을 그리지 못해 적은 글 그대로 보입니다: $it")
        }
        for (scene in lesson.scenes) {
            val quiz = scene.quiz ?: continue
            if (quiz.choices.isNotEmpty() && !quiz(scene).fits) mutableWarnings += Fault(scene.id, "문제가 길어 화면에 다 들어가지 않습니다")
        }
        if (lesson.document.isNotEmpty()) {
            try {
                source.show(lesson, times.scenes)
            } catch (e: LessonException) {
                mutableErrors.add(first, Fault(null, "document: ${e.message}"))
            } catch (e: IOException) {
                mutableErrors.add(first, Fault(null, "document: ${e.message}"))
            }
        }
        source.shown?.let { placeMarks(it) }
        if (errors.isEmpty() && times.total <= 0) mutableErrors += Fault(null, "강의의 길이가 0입니다")
    }

    /** [scene]번째 장면의 음성 길이(ms) */
    private suspend fun lengthOf(
        lesson: Lesson,
        scene: Int,
    ): Double {
        val said = lesson.scenes[scene]
        val audio = said.audio ?: return said.durationMs
        try {
            return source.lengthOf(audio)
        } catch (e: LessonException) {
            mutableErrors += Fault(said.id, "음성: ${e.message}")
        } catch (e: CancellationException) {
            throw e
        } catch (e: NoSpace) {
            // 음성이 아니라 기기의 문제라 장면마다 알리지 않음
            throw e
        } catch (_: Exception) {
            // 해독기마다 던지는 예외가 다름
            mutableErrors += Fault(said.id, "음성을 읽지 못했습니다: $audio")
        }
        return 0.0
    }

    /** 판서가 가리키는 자리를 장면마다 찾고, 문서가 쓰지 못한 인터넷 주소와 그림을 알림 */
    private suspend fun placeMarks(shown: Shown) {
        // 동작마다 앞 장면에서 있던 자리
        val last = mutableMapOf<Step, LessonMark>()
        val blocked = mutableSetOf<String>()
        // 읽지 못한 그림마다 처음 보이는 장면. 없으면 null
        val lost = mutableMapOf<String, String?>()
        for (timed in times.scenes) {
            val scene = timed.scene
            val wrong = { message: String? -> mutableErrors += Fault(scene.id, message.orEmpty()) }
            // 쪽을 잘못 적은 것은 이미 알렸음
            if (shown.hasPages && scene.page == 0) continue
            for (url in shown.blocked(scene.view).filter(blocked::add)) {
                // 흐르는 문서는 첫 장면부터 전부 들어 있어 장면을 가리지 않음
                val where = scene.id.takeIf { shown.hasPages }
                mutableWarnings += Fault(where, "인터넷의 파일은 쓰지 않습니다. 강의 폴더에 넣고 상대 경로로 적으세요: $url")
            }
            val finder =
                try {
                    shown.finder(scene.view)
                } catch (e: LessonException) {
                    wrong(e.message)
                    continue
                }
            for ((name, seen) in (finder as? StagedView)?.lost.orEmpty()) {
                lost[name] =
                    lost[name] ?: scene.id.takeIf { seen && scene.quiz == null }
            }
            var scrolled = true
            try {
                (finder as? StagedView)?.requireShown()
            } catch (e: LessonException) {
                scrolled = false
                if (scene.saysShow) wrong(e.message)
            }
            val own = timed.ownMarks
            for (mark in timed.marks) {
                try {
                    mark.place(finder, shown.outside.takeIf { mark in own && scrolled })
                } catch (e: LessonException) {
                    // 이어받은 판서가 가리키는 것이 보이지 않으면 있던 자리에 둠
                    if (mark in own) wrong("${mark.at + 1}번째 판서: ${e.message}") else last[mark.step]?.let(mark::stay)
                }
                last[mark.step] = mark
            }
        }
        for ((name, scene) in lost) {
            val unseen = if (scene == null) " (이 그림이 보이는 장면은 없습니다)" else ""
            mutableErrors += Fault(scene, "그림이 없거나, 문서가 있는 폴더 밖에 있거나, 읽을 수 없는 형식입니다: $name$unseen")
        }
    }

    /** 다 쓴 뒤에 부름. 쪽을 그리거나 음성을 읽는 중이면 안 됨 */
    override fun close() = source.close()
}

/** 강의에 든 문서와 음성. 장면을 고치는 동안 바뀌지 않으므로 고친 강의가 함께 씀 */
internal class LessonSource(
    val files: LessonFiles?,
    private val engine: DocumentEngine,
    private val stage: LessonStage,
    private val work: File,
) : AutoCloseable {
    var shown: Shown? = null
        private set
    val quizzes = QuizSheets(stage, work)
    val sheets = Kept<LessonView, Sheet>({}) { shown!!.sheet(it) }

    /** 음성 파일의 이름마다 푼 것 */
    val voices = Kept<String, Voice>(AutoCloseable::close) { decode(it) }
    private val lengths = mutableMapOf<String, Double>()
    private val kinds = mutableMapOf<String, LessonKind>()
    private var decoded = 0

    /** 음성 [audio]의 길이(ms) */
    suspend fun lengthOf(audio: String): Double = lengths[audio] ?: (voices.get(audio).frames * 1000.0 / RATE).also { lengths[audio] = it }

    /** 문서를 열고 [scenes]의 화면을 그려 둠 */
    suspend fun show(
        lesson: Lesson,
        scenes: List<TimedScene>,
    ) {
        val name = lesson.document
        if (shown == null) {
            val kind = kindOf(name)
            shown =
                when {
                    kind == LessonKind.PAGES -> openPages(engine, copy(name, "document.pdf"), name, lesson.video)
                    isSource(name) -> throw LessonException(unsupported(name))
                    else -> Staged(stage, StageDocument(name, kind, files!!, lesson.video), work)
                }
        }
        try {
            shown!!.prepare(scenes)
        } catch (e: Exception) {
            // 그리지 못한 화면에서는 판서를 찾지 않음
            shown!!.close()
            shown = null
            throw e
        }
    }

    /** 강의에 든 코드를 실행해야 보이는 Slidev md인지 */
    fun isSource(name: String) = kindOf(name) == LessonKind.SLIDES && !LessonKind.isHtml(name)

    fun kindOf(name: String) = kinds.getOrPut(name) { LessonKind.of(name) { files!!.open(name).reader().use(::startOf) } }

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

    private suspend fun decode(audio: String): Voice =
        withContext(Dispatchers.IO) {
            val copied = copy(audio, "voice")
            try {
                storing { decodeVoice(copied, File(work, "voice-${decoded++}.pcm")) { ensureActive() } }
            } finally {
                copied.delete()
            }
        }

    /** 강의에 든 파일 [name]을 [to]로 베낌. 해독기와 엔진은 앞뒤로 옮겨 다니며 읽을 수 있는 파일이 필요함 */
    private fun copy(
        name: String,
        to: String,
    ): File {
        val target = File(work, to)
        storing { files!!.open(name).use { from -> target.outputStream().use(from::copyTo) } }
        return target
    }

    override fun close() {
        voices.clear()
        shown?.close()
        files?.close()
        work.deleteRecursively()
    }

    private companion object {
        const val LOOKED = 1024 * 1024
    }
}

/** 강의를 풀어 놓을 저장 공간이 모자람 */
internal class NoSpace(
    cause: IOException,
) : IOException("저장 공간이 모자라 강의를 열지 못했습니다. 공간을 비운 뒤 다시 여세요", cause)

/** 파일에 쓰는 [work]를 함. 저장 공간이 모자라 막히면 [NoSpace]를 던짐 */
internal inline fun <T> storing(work: () -> T): T =
    try {
        work()
    } catch (e: IOException) {
        val isFull = generateSequence<Throwable>(e) { it.cause }.any { it is ErrnoException && it.errno == OsConstants.ENOSPC }
        throw if (isFull) NoSpace(e) else e
    }

internal fun unsupported(name: String) = "Android판은 Slidev md($name)를 지원하지 않습니다. Slidev로 빌드한 html을 쓰세요"

/** 마지막에 쓴 몇 개만 들고 있음. 보이는 것과 다음 것, 앞의 것까지면 됨 */
internal class Kept<K, V : Any>(
    private val drop: (V) -> Unit,
    private val load: suspend (K) -> V,
) {
    private val all = LinkedHashMap<K, V>()
    private val loading = Mutex()

    /** 다른 것을 읽는 동안에도 이미 든 것은 바로 줌 */
    suspend fun get(key: K): V = held(key) ?: loading.withLock { held(key) ?: load(key).also { keep(key, it) } }

    /** 이미 든 것. 마지막에 쓴 것이 됨 */
    private fun held(key: K): V? = synchronized(all) { all.remove(key)?.also { all[key] = it } }

    private fun keep(
        key: K,
        value: V,
    ) = synchronized(all) {
        all[key] = value
        if (all.size > MOST) all.remove(all.keys.first())?.let(drop)
    }

    fun clear() =
        synchronized(all) {
            all.values.forEach(drop)
            all.clear()
        }

    private companion object {
        const val MOST = 3
    }
}
