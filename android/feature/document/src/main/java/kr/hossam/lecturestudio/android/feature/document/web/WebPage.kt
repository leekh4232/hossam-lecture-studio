package kr.hossam.lecturestudio.android.feature.document.web

import android.content.Context
import android.content.MutableContextWrapper
import android.graphics.Color
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.print.PrintAttributes
import android.print.printTo
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebMessage
import android.webkit.WebMessagePort
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kr.hossam.lecturestudio.android.core.data.settings.Settings
import kr.hossam.lecturestudio.android.core.model.AppError
import kr.hossam.lecturestudio.android.core.model.DocumentKind
import kr.hossam.lecturestudio.android.core.model.Pt
import kr.hossam.lecturestudio.android.core.model.classroom.ClassLine
import kr.hossam.lecturestudio.android.core.model.lesson.Spot
import kr.hossam.lecturestudio.android.feature.document.classroom.DeckPlace
import kr.hossam.lecturestudio.android.feature.document.classroom.DeckWatch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/** 목차의 제목 하나 */
internal data class WebHeading(
    val title: String,
    val depth: Int,
)

/** 지금 보는 슬라이드. 번호는 1부터이고 쪽 번호가 없는 화면이면 0. 빌드한 덱은 전체 수를 알려 주지 않을 때가 많음 */
internal data class WebSlide(
    val number: Int,
    val total: Int?,
)

/** 맨 위에 보이는 블록의 차례와 그 블록 안의 비율. html은 슬라이드 번호(덱이 아니면 0)와 문서 높이의 비율 */
internal data class WebPlace(
    val block: Int = 0,
    val offset: Float = 0f,
)

/**
 * 웹뷰로 그리는 문서(ARCHITECTURE 「웹뷰 문서(md, ipynb)」, 「웹뷰 문서(html)」). `assets/web`의 화면만 열고, 네트워크와 기기 파일에는
 * 닿지 못하게 함. [site]가 있으면 html 문서이고, 화면 안의 틀에 그 출처를 엶.
 * 화면을 돌려도 판서와 읽던 자리가 남게 ViewModel이 들고 있고, 화면은 [view]를 떼었다 붙임. 모두 메인 스레드에서 부름
 */
