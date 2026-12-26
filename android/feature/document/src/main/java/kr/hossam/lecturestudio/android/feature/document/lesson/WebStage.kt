package kr.hossam.lecturestudio.android.feature.document.lesson

import android.app.Presentation
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kr.hossam.lecturestudio.android.core.data.files.DocumentFolder
import kr.hossam.lecturestudio.android.core.data.settings.AppSettings
import kr.hossam.lecturestudio.android.core.data.settings.Settings
import kr.hossam.lecturestudio.android.core.model.DocumentKind
import kr.hossam.lecturestudio.android.core.model.lesson.Box
import kr.hossam.lecturestudio.android.core.model.lesson.LessonException
import kr.hossam.lecturestudio.android.core.model.lesson.LessonFiles
import kr.hossam.lecturestudio.android.core.model.lesson.LessonKind
import kr.hossam.lecturestudio.android.core.model.lesson.LessonVideo
import kr.hossam.lecturestudio.android.core.model.lesson.open
import kr.hossam.lecturestudio.android.core.model.unescaped
import kr.hossam.lecturestudio.android.engine.lesson.FORMULA_LONG
import kr.hossam.lecturestudio.android.engine.lesson.FormulaScreen
import kr.hossam.lecturestudio.android.engine.lesson.LessonStage
import kr.hossam.lecturestudio.android.engine.lesson.StageDocument
import kr.hossam.lecturestudio.android.engine.lesson.StageScreen
import kr.hossam.lecturestudio.android.engine.lesson.clearOf
import kr.hossam.lecturestudio.android.feature.document.web.HtmlSite
import kr.hossam.lecturestudio.android.feature.document.web.ORIGIN
import kr.hossam.lecturestudio.android.feature.document.web.POLICY
import kr.hossam.lecturestudio.android.feature.document.web.allowSmallText
import kr.hossam.lecturestudio.android.feature.document.web.answer
import kr.hossam.lecturestudio.android.feature.document.web.canDraw
import kr.hossam.lecturestudio.android.feature.document.web.canFence
import kr.hossam.lecturestudio.android.feature.document.web.fence
import kr.hossam.lecturestudio.android.feature.document.web.fenceBrowser
import kr.hossam.lecturestudio.android.feature.document.web.fenceIn
import kr.hossam.lecturestudio.android.feature.document.web.forgetSite
import kr.hossam.lecturestudio.android.feature.document.web.keepSiteApart
import kr.hossam.lecturestudio.android.feature.document.web.missing
import kr.hossam.lecturestudio.android.feature.document.web.webViewVersion
import kr.hossam.lecturestudio.android.feature.document.web.withScripts
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.ceil
import kotlin.math.roundToInt

/** 강의의 Slidev html, html, md, ipynb를 앱 안에만 있는 화면의 웹뷰로 그림(ARCHITECTURE 「강의 파일」) */
class WebStage(
    private val app: Context,
    private val settings: AppSettings,
) : LessonStage {
    private val one = Mutex()

    override suspend fun open(
        document: StageDocument,
        work: suspend (StageScreen) -> Unit,
    ) = open(document.video, { if (LessonKind.isHtml(document.name)) SitePage(app, document) else TextPage(app, document) }, work)

    override suspend fun openFormulas(
        video: LessonVideo,
        work: suspend (FormulaScreen) -> Unit,
    ) = open(video, { FormulaPage(app) }, work)

    private suspend fun open(
        video: LessonVideo,
        make: () -> StagePage,
        work: suspend (WebStageScreen) -> Unit,
    ) = one.withLock {
        val page = withContext(Dispatchers.IO) { make() }
        val look = settings.all.first()
        val screen =
            withContext(Dispatchers.Main) {
                if (page !is SitePage) needDrawing(app)
                WebStageScreen(app, video, page)
            }
        try {
            screen.load(look)
            work(screen)
        } finally {
            withContext(NonCancellable + Dispatchers.Main) { screen.close() }
        }
    }
}

// ---------- 문서 ----------

/** 웹뷰에 열 것과 그 요청에 줄 답 */
private interface StagePage {
    val url: String

    /** 다 읽은 뒤에 부를 스크립트. 문서를 열었으면 참을 돌려줌 */
    fun start(look: Settings): String? = null

    fun answer(request: WebResourceRequest): WebResourceResponse
}

