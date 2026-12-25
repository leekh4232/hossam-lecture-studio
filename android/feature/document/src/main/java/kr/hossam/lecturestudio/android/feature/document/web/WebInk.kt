package kr.hossam.lecturestudio.android.feature.document.web

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kr.hossam.lecturestudio.android.core.data.settings.AppSettings
import kr.hossam.lecturestudio.android.core.data.settings.Settings
import kr.hossam.lecturestudio.android.core.model.BarPlace
import kr.hossam.lecturestudio.android.core.model.InkMath
import kr.hossam.lecturestudio.android.core.model.InkStyle
import kr.hossam.lecturestudio.android.core.model.InkTool
import kr.hossam.lecturestudio.android.core.model.InkTools
import kr.hossam.lecturestudio.android.core.model.Look
import kr.hossam.lecturestudio.android.core.model.PenKind
import kr.hossam.lecturestudio.android.core.model.Pt
import kr.hossam.lecturestudio.android.feature.document.ink.Handover
import kr.hossam.lecturestudio.android.feature.document.ink.InkTarget
import kr.hossam.lecturestudio.android.feature.document.ink.LiveStroke
import kr.hossam.lecturestudio.android.feature.document.ink.PRESENT_TOOLS
import kr.hossam.lecturestudio.android.feature.document.ink.PenPress
import kr.hossam.lecturestudio.android.feature.document.ink.fadingStyle
import kr.hossam.lecturestudio.android.feature.document.ink.firstFadingPen

/**
 * 웹뷰 문서의 판서. 고른 도구와 긋는 동안만 맡고, 다 그은 선과 되돌리기는 화면(ink.js)이 들고 있음.
 * 파일에 저장하지 않아 문서를 닫으면 사라짐. 도구 값은 PDF와 함께 씀. [density]는 CSS 1px의 화면 px
 */
