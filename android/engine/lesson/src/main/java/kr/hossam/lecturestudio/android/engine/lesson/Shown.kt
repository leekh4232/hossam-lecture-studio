package kr.hossam.lecturestudio.android.engine.lesson

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kr.hossam.lecturestudio.android.core.model.IntRect
import kr.hossam.lecturestudio.android.core.model.lesson.Box
import kr.hossam.lecturestudio.android.core.model.lesson.LessonException
import kr.hossam.lecturestudio.android.core.model.lesson.LessonFiles
import kr.hossam.lecturestudio.android.core.model.lesson.LessonKind
import kr.hossam.lecturestudio.android.core.model.lesson.LessonVideo
import kr.hossam.lecturestudio.android.core.model.lesson.LessonView
import kr.hossam.lecturestudio.android.core.model.lesson.PEN_UNIT
import kr.hossam.lecturestudio.android.core.model.lesson.PlaceFinder
import kr.hossam.lecturestudio.android.core.model.lesson.StagedView
import kr.hossam.lecturestudio.android.core.model.lesson.TimedScene
import kr.hossam.lecturestudio.android.core.model.lesson.blockedIn
import kr.hossam.lecturestudio.android.core.model.lesson.jobsOf
import kr.hossam.lecturestudio.android.engine.api.DocumentEngine
import kr.hossam.lecturestudio.android.engine.api.OpenDocument
import kr.hossam.lecturestudio.android.engine.api.OpenResult
import kr.hossam.lecturestudio.android.engine.api.OpenSource
import java.io.File
import java.io.IOException
import kotlin.math.abs
import kotlin.math.roundToInt

/** 영상의 크기에 맞춰 그린 화면. [scale]은 문서의 단위(PDF는 pt, 그 밖에는 CSS px) 하나의 px이고, [unit]은 CSS 1px이 그 단위로 얼마인지 */
internal class Sheet(
    val picture: Bitmap,
    val scale: Double,
    val unit: Double,
)

/** 강의의 문서. 장면이 보는 곳마다 그림과 자리를 줌 */
internal interface Shown : AutoCloseable {
    /** 쪽이 있어 장면이 쪽을 적어야 하는지 */
    val hasPages: Boolean

    /** 판서가 가리킨 것이 화면 밖에 있을 때 알리는 까닭 */
    val outside: String

    /** [view]를 그리는 동안 문서가 부르다 막힌 인터넷 주소 */
    fun blocked(view: LessonView): List<String> = emptyList()

    /** [view]에서 글과 그림을 찾는 곳. 보일 수 없는 곳이면 까닭을 던짐 */
    suspend fun finder(view: LessonView): PlaceFinder

    suspend fun sheet(view: LessonView): Sheet
}

private const val OUT_OF_PAGE = "대상이 쪽 밖에 있습니다"

// ---------- PDF ----------

/** [copy]에 베낀 PDF를 엶. [name]은 알릴 때 쓰는 적힌 이름 */
internal suspend fun openPages(
    engine: DocumentEngine,
    copy: File,
    name: String,
    video: LessonVideo,
): Shown {
    val result =
        ParcelFileDescriptor
            .open(
                copy,
                ParcelFileDescriptor.MODE_READ_ONLY,
            ).use { engine.open(OpenSource(it), password = null) {} }
    val opened =
        when (result) {
            is OpenResult.Opened -> result.document
            OpenResult.NeedsPassword -> throw LessonException("암호가 걸린 PDF는 쓰지 못합니다($name)")
            is OpenResult.Failed -> throw LessonException("PDF를 읽지 못했습니다($name)")
        }
    opened.sizesKnown.first { it >= opened.pageCount }
    return Pages(opened, video)
}

private class Pages(
    private val document: OpenDocument,
    private val video: LessonVideo,
) : Shown {
    private val renderer by lazy { document.renderer() }
    override val hasPages = true
    override val outside = OUT_OF_PAGE

    override suspend fun finder(view: LessonView): PlaceFinder {
        if (view.page > document.pageCount) {
            throw LessonException("${view.page}쪽이 없습니다. 문서는 ${document.pageCount}쪽까지 있습니다")
        }
        return document.finder(view.page - 1)
    }

    override suspend fun sheet(view: LessonView): Sheet {
        val page = view.page - 1
        val size = document.pageSize(page)
        val scale = minOf(video.width / size.width.toDouble(), video.height / size.height.toDouble())
        val width = (size.width * scale).toInt().coerceAtLeast(1)
        val height = (size.height * scale).toInt().coerceAtLeast(1)
        val picture = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        picture.eraseColor(Color.WHITE)
        val error = renderer.render(page, scale.toFloat(), IntRect(0, 0, width, height), picture, annots = true, keep = false)
        if (error != null) throw IOException("${view.page}쪽을 그리지 못했습니다")
        return Sheet(picture, scale, PEN_UNIT)
    }

    override fun close() = document.close()
}