/** html. 다른 사람이 만든 스크립트가 돌므로, 앱과 이어진 것이 없는 출처에서 강의에 든 파일만 줌 */
private class SitePage(
    app: Context,
    document: StageDocument,
) : StagePage {
    private val site = HtmlSite(app.assets, listOf("icon.js") + SCRIPTS)
    override val url get() = site.origin + site.base

    init {
        if (!canFence(webViewVersion())) {
            throw LessonException(
                "html 강의의 외부 연결을 막으려면 안드로이드 시스템 웹뷰 152 이상이 필요합니다. $UPDATE",
            )
        }
        val path = document.name.split('/')
        site.open(path.last(), document.read())
        site.use(LessonFolder(document.files, path.dropLast(1)))
    }

    override fun answer(request: WebResourceRequest) = if (site.owns(request)) site.answer(request) else missing(request)
}

/** md와 ipynb. 문서 화면(page.html)에 보기 설정대로 보임. 문서의 스크립트는 돌지 않음 */
private class TextPage(
    private val app: Context,
    private val document: StageDocument,
) : StagePage {
    private val text = document.read().decodeToString().removePrefix("\uFEFF")
    private val kind = if (document.name.endsWith(".ipynb", ignoreCase = true)) DocumentKind.NOTEBOOK else DocumentKind.MARKDOWN
    private val headers = fence(POLICY.replace("img-src data:", "img-src 'self' data:; connect-src 'self'"))

    /** 강의에서 문서가 있는 자리. `./글/강의.md`처럼 적은 것도 주소와 같은 꼴로 함 */
    private val path = document.name.split('/').filter { it.isNotEmpty() && it != "." }

    /** 문서가 있는 폴더. 비었거나 `/`로 끝남 */
    private val folder = path.dropLast(1).joinToString("") { "$it/" }

    // file은 그림의 이름을 풀 문서의 자리. PC판의 화면과 이름과 꼴이 같아 stage.js를 그대로 씀
    override val url = "$ORIGIN/page.html?file=" + Uri.encode("file://$LECTURE" + Uri.encode(path.joinToString("/"), "/"))

    override fun start(look: Settings) =
        "page.look('${look.readTheme}','${look.bodyWidth}',${look.textScale}),page.makeRoom(0,$BOTTOM)," +
            "page.show('$kind',${JSONObject.quote(text)},{block:0,offset:0})"

    override fun answer(request: WebResourceRequest): WebResourceResponse {
        val path = unescaped(request.url.encodedPath.orEmpty())
        return when {
            request.url.scheme + "://" + request.url.host != ORIGIN -> missing(request)
            path.startsWith(LECTURE) -> picture(path.removePrefix(LECTURE)) ?: missing(request)
            path == "/page.html" -> page()
            else -> app.assets.answer(request, headers)
        }
    }

    private fun page(): WebResourceResponse {
        val html = app.assets.open("web/page.html").use { it.readBytes() }
        return WebResourceResponse("text/html", "utf-8", 200, "OK", headers, html.withScripts(listOf("lesson.js") + SCRIPTS))
    }

    /** 문서가 보이는 그림. PC판처럼 문서가 있는 폴더에 든 것만 줌 */
    private fun picture(name: String): WebResourceResponse? {
        val type = PICTURES[name.substringAfterLast('.').lowercase()]
        if (type == null || !name.startsWith(folder)) return null
        return document.files.openOrNull(name)?.let { WebResourceResponse(type, null, 200, "OK", headers, it) }
    }

    private companion object {
        /** 강의에 든 그림의 자리 */
        const val LECTURE = "/lecture/"

        /** PC판이 읽는 그림의 형식 */
        val PICTURES =
            mapOf(
                "png" to "image/png",
                "jpg" to "image/jpeg",
                "jpeg" to "image/jpeg",
                "gif" to "image/gif",
                "svg" to "image/svg+xml",
                "webp" to "image/webp",
                "bmp" to "image/bmp",
                "avif" to "image/avif",
                "ico" to "image/x-icon",
            )

        /** PC판과 문서 끝의 여백이 같아지는, 겹쳐 뜬 도구의 높이(CSS px) */
        const val BOTTOM = 32
    }
}

/** 멈춤 문제의 수식. 문서와 이어진 것이 없음 */
private class FormulaPage(
    private val app: Context,
) : StagePage {
    private val headers = fence(POLICY)
    override val url = "$ORIGIN/quiz.html"

    override fun answer(request: WebResourceRequest) = app.assets.answer(request, headers)
}

/** 낡은 웹뷰에서 오지 않을 답을 기다리지 않게 먼저 봄 */
private fun needDrawing(app: Context) {
    if (!canDraw(app)) throw LessonException("안드로이드 시스템 웹뷰 88 이상이 필요합니다. $UPDATE")
}

private const val UPDATE = "Play 스토어에서 「Android System WebView」와 Chrome을 업데이트해 주세요"

private val SCRIPTS = listOf("places.js", "stage.js")