internal class WebPage(
    private val app: Context,
    private val listener: Listener,
    private val site: HtmlSite? = null,
) {
    interface Listener {
        fun onLink(href: String)

        /** [current]는 지금 보는 찾은 곳(0부터) */
        fun onFound(
            current: Int,
            count: Int,
        )

        /** 웹뷰의 그리는 프로세스가 죽어 [view]를 새로 만들었음. 문서를 다시 보여 줘야 함 */
        fun onRestarted()
    }

    // 웹뷰가 살아 있는 동안 화면(액티비티)은 여러 번 바뀜
    private val context = MutableContextWrapper(app)
    private val main = Handler(Looper.getMainLooper())

    // 화면 스크립트를 다 읽기 전에 부른 것
    private val waiting = mutableListOf<() -> Unit>()
    private var ready = false

    // html 화면과의 메시지 통로. 화면마다 한 번만 넘김
    private var port: WebMessagePort? = null

    /** 앱 화면의 답에 붙임. html이면 문서를 여는 틀의 출처를 더함 */
    private val headers = if (site == null) fence(POLICY) else fence("$POLICY; frame-src ${site.origin}", site.origin)

    var view by mutableStateOf(newView())
        private set

    var headings by mutableStateOf(emptyList<WebHeading>())
        private set

    /** 지금 읽는 제목의 차례. 첫 제목보다 앞이면 -1 */
    var heading by mutableStateOf(-1)
        private set
    var place = WebPlace()
        private set
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set

    /** 보고 있지 않은 슬라이드나 옆 문서에 판서가 남아 있음 */
    var marksElsewhere = false
        private set

    /** Slidev 덱이 아니면 null */
    var slide by mutableStateOf<WebSlide?>(null)
        private set

    /** html 문서가 바깥 주소에서 불러오려다 막힌 것이 있음 */
    var blocked by mutableStateOf(false)
        private set

    /** html 문서의 입력 칸에 글을 쓰는 중. 이때는 앱의 단축키를 받지 않음 */
    var typing = false
        private set

    /** html 문서의 입력 칸에 쓴 글이 있음. 웹뷰를 버리면 사라짐 */
    var filled = false
        private set

    /** 웹뷰를 버렸음([rest]). [wake]로 새로 만들 때까지 화면에 붙이지 않음 */
    var resting = false
        private set

    /** 지워지는 펜의 선이 모두 사라짐(html) */
    var onFaded: () -> Unit = {}

    // 수업을 강의로 저장하는 동안만 있음
    private var deckWatch: DeckWatch? = null

    // ---------- 화면에 붙이기 ----------

    fun attach(activity: Context): WebView {
        context.baseContext = activity
        (view.parent as? ViewGroup)?.removeView(view)
        view.onResume()
        return view
    }

    /** [parent]에서 뗌. 이미 새 화면에 붙었으면 그대로 둠 */
    fun detach(parent: ViewGroup) {
        if (view.parent !== parent) return
        parent.removeView(view)
        // 판서가 웹뷰 안에만 있으므로 버리지 않고 쉬게만 함
        view.onPause()
        context.baseContext = app
    }

    fun close() {
        if (!resting) destroyView()
        if (site != null) forgetSite(this)
    }

    private fun destroyView() {
        (view.parent as? ViewGroup)?.removeView(view)
        view.destroy()
    }

    // ---------- 내려놓기 ----------

    /** 판서와 되돌리기, 펴 둔 글을 다시 열 때 넘길 글로 옮김. 옮기지 못하면 `null`이라는 글 */
    suspend fun pack(): String = evaluate("pack()")

    /** 웹뷰를 버림. 제목과 읽던 자리, 되돌릴 것이 있는지는 그대로 둠 */
    fun rest() {
        destroyView()
        resting = true
        forgetView()
    }

    /** 새 웹뷰를 만듦. 문서를 다시 보여 줘야 함 */
    fun wake() {
        resting = false
        view = newView()
    }

    private fun forgetView() {
        ready = false
        waiting.clear()
        port = null
    }

    // ---------- 문서 ----------

    /** html은 문서가 적은 모양 그대로 보임 */
    fun look(settings: Settings) {
        if (site == null) run("look('${settings.readTheme}','${settings.bodyWidth}',${settings.textScale})")
    }

    /** html 문서를 엶. 그 자리로 가기 전에 닫아도 [place]를 잃지 않음. [kept]는 [pack]이 준 것 */
    fun showSite(
        place: WebPlace,
        kept: String,
    ) {
        this.place = place
        run("open('${site?.origin}',${JSONObject.quote(site?.base)},${place.toJson()},$kept)")
    }

    /** 다 그린 뒤 [then]에 그리지 못한 까닭을 넘김. 그렸으면 null. [kept]는 [pack]이 준 것 */
    fun show(
        kind: DocumentKind,
        text: String,
        place: WebPlace,
        kept: String,
        then: (AppError?) -> Unit,
    ) = run("show('$kind',${JSONObject.quote(text)},${place.toJson()},$kept)") {
        then(
            when (it) {
                "true" -> null
                "\"OldNotebook\"" -> AppError.OldNotebook
                "\"NotNotebook\"" -> AppError.NotNotebook
                else -> AppError.Engine("cannot render the text")
            },
        )
    }

    /** 겹쳐 뜬 도구에 글의 처음과 끝이 가려지지 않게 위아래를 비움(CSS px) */
    fun makeRoom(
        top: Float,
        bottom: Float,
    ) {
        if (site == null) run("makeRoom($top,$bottom)")
    }

    fun goHeading(index: Int) = run("goHeading($index)")

    fun find(text: String) = view.findAllAsync(text)

    fun findNext(forward: Boolean) = view.findNext(forward)

    fun stopFinding() = view.clearMatches()

    /** 화면 px만큼 움직임 */
    fun scrollBy(
        x: Float,
        y: Float,
    ) {
        val density = app.resources.displayMetrics.density
        if (site == null) view.scrollBy(x.toInt(), y.toInt()) else run("scrollBy(${x / density},${y / density})")
    }

    /** 한 화면씩 움직임. Slidev 덱은 쪽을 넘김 */
    fun turn(next: Boolean) {
        when {
            site != null -> run("turn($next)")
            next -> view.pageDown(false)
            else -> view.pageUp(false)
        }
    }

    // ---------- 판서. 자리와 굵기는 모두 CSS px ----------

    /** [then]은 새 선이 화면에 나온 뒤에 부름 */
    fun addInk(
        stroke: WebStroke,
        then: () -> Unit,
    ) = run("addInk(${stroke.toJson()})") { whenDrawn(then) }

    fun addFading(
        stroke: WebStroke,
        seconds: Int,
        then: () -> Unit,
    ) = run("addFading(${stroke.toJson()},$seconds)") { whenDrawn(then) }

    /** 지워지는 펜으로 다시 긋는 동안 앞의 획도 남김 */
    fun holdFading() = run("holdFading()")

    fun releaseFading(seconds: Int) = run("releaseFading($seconds)")

    fun erase(
        path: List<Pt>,
        radius: Float,
        part: Boolean,
    ) = run("erase(${path.toJson()},$radius,$part)")

    fun endErase() = run("endErase()")

    fun undo() = run("undo()")

    fun redo() = run("redo()")

    fun clearInk() = run("clearInk()")

    private fun whenDrawn(then: () -> Unit) =
        view.postVisualStateCallback(
            0,
            object : WebView.VisualStateCallback() {
                override fun onComplete(requestId: Long) = then()
            },
        )

    // ---------- 수업을 강의로 저장하기 ----------

    /** 이제부터 슬라이드와 판서를 [watch]에 알림. null이면 그만둠 */
    fun watchDeck(watch: DeckWatch?) {
        deckWatch = watch
        run("watchClass(${watch != null})")
    }

    // ---------- PDF로 내보내기 ----------

    /** 판서를 넣은 PDF를 [target]에 씀. 종이는 A4 비율이고 폭은 화면의 본문 폭에 맞춰 줄바꿈이 화면과 같음 */
    suspend fun printTo(
        target: File,
        name: String,
    ): Boolean {
        val width = evaluate("beforePrint()").toFloatOrNull() ?: return false
        try {
            // 반올림으로 본문보다 좁아지지 않게 종이에 2px을 더 둠
            val paper = width + 2 * MARGIN + 2
            val margin = mils(MARGIN)
            val attributes =
                PrintAttributes
                    .Builder()
                    .setMediaSize(PrintAttributes.MediaSize("page", "page", mils(paper), mils(paper * A4_RATIO)))
                    .setResolution(PrintAttributes.Resolution("pdf", "pdf", PRINT_DPI, PRINT_DPI))
                    .setMinMargins(PrintAttributes.Margins(margin, margin, margin, margin))
                    .setColorMode(PrintAttributes.COLOR_MODE_COLOR)
                    .build()
            val file =
                withContext(Dispatchers.IO) {
                    ParcelFileDescriptor.open(target, ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_READ_WRITE)
                }
            // 웹뷰 162는 다 쓴 파일을 스스로 닫으므로 크기를 파일에서 읽음
            return file.use { view.createPrintDocumentAdapter(name).printTo(it, attributes) } && target.length() > 0
        } catch (_: FileNotFoundException) {
            return false
        } finally {
            run("afterPrint()")
        }
    }

    private suspend fun evaluate(call: String): String =
        suspendCancellableCoroutine { waiting -> run(call) { if (waiting.isActive) waiting.resume(it) } }

    // ---------- 웹뷰 ----------

    /** page.js의 `window.page`에 있는 함수를 부름. [then]은 돌려받은 값의 JSON 글, 예외가 났으면 `null` */
    private fun run(
        call: String,
        then: (String) -> Unit = {},
    ) {
        if (resting) return
        if (ready) view.evaluateJavascript("page.$call") { then(it ?: "null") } else waiting += { run(call, then) }
    }

    // md와 ipynb의 스크립트는 정리와 CSP가 막음. html의 스크립트는 출처가 다른 틀 안에서만 돎
    private fun newView() =
        WebView(context).apply {
            fenceIn()
            // 화면을 다 읽기 전에 어두운 테마에서 흰 판이 번쩍이지 않게 함
            setBackgroundColor(Color.TRANSPARENT)
            webViewClient = Client()
            setFindListener { current, count, done -> if (done) listener.onFound(current, count) }
            if (site == null) {
                allowSmallText()
                addJavascriptInterface(Bridge(), "native")
            } else {
                // 다리를 붙이면 틀 안의 문서도 부를 수 있으므로 메시지 통로(connect)를 씀
                keepSiteApart(this@WebPage)
            }
            val screen = if (site == null) "page.html" else "html.html"
            fenceBrowser(app.mainExecutor) { loadUrl("$ORIGIN/$screen") }
        }

    /** 맨 위 화면(html.js)에만 메시지 통로를 넘김 */
    private fun connect(view: WebView) {
        val (mine, theirs) = view.createWebMessageChannel()
        mine.setWebMessageCallback(
            object : WebMessagePort.WebMessageCallback() {
                override fun onMessage(
                    port: WebMessagePort,
                    message: WebMessage,
                ) = heard(JSONObject(message.data.orEmpty()))
            },
        )
        port = mine
        view.postWebMessage(WebMessage("", arrayOf(theirs)), Uri.parse(ORIGIN))
    }

    private fun heard(message: JSONObject) {
        val args = message.getJSONArray("args")
        when (message.getString("name")) {
            "ready" -> start()
            "place" -> place = WebPlace(args.getInt(0), args.getDouble(1).toFloat())
            "slide" -> slide = WebSlide(args.getInt(0), args.getInt(1).takeIf { it > 0 })
            "history" -> {
                canUndo = args.getBoolean(0)
                canRedo = args.getBoolean(1)
            }
            "elsewhere" -> marksElsewhere = args.getBoolean(0)
            "link" -> listener.onLink(args.getString(0))
            "blocked" -> blocked = true
            "typing" -> typing = args.getBoolean(0)
            "filled" -> filled = true
            "at" -> deckWatch?.at(args.toDeckPlace())
            "lines" -> deckWatch?.lines(args.getInt(0), args.getJSONArray(1).each { getJSONObject(it).toClassLine() })
            "faded" -> onFaded()
        }
    }

    private fun start() {
        ready = true
        val calls = waiting.toList()
        waiting.clear()
        calls.forEach { it() }
    }

    private inner class Client : WebViewClient() {
        override fun shouldInterceptRequest(
            view: WebView,
            request: WebResourceRequest,
        ): WebResourceResponse? {
            // 문서에 든 그림. 밖에서 읽지 않음
            if (request.url.scheme == "data") return null
            if (site?.owns(request) == true) return site.answer(request)
            return app.assets.answer(request, headers)
        }

        override fun onPageFinished(
            view: WebView,
            url: String,
        ) {
            if (site != null && port == null) connect(view)
        }

        // 링크는 화면의 스크립트가 먼저 받아 넘김. 그 밖의 이동은 모두 막음
        override fun shouldOverrideUrlLoading(
            view: WebView,
            request: WebResourceRequest,
        ) = true

        override fun onRenderProcessGone(
            gone: WebView,
            detail: RenderProcessGoneDetail,
        ): Boolean {
            (gone.parent as? ViewGroup)?.removeView(gone)
            gone.destroy()
            forgetView()
            view = newView()
            listener.onRestarted()
            return true
        }
    }

    /** page.js가 부름. 웹뷰의 다른 스레드에서 옴 */
    private inner class Bridge {
        @JavascriptInterface
        fun ready() {
            main.post(::start)
        }

        @JavascriptInterface
        fun headings(json: String) {
            val all = JSONArray(json)
            val read = List(all.length()) { all.getJSONObject(it).run { WebHeading(getString("title"), getInt("depth")) } }
            main.post { headings = read }
        }

        @JavascriptInterface
        fun place(
            heading: Int,
            block: Int,
            offset: Float,
        ) {
            main.post {
                this@WebPage.heading = heading
                place = WebPlace(block, offset)
            }
        }

        @JavascriptInterface
        fun history(
            canUndo: Boolean,
            canRedo: Boolean,
        ) {
            main.post {
                this@WebPage.canUndo = canUndo
                this@WebPage.canRedo = canRedo
            }
        }

        @JavascriptInterface
        fun link(href: String) {
            main.post { listener.onLink(href) }
        }
    }

    private companion object {
        /** 종이 여백(CSS px). Hossam MD Viewer와 같은 0.5인치 */
        const val MARGIN = 48f
        const val A4_RATIO = 297f / 210f

        /** 웹뷰가 여백의 점 수를 pt로 읽음. 점과 pt가 같은 72라야 여백이 커져 본문 오른쪽이 잘리지 않음 */
        const val PRINT_DPI = 72

        /** CSS px를 인쇄 크기의 단위(1/1000인치)로 */
        fun mils(px: Float) = (px / 96 * 1000).roundToInt()
    }
}

/** 다 그은 선 하나 */
internal class WebStroke(
    private val points: List<Pt>,
    /** 0xRRGGBB */
    private val color: Int,
    private val width: Float,
    private val opacity: Float,
    private val marker: Boolean,
) {
    fun toJson(): String {
        val hex = color.toString(16).padStart(6, '0')
        return "{points:${points.toJson()},color:'#$hex',width:$width,opacity:$opacity,marker:$marker}"
    }
}

private fun <T> JSONArray.each(read: JSONArray.(Int) -> T) = List(length()) { read(it) }

private fun JSONArray.toDeckPlace() =
    DeckPlace(getInt(0), getInt(1), getDouble(2), getDouble(3), getDouble(4), getDouble(5), ownWidth = getDouble(6))

private fun JSONObject.toClassLine() =
    ClassLine(
        getJSONArray("points").each { getJSONArray(it).run { Spot(getDouble(0), getDouble(1)) } },
        getString("color"),
        getDouble("width"),
        getBoolean("marker"),
    )

private fun WebPlace.toJson() = "{block:$block,offset:$offset}"

private fun List<Pt>.toJson() = joinToString(",", "[", "]") { "[${it.x},${it.y}]" }