// ---------- Slidev html, html, md, ipynb ----------

/** 웹뷰로 그릴 강의의 문서. [files]는 웹뷰의 다른 스레드에서도 읽음 */
class StageDocument(
    val name: String,
    val kind: LessonKind,
    val files: LessonFiles,
    val video: LessonVideo,
)

/** PDF가 아닌 문서를 화면 밖에서 그리는 곳. 웹뷰로 그리므로 `:feature:document`에 있음 */
interface LessonStage {
    /** [document]를 영상과 비율이 같고 긴 변이 1280 CSS px인 화면에 열고 [work]를 함. 열 수 없으면 까닭을 던짐. 한 번에 하나만 엶 */
    suspend fun open(
        document: StageDocument,
        work: suspend (StageScreen) -> Unit,
    )
}

interface StageScreen {
    /** 화면 스크립트(stage.js)에 [job]을 시키고 다 그린 뒤의 답을 돌려줌 */
    suspend fun look(job: String): String

    /** 지금 화면에서 [box](CSS px)를 영상의 크기로 */
    suspend fun picture(box: Box): Bitmap
}

/** 장면이 보는 곳마다 화면을 그려 [work] 폴더에 둠. 재생과 영상이 같은 그림을 씀 */
internal suspend fun stage(
    stage: LessonStage,
    document: StageDocument,
    scenes: List<TimedScene>,
    work: File,
): Shown {
    val slides = document.kind == LessonKind.SLIDES
    val views = mutableMapOf<LessonView, Result<Drawn>>()
    val blocked = mutableMapOf<LessonView, List<String>>()
    stage.open(document) { screen ->
        for ((n, job) in jobsOf(scenes).withIndex()) {
            if (slides && job.view.page == 0) continue
            val said = screen.look(job.toJson(slides))
            blocked[job.view] = blockedIn(said)
            views[job.view] =
                try {
                    val view = job.read(said)
                    val file = File(work, "view-$n.png")
                    save(screen.picture(view.box), file)
                    Result.success(Drawn(view, file))
                } catch (e: LessonException) {
                    Result.failure(e)
                }
        }
    }
    return Staged(views, blocked, document.video, slides)
}

private class Drawn(
    val view: StagedView,
    val file: File,
)

private suspend fun save(
    picture: Bitmap,
    file: File,
) = withContext(Dispatchers.IO) {
    // PNG는 화질 값을 보지 않음
    val saved = file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    picture.recycle()
    if (!saved) throw IOException("화면 그림을 저장하지 못했습니다")
}

private class Staged(
    private val views: Map<LessonView, Result<Drawn>>,
    private val blocked: Map<LessonView, List<String>>,
    private val video: LessonVideo,
    override val hasPages: Boolean,
) : Shown {
    override val outside =
        if (hasPages) OUT_OF_PAGE else "대상이 이 장면의 화면 밖에 있습니다. 장면의 show로 보이게 하세요"

    override fun blocked(view: LessonView) = blocked.getValue(view)

    override suspend fun finder(view: LessonView): PlaceFinder = views.getValue(view).getOrThrow().view

    override suspend fun sheet(view: LessonView): Sheet =
        withContext(Dispatchers.IO) {
            val drawn = views.getValue(view).getOrThrow()
            val picture = BitmapFactory.decodeFile(drawn.file.path) ?: throw IOException("화면 그림을 읽지 못했습니다")
            val box = drawn.view.box
            val scale = fit(box.width, box.height, video)
            val fitted = Bitmap.createScaledBitmap(picture, (box.width * scale).roundToInt(), (box.height * scale).roundToInt(), true)
            Sheet(fitted, scale, drawn.view.unit)
        }

    override fun close() = Unit
}

/** 문서의 1px이 영상에서 차지하는 px. 영상 안에 가장 크게 넣고, 비율이 거의 같으면 남는 곳 없이 채움 */
internal fun fit(
    width: Double,
    height: Double,
    video: LessonVideo,
): Double {
    val across = video.width / width
    val down = video.height / height
    return if (abs(across / down - 1) < NEARLY) maxOf(across, down) else minOf(across, down)
}

private const val NEARLY = 0.01