private fun StageDocument.read(): ByteArray {
    val read = ByteArrayOutputStream()
    val part = ByteArray(DEFAULT_BUFFER_SIZE)
    files.open(name).use {
        while (true) {
            val count = it.read(part)
            if (count < 0) return read.toByteArray()
            read.write(part, 0, count)
            if (read.size() > MOST_BYTES) throw LessonException("문서가 너무 큽니다(64MB까지)")
        }
    }
}

private const val MOST_BYTES = 64 * 1024 * 1024

private fun LessonFiles.openOrNull(name: String): InputStream? =
    try {
        open(name)
    } catch (_: LessonException) {
        null
    } catch (_: IOException) {
        null
    }

/** 문서 옆([above])을 먼저, 다음에 강의의 맨 위를 봄. 웹 서버의 폴더에 올리려고 빌드한 덱은 그 이름을 앞에 붙여 찾으므로 하나씩 떼어 봄 */
private class LessonFolder(
    private val files: LessonFiles,
    private val above: List<String>,
) : DocumentFolder {
    override fun open(path: List<String>): InputStream? =
        path.indices.firstNotNullOfOrNull { n ->
            val rest = path.drop(n)
            files.openOrNull((above + rest).joinToString("/")) ?: files.openOrNull(rest.joinToString("/"))
        }
}

// ---------- 화면 ----------

