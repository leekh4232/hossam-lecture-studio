package kr.hossam.lecturestudio.android.feature.document.ink

import androidx.compose.ui.geometry.Offset
import kr.hossam.lecturestudio.android.core.data.settings.Settings
import kr.hossam.lecturestudio.android.core.model.CanvasView
import kr.hossam.lecturestudio.android.core.model.InkStyle
import kr.hossam.lecturestudio.android.core.model.InkTool
import kr.hossam.lecturestudio.android.core.model.Pt

/** 판서 층([InkLayer])이 받은 입력을 넘길 문서. 자리는 모두 판서 층 안 px */
internal interface InkTarget {
    val options: Settings

    /** 쥔 도구 */
    val held: InkTool

    /** 선 굵기 1pt가 화면에서 차지하는 px */
    val pxPerPt: Float

    /** 손가락으로 길게 누르면 판을 여는지 */
    val hasPanel: Boolean

    /** 볼펜이 아닌 펜([PenDrawing])도 쓰는지 */
    val hasPenKinds: Boolean

    /** 긋거나 지우는 중인지. 판서 층이 알려 주고, 문서 위에 겹쳐 뜬 도구가 이것을 보고 비킴 */
    var drawing: Boolean

    /** [tool]로 그을 선의 모양. 긋지 않는 도구면 null */
    fun styleOf(tool: InkTool): InkStyle?

    /** 떨림 [jitter] px보다 작은 움직임은 다듬음. 그을 수 없는 자리면 null */
    fun begin(
        tool: InkTool,
        at: Offset,
        press: PenPress,
        jitter: Float,
    ): LiveStroke?

    fun extend(
        stroke: LiveStroke,
        at: Offset,
        press: PenPress,
    )

    /** 다 그은 선을 문서에 넣음. 선을 남기지 않는 도구면 null */
    fun end(stroke: LiveStroke): Handover?

    /** 긋던 것을 버림 */
    fun cancel()

    fun tap(
        at: Offset,
        tolerance: Float,
    )

    fun openPanel(at: Offset)

    /** 두 손가락으로 [pan]만큼 밀고 [centroid]를 가운데로 [zoom]배 함 */
    fun transform(
        pan: Offset,
        zoom: Float,
        centroid: Offset,
    )

    /** 두 손가락을 뗌 */
    fun settle()
}

/** 펜을 누르는 힘(0~1)과 눕힌 각도(°). 손가락처럼 잴 수 없으면 처음 값. [at]은 그 자리에 있던 때(`SystemClock.uptimeMillis`) */
internal data class PenPress(
    val pressure: Float = Pt.PRESSURE,
    val tilt: Float = 0f,
    val at: Long = 0,
)

/** 판서 층이 다 그은 선을 넘김. 문서가 그 선을 그린 뒤에 받은 함수를 부르면 판서 층이 자기 선을 지움 */
internal typealias Handover = (release: () -> Unit) -> Unit

/** PDF의 판서. 두 손가락으로 [swipeDistance]px 넘게 밀면 쪽을 넘김 */
internal class PageInkTarget(
    private val session: InkSession,
    private val swipeDistance: Float,
) : InkTarget {
    // 두 손가락을 댄 뒤로 움직인 정도. 두 손가락은 늘 [begin] 뒤에 오므로 거기서 비움
    private var pinchFrom: CanvasView? = null
    private var pinchPan = Offset.Zero
    private var pinchZoom = 1f

    override val options get() = session.options
    override val held get() = session.held
    override val pxPerPt get() = session.canvas.pxPerPt
    override val hasPanel get() = true
    override val hasPenKinds get() = true
    override var drawing by session::drawing

    override fun styleOf(tool: InkTool) = session.styleOf(tool)

    override fun begin(
        tool: InkTool,
        at: Offset,
        press: PenPress,
        jitter: Float,
    ): LiveStroke? {
        pinchFrom = null
        pinchPan = Offset.Zero
        pinchZoom = 1f
        // 움직이는 쪽에 그으면 펜 끝과 선이 어긋남
        session.canvas.stopSliding()
        return session.begin(tool, at, press, jitter)
    }

    override fun extend(
        stroke: LiveStroke,
        at: Offset,
        press: PenPress,
    ) = session.extend(stroke, at, press)

    override fun end(stroke: LiveStroke): Handover? {
        val ink = session.end(stroke) ?: return null
        // 같은 화면 갱신 안에서 넘겨야 선이 사라졌다 나타나지 않음
        return { release ->
            ink.shown = true
            release()
        }
    }

    override fun cancel() = session.cancel()

    override fun tap(
        at: Offset,
        tolerance: Float,
    ) = session.tap(at, tolerance)

    override fun openPanel(at: Offset) = session.openPanel(at)

    override fun transform(
        pan: Offset,
        zoom: Float,
        centroid: Offset,
    ) {
        if (pinchFrom == null) pinchFrom = session.canvas.view
        pinchPan += pan
        pinchZoom *= zoom
        session.canvas.transform(pan, zoom, centroid)
    }

    /** 손가락으로 그리는 동안에는 한 손가락으로 쪽을 넘길 수 없으므로, 확대하지 않고 두 손가락으로 민 것을 넘기기로 침 */
    override fun settle() {
        val canvas = session.canvas
        val from = pinchFrom
        canvas.settlePinch()
        val swiped = pinchZoom in 0.9f..1.1f && pinchPan.getDistance() > swipeDistance
        if (from != null && swiped) canvas.turnBySwipe(from, pinchPan)
    }
}