@Stable
internal class WebInk(
    private val page: WebPage,
    private val settings: AppSettings,
    private val density: Float,
    private val scope: CoroutineScope,
) : InkTarget {
    /** 「메모·펜」 모드. 거짓이면 「보기」 */
    var markup by mutableStateOf(false)
        private set
    var tools by mutableStateOf(InkTools())
        private set

    /** 지워지는 펜을 쥐고 있는지 */
    var fading by mutableStateOf(false)
        private set
    var fadingPen by mutableStateOf(firstFadingPen(tools.presets))
        private set

    /** 고른 도구를 한 번 더 눌러 연 투명도 줄 */
    var moreOptions by mutableStateOf(false)
        private set
    override var options by mutableStateOf(Settings())
        private set

    override var drawing by mutableStateOf(false)

    // 화면에 아직 보내지 않은 지우개 자리. 화면이 그려질 때마다 모아서 보냄
    private var erasing: LiveStroke? = null
    private var sent = 0

    // PDF에서 고른 펜 종류. 여기서는 쓰지 않지만 도구 값을 저장할 때 잃지 않게 함
    private var pdfPen = PenKind.BALL

    init {
        scope.launch {
            settings.tools.collect {
                pdfPen = it.penKind
                tools = it.copy(penKind = PenKind.BALL)
            }
        }
    }

    /** 설정이 바뀌었음. 고른 색과 굵기는 새 목록에 맞춤 */
    fun follow(next: Settings) {
        val presets = next.presets
        if (presets != options.presets) {
            fadingPen = firstFadingPen(presets)
            tools = tools.withPresets(presets)
        }
        options = next
    }

    // ---------- 모드와 도구 ----------

    fun showMarkup(on: Boolean) {
        markup = on
        moreOptions = false
    }

    /** 도구 막대의 도구 단추. 고른 도구를 한 번 더 누르면 투명도 줄을 열고 닫음 */
    fun pressTool(tool: InkTool) {
        if (tool == held && !fading) moreOptions = !moreOptions else pickTool(tool)
    }

    /** 도구를 고르고 「메모·펜」 모드로 감 */
    fun pickTool(tool: InkTool) {
        showMarkup(true)
        fading = false
        change(tools.copy(tool = tool))
    }

    fun pickFading() {
        moreOptions = false
        fading = true
    }

    /** 지금 도구의 [index]번째 색. 그런 색이 없으면 거짓 */
    fun pickColor(index: Int): Boolean {
        if (index !in
            tools.presets
                .of(held)
                .colors.indices
        ) {
            return false
        }
        if (fading) fadingPen = fadingPen.copy(color = index) else change(tools.withColor(held, index))
        return true
    }

    fun pickWidth(width: Float) {
        if (fading) fadingPen = fadingPen.copy(width = width) else change(tools.withWidth(held, width))
    }

    fun change(next: InkTools) {
        if (next == tools) return
        tools = next
        scope.launch { settings.saveTools(next.copy(penKind = pdfPen)) }
    }

    fun toggleFingerDraws() {
        scope.launch { settings.update { it.copy(fingerDraws = !it.fingerDraws) } }
    }

    /** 화면 모양 [look]의 도구 막대를 옮김 */
    fun moveBar(
        look: Look,
        to: BarPlace,
    ) {
        options = options.withBar(look, to)
        scope.launch { settings.update { it.withBar(look, to) } }
    }

    // ---------- 긋기 ----------

    /** 쥔 도구. 지워지는 펜은 펜으로 침. PDF에서 고른 글 상자 같은 도구는 여기에 없으므로 펜으로 봄 */
    override val held: InkTool get() = if (fading || PRESENT_TOOLS.none { it.tool == tools.tool }) InkTool.PEN else tools.tool
    override val pxPerPt get() = CSS_PER_PT * density
    override val hasPanel get() = false

    // 화면(ink.js)은 선을 굵기가 일정한 SVG로 그려 결과 필압을 낼 수 없음. 그래서 늘 볼펜으로 그음
    override val hasPenKinds get() = false

    override fun styleOf(tool: InkTool): InkStyle? =
        if (fading && tool == InkTool.PEN) fadingPen.fadingStyle(tools.presets) else tools.style(tool)

    override fun begin(
        tool: InkTool,
        at: Offset,
        press: PenPress,
        jitter: Float,
    ): LiveStroke {
        val stroke = LiveStroke(page = 0, tool, mutableListOf(at.toCss()), gap = jitter / density)
        if (tool == InkTool.ERASER) {
            sent = 0
            erasing = stroke
            page.view.postOnAnimation(::sendErased)
        } else if (fading) {
            page.holdFading()
        }
        return stroke
    }

    override fun extend(
        stroke: LiveStroke,
        at: Offset,
        press: PenPress,
    ) {
        stroke.points += at.toCss()
    }

    override fun end(stroke: LiveStroke): Handover? {
        val style = styleOf(stroke.tool)
        if (style == null) {
            cancel()
            return null
        }
        val points = InkMath.smooth(stroke.points, stroke.gap)
        val ink = WebStroke(points, style.color, style.width * CSS_PER_PT, style.opacity, marker = stroke.tool == InkTool.MARKER)
        // 화면이 그리는 것과 판서 층이 넘기는 것 가운데 늦은 쪽에서 판서 층의 선을 지움
        var drawn = false
        var release: (() -> Unit)? = null
        val onDrawn: () -> Unit = {
            drawn = true
            release?.invoke()
        }
        if (fading && stroke.tool == InkTool.PEN) page.addFading(ink, options.fadeSeconds, onDrawn) else page.addInk(ink, onDrawn)
        return {
            release = it
            if (drawn) it()
        }
    }

    override fun cancel() {
        // 긋기 시작할 때 멈춘 지워지는 펜의 시간을 다시 셈
        if (fading) page.releaseFading(options.fadeSeconds)
        if (erasing == null) return
        sendErased()
        erasing = null
        page.endErase()
    }

    private fun sendErased() {
        val points = erasing?.points ?: return
        // 앞서 보낸 끝 점부터 이어야 사이가 비지 않음
        if (points.size > sent) page.erase(points.drop((sent - 1).coerceAtLeast(0)), tools.eraserWidth / 2 * CSS_PER_PT, tools.erasePart)
        sent = points.size
        page.view.postOnAnimation(::sendErased)
    }

    // 웹뷰 문서에는 누를 주석과 길게 누르는 판이 없음
    override fun tap(
        at: Offset,
        tolerance: Float,
    ) = Unit

    override fun openPanel(at: Offset) = Unit

    /** 두 손가락으로는 스크롤만 함. 글자 크기는 「더 보기」에서 바꿈 */
    override fun transform(
        pan: Offset,
        zoom: Float,
        centroid: Offset,
    ) = page.scrollBy(-pan.x, -pan.y)

    override fun settle() = Unit

    private fun Offset.toCss() = Pt(x / density, y / density)

    private companion object {
        /** 1pt는 1/72인치, CSS 1px은 1/96인치 */
        const val CSS_PER_PT = 96f / 72
    }
}