/** 앱 안에만 있어 기기의 화면에 나오지 않는 디스플레이와 그 위의 웹뷰. 만들기와 닫기는 메인 스레드에서 함 */
private class WebStageScreen(
    private val app: Context,
    video: LessonVideo,
    private val page: StagePage,
) : StageScreen,
    FormulaScreen {
    private val main = Handler(Looper.getMainLooper())

    /** 긴 변이 1280 CSS px이면서 영상보다 작지 않은 밀도. dpi 160이 CSS px 하나에 점 하나임 */
    private val dpi = ceil(maxOf(video.width, video.height) / DP).toInt().coerceAtLeast(LEAST_DPI)
    private val scale = dpi / 160.0
    private val width = (video.width * LONG * scale / maxOf(video.width, video.height)).roundToInt()
    private val height = (video.height * LONG * scale / maxOf(video.width, video.height)).roundToInt()

    // 창을 그리게 하려면 디스플레이의 그림을 받아 줄 곳이 있어야 함. 쓰지는 않고 비우기만 함
    private val sink =
        ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2).apply {
            setOnImageAvailableListener({ it.acquireLatestImage()?.close() }, main)
        }
    private val display =
        app
            .getSystemService(DisplayManager::class.java)
            .createVirtualDisplay("lesson-stage", width, height, dpi, sink.surface, DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY)

    // 테마가 밝아야 기기의 어두운 모드에 따라 html의 모양이 달라지지 않음
    private val window = Presentation(app, display.display, android.R.style.Theme_DeviceDefault_Light_NoActionBar)
    private val view = WebView(window.context)
    private var asked = 0
    private var waiting: CancellableContinuation<*>? = null
    private var loaded: CancellableContinuation<Unit>? = null
    private var gone = false

    init {
        view.fenceIn()
        if (page is SitePage) {
            view.keepSiteApart(this)
            // html은 막대의 폭을 스스로 정할 수 있음. 모든 틀에서 문서보다 먼저 돎
            val bare = app.assets.open("web/bare.js").use { it.readBytes().decodeToString() }
            WebViewCompat.addDocumentStartJavaScript(view, bare, setOf("*"))
        } else {
            view.allowSmallText()
        }
        view.isVerticalScrollBarEnabled = false
        view.isHorizontalScrollBarEnabled = false
        view.setBackgroundColor(Color.WHITE)
        view.webViewClient = Client()
        window.window!!.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        window.setContentView(view, ViewGroup.LayoutParams(width, height))
        window.show()
    }

    /** 문서를 열고, md와 ipynb이면 글을 넣음 */
    suspend fun load(look: Settings) =
        withContext(Dispatchers.Main) {
            answer<Unit>(LOAD) { done -> fenceBrowser(view.context.mainExecutor) { done.resume(Unit) } }
            val start = page.start(look)
            if (start == null) {
                view.loadUrl(page.url)
                return@withContext
            }
            answer<Unit>(LOAD) {
                loaded = it
                view.loadUrl(page.url)
            }
            if (evaluate(start) != true) throw LessonException("문서를 읽지 못했습니다")
        }

    override suspend fun look(job: String): String =
        withContext(Dispatchers.Main) {
            ask("window.__hvStage?.look(${++asked}, $job) ?? null")
        }

    /** [script]가 글을 돌려줄 때까지 다시 물음 */
    private suspend fun ask(script: String): String =
        withTimeoutOrNull(WAIT) {
            var said = evaluate(script)
            while (said !is String) {
                delay(LOOK)
                said = evaluate(script)
            }
            said
        } ?: throw late()

    // 글꼴을 다 읽어야 window.quiz가 생김
    override suspend fun read(texts: List<String>): String =
        withContext(Dispatchers.Main) { ask("window.quiz?.read(${JSONArray(texts)}) ?? null") }

    override suspend fun place(spots: String) {
        withContext(Dispatchers.Main) { evaluate("quiz.place($spots)") }
    }

    override suspend fun formulas(box: Box): Bitmap {
        suspend fun on(ground: String): Bitmap {
            withContext(Dispatchers.Main) { evaluate("quiz.ground('$ground')") }
            return picture(box)
        }
        val (light, dark) = on("#fff") to on("#000")
        return withContext(Dispatchers.Default) { clearOf(light, dark) }
    }

    override suspend fun words(slides: Boolean): String =
        withContext(Dispatchers.Main) {
            val script = withContext(Dispatchers.IO) { app.assets.open("web/words.js").use { it.readBytes().decodeToString() } }
            evaluate("($script)($slides)") as? String ?: "{}"
        }

    override suspend fun picture(box: Box): Bitmap =
        withContext(Dispatchers.Main) {
            val px = { css: Double -> (css * scale).roundToInt() }
            val area = Rect(px(box.left), px(box.top), px(box.right), px(box.bottom))
            if (!area.intersect(0, 0, width, height)) throw LessonException("문서가 화면 밖에 있습니다")
            // 지금 화면을 그릴 준비가 되고, 그것을 그린 장이 창에 나온 뒤에 받음
            answer<Unit>(DRAW) { done ->
                view.postVisualStateCallback(
                    0,
                    object : WebView.VisualStateCallback() {
                        override fun onComplete(requestId: Long) {
                            view.viewTreeObserver.registerFrameCommitCallback { main.post { if (done.isActive) done.resume(Unit) } }
                            view.invalidate()
                        }
                    },
                )
            }
            val picture = Bitmap.createBitmap(area.width(), area.height(), Bitmap.Config.ARGB_8888)
            val result =
                answer<Int>(DRAW) { done ->
                    PixelCopy.request(window.window!!, area, picture, { if (done.isActive) done.resume(it) }, main)
                }
            if (result != PixelCopy.SUCCESS) throw LessonException("화면 그림을 만들지 못했습니다($result)")
            picture
        }

    fun close() {
        window.dismiss()
        view.destroy()
        display.release()
        sink.close()
        if (page is SitePage) forgetSite(this)
    }

    /** 스크립트가 돌려준 값. JSON으로 옴 */
    private suspend fun evaluate(script: String): Any? {
        val said = answer<String>(DRAW) { done -> view.evaluateJavascript(script) { if (done.isActive) done.resume(it ?: "null") } }
        return JSONTokener(said).nextValue()
    }

    /** [start]가 답할 때까지 기다림. 그사이에 웹뷰가 죽거나 [most]ms를 넘기면 던짐 */
    private suspend fun <T> answer(
        most: Long,
        start: (CancellableContinuation<T>) -> Unit,
    ): T =
        withTimeoutOrNull(most) {
            suspendCancellableCoroutine {
                if (gone) throw died()
                waiting = it
                start(it)
            }
        } ?: throw late()

    private fun late() = LessonException("강의의 문서를 제때 그리지 못했습니다")

    private fun died() = LessonException("문서를 그리던 웹뷰가 멈췄습니다")

    private inner class Client : WebViewClient() {
        override fun shouldInterceptRequest(
            view: WebView,
            request: WebResourceRequest,
        ): WebResourceResponse? = if (request.url.scheme == "data") null else page.answer(request)

        override fun onPageFinished(
            view: WebView,
            url: String,
        ) {
            loaded?.resume(Unit)
            loaded = null
        }

        // 문서가 화면을 옮기지 못하게 함
        override fun shouldOverrideUrlLoading(
            view: WebView,
            request: WebResourceRequest,
        ) = true

        override fun onRenderProcessGone(
            view: WebView,
            detail: RenderProcessGoneDetail,
        ): Boolean {
            gone = true
            waiting?.let { if (it.isActive) it.resumeWithException(died()) }
            return true
        }
    }

    private companion object {
        /** 배치하는 화면의 긴 변(CSS px) */
        const val LONG = FORMULA_LONG
        const val DP = LONG / 160
        const val LEAST_DPI = 80

        /** 화면에 다시 묻는 사이. stage.js가 물을 때마다 화면을 한 장씩 나아가게 함 */
        const val LOOK = 16L

        /** stage.js가 기다리는 것보다 길어야 무엇을 기다렸는지 알 수 있음 */
        const val WAIT = 150_000L
        const val LOAD = 45_000L
        const val DRAW = 20_000L
    }
}
