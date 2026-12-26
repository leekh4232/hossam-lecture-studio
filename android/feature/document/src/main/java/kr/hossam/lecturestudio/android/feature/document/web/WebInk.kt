package kr.hossam.lecturestudio.android.feature.document.web

import androidx.compose.runtime.Stable
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.CoroutineScope
import kr.hossam.lecturestudio.android.core.data.settings.AppSettings
import kr.hossam.lecturestudio.android.core.model.InkMath
import kr.hossam.lecturestudio.android.core.model.InkTool
import kr.hossam.lecturestudio.android.core.model.Pt
import kr.hossam.lecturestudio.android.feature.document.ink.Handover
import kr.hossam.lecturestudio.android.feature.document.ink.InkWatch
import kr.hossam.lecturestudio.android.feature.document.ink.LiveStroke
import kr.hossam.lecturestudio.android.feature.document.ink.LooseInk
import kr.hossam.lecturestudio.android.feature.document.ink.PenPress

/**
 * 웹뷰 문서의 판서. 고른 도구와 긋는 동안만 맡고, 다 그은 선과 되돌리기는 화면(ink.js)이 들고 있음.
 * 파일에 저장하지 않아 문서를 닫으면 사라짐. 도구 값은 PDF와 함께 씀. [density]는 CSS 1px의 화면 px
 */
@Stable
internal class WebInk(
    private val page: WebPage,
    settings: AppSettings,
    private val density: Float,
    scope: CoroutineScope,
) : LooseInk(settings, scope) {
    override val canUndo get() = page.canUndo
    override val canRedo get() = page.canRedo
    override val hasFading get() = true

    var watch: InkWatch? = null

    override fun undo() = page.undo()

    override fun redo() = page.redo()

    override fun clear() = page.clearInk()

    private var live: LiveStroke? = null

    // 지우개가 지나간 점 가운데 화면에 보낸 수. 화면이 그려질 때마다 모아서 보냄
    private var sent = 0

    // 화면(ink.js)은 선을 굵기가 일정한 SVG로 그려 결과 필압을 낼 수 없음
    override val pxPerPt get() = CSS_PER_PT * density

    override fun begin(
        tool: InkTool,
        at: Offset,
        press: PenPress,
        jitter: Float,
    ): LiveStroke {
        val stroke = LiveStroke(page = 0, tool, mutableListOf(at.toCss()), jitter / density, tools, styleOf(tool), fades(tool))
        live = stroke
        if (tool == InkTool.ERASER) {
            sent = 0
            page.view.postOnAnimation(::sendErased)
        } else if (stroke.fades) {
            page.holdFading()
        }
        stroke.passed(stroke.points.first(), press)
        return stroke
    }

    override fun extend(
        stroke: LiveStroke,
        at: Offset,
        press: PenPress,
    ) {
        val point = at.toCss()
        stroke.points += point
        stroke.passed(point, press)
    }

    override fun end(stroke: LiveStroke): Handover? {
        val style = stroke.style
        if (style == null) {
            cancel()
            return null
        }
        live = null
        val points = InkMath.smooth(stroke.points, stroke.gap)
        val ink = WebStroke(points, style.color, style.width * CSS_PER_PT, style.opacity, marker = stroke.tool == InkTool.MARKER)
        watch?.wrote(stroke.page, stroke.drawn(points, style.copy(width = style.width * CSS_PER_PT)), stroke.fades)
        // 화면이 그리는 것과 판서 층이 넘기는 것 가운데 늦은 쪽에서 판서 층의 선을 지움
        var drawn = false
        var release: (() -> Unit)? = null
        val onDrawn: () -> Unit = {
            drawn = true
            release?.invoke()
        }
        if (stroke.fades) page.addFading(ink, options.fadeSeconds, onDrawn) else page.addInk(ink, onDrawn)
        return {
            release = it
            if (drawn) it()
        }
    }

    override fun cancel() {
        val stroke = live ?: return
        // 긋기 시작할 때 멈춘 지워지는 펜의 시간을 다시 셈
        if (stroke.fades) page.releaseFading(options.fadeSeconds)
        if (stroke.tool == InkTool.ERASER) {
            sendErased()
            page.endErase()
        }
        live = null
    }

    private fun sendErased() {
        val stroke = live?.takeIf { it.tool == InkTool.ERASER } ?: return
        val points = stroke.points
        // 앞서 보낸 끝 점부터 이어야 사이가 비지 않음
        val path = points.drop((sent - 1).coerceAtLeast(0))
        if (points.size > sent) page.erase(path, stroke.tools.eraserWidth / 2 * CSS_PER_PT, stroke.tools.erasePart)
        sent = points.size
        page.view.postOnAnimation(::sendErased)
    }

    /** 두 손가락으로는 스크롤만 함. 글자 크기는 「더 보기」에서 바꿈 */
    override fun transform(
        pan: Offset,
        zoom: Float,
        centroid: Offset,
    ) = page.scrollBy(-pan.x, -pan.y)

    private fun Offset.toCss() = Pt(x / density, y / density)

    private companion object {
        /** 1pt는 1/72인치, CSS 1px은 1/96인치 */
        const val CSS_PER_PT = 96f / 72
    }
}
