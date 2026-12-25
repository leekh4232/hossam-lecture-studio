package kr.hossam.lecturestudio.android.feature.document.ink

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import androidx.ink.authoring.ExperimentalCustomShapeWorkflowApi
import androidx.ink.authoring.InProgressShapesCompletedListener
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.authoring.InProgressStrokesFinishedListener
import androidx.ink.authoring.InProgressStrokesView
import androidx.ink.brush.Brush
import androidx.ink.brush.StockBrushes
import androidx.ink.strokes.Stroke
import kr.hossam.lecturestudio.android.core.model.InkStyle
import kr.hossam.lecturestudio.android.core.model.InkTool
import kr.hossam.lecturestudio.android.core.model.PenKind
import kotlin.concurrent.thread
import kotlin.math.roundToInt

/**
 * 문서 위에 겹치는 판서 층(ARCHITECTURE 「판서 길」). 그릴 입력만 받고 나머지는 아래 문서로 흘려보냄.
 * 긋는 동안은 Ink의 저지연 화면이 그리고, 다 그은 선은 [target]에 넘겨 문서와 함께 움직이게 함
 */
@SuppressLint("ViewConstructor", "RestrictedApi")
@OptIn(ExperimentalCustomShapeWorkflowApi::class)
internal class InkLayer(
    context: Context,
    private val target: InkTarget,
) : FrameLayout(context),
    InProgressStrokesFinishedListener,
    InProgressShapesCompletedListener<PenDrawing> {
    private val wet = InProgressStrokesView(context)

    // Ink의 붓으로 그릴 수 없는 펜은 여기에 그림
    private val shapes = if (target.hasPenKinds) PenShapesView(context) else null
    private val jitter = JITTER_DP * resources.displayMetrics.density
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    // 다 그었지만 아직 wet이나 shapes가 그리고 있는 선
    private val finishing = HashMap<InProgressStrokeId, Handover>()

    // 지금 긋는 선. 지우개는 wetLine이 없음
    private var live: LiveStroke? = null
    private var wetLine: WetLine? = null
    private var pointer = MotionEvent.INVALID_POINTER_ID

    // 손이 떨린 것보다 많이 움직였으면 참. 글 고르기에서 누름과 끌기를 나눔
    private var moved = false

    // 두 손가락 확대로 바뀐 뒤의 손가락 가운데와 벌어진 정도
    private var pinch: Pinch? = null

    private class Pinch(
        val centroid: Offset,
        val spread: Float,
    )

    private var lastDown = Offset.Zero

    // 손가락으로 그리는 중에도 가만히 누르고 있으면 도구 판을 엶
    private val longPress =
        Runnable {
            val at = lastDown
            stop()
            target.openPanel(at)
        }

    init {
        addView(wet)
        wet.addFinishedStrokesListener(this)
        shapes?.let {
            addView(it)
            it.customShapeWorkflow = PenWorkflow
            it.addCompletedShapesListener(this)
        }
    }

    // 저지연 화면의 크기. 이 층의 크기가 바뀌면 잠시 뒤에 따라감
    private var wetSize: IntSize? = null
    private val fitWet: Runnable =
        Runnable {
            if (live != null) return@Runnable fitWetLater()
            wetSize = null
            requestLayout()
        }

    private fun fitWetLater() {
        removeCallbacks(fitWet)
        postDelayed(fitWet, SETTLE_MS)
    }

    /**
     * 크기가 바뀌면 Ink(1.0.0)가 그리던 버퍼를 바로 닫음. 화면 녹화를 끝낼 때처럼 화면이 한꺼번에 다시 짜이는 동안 닫으면
     * 안드로이드의 그리기 스레드가 죽어 앱이 꺼지므로, 자리가 잡힌 뒤에 맞춤
     */
    override fun onMeasure(
        widthMeasureSpec: Int,
        heightMeasureSpec: Int,
    ) {
        val size = IntSize(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec))
        setMeasuredDimension(size.width, size.height)
        val fitted = wetSize ?: size.also { wetSize = it }
        if (fitted == size) removeCallbacks(fitWet) else fitWetLater()
        val width = MeasureSpec.makeMeasureSpec(fitted.width, MeasureSpec.EXACTLY)
        val height = MeasureSpec.makeMeasureSpec(fitted.height, MeasureSpec.EXACTLY)
        for (i in 0 until childCount) getChildAt(i).measure(width, height)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // 첫 획이 늦지 않게 미리 준비함
        wet.eagerInit()
        shapes?.let {
            it.eagerInit()
            thread(name = "grain") { PenKind.entries.forEach { pen -> pen.look.prepare() } }
        }
    }

    override fun onDetachedFromWindow() {
        stop()
        removeCallbacks(fitWet)
        super.onDetachedFromWindow()
    }

    override fun onInterceptTouchEvent(event: MotionEvent) = true

    // 판서 층은 누르는 단추가 아니라 performClick이 없음
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> return start(event)
            MotionEvent.ACTION_POINTER_DOWN -> if (isFinger(event)) startPinch(event)
            MotionEvent.ACTION_MOVE -> if (pinch != null) movePinch(event) else extend(event)
            MotionEvent.ACTION_POINTER_UP -> if (pinch != null) pinch = pinchOf(event, without = event.actionIndex)
            MotionEvent.ACTION_UP -> {
                if (pinch != null) target.settle()
                pinch = null
                // 손바닥으로 밝혀진 닿음(API 33부터)
                if (event.flags and MotionEvent.FLAG_CANCELED != 0) stop() else finish(event)
            }
            MotionEvent.ACTION_CANCEL -> {
                pinch = null
                stop()
            }
        }
        return true
    }

    private fun start(event: MotionEvent): Boolean {
        val options = target.options
        val tool =
            inkToolFor(event.getToolType(0), event.buttonState, target.held, options.fingerDraws, options.sideButton) ?: return false
        // 쪽 판이 같은 움직임으로 스크롤하지 않게 함
        parent.requestDisallowInterceptTouchEvent(true)
        requestUnbufferedDispatch(event)
        lastDown = Offset(event.x, event.y)
        moved = false
        if (isFinger(event) && target.hasPanel) postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
        pointer = event.getPointerId(0)
        val stroke = target.begin(tool, lastDown, pressOf(event, 0), jitter) ?: return true
        live = stroke
        target.drawing = true
        wetLine =
            if (stroke.drawing != null && shapes != null) {
                ShapeLine(shapes, event, stroke.drawing)
            } else {
                target.styleOf(tool)?.let { BrushLine(event, it) }
            }
        return true
    }

    private fun extend(event: MotionEvent) {
        val index = event.findPointerIndex(pointer)
        if (index < 0) return
        val at = Offset(event.getX(index), event.getY(index))
        if ((at - lastDown).getDistance() > slop) {
            moved = true
            removeCallbacks(longPress)
        }
        val stroke = live ?: return
        if (stroke.tool == InkTool.SELECT && !moved) return
        // 한 번에 묶여 온 중간 점도 모두 씀
        for (i in 0 until event.historySize) {
            target.extend(stroke, Offset(event.getHistoricalX(index, i), event.getHistoricalY(index, i)), pressOf(event, index, i))
        }
        target.extend(stroke, at, pressOf(event, index))
        wetLine?.extend(event)
    }

    private fun finish(event: MotionEvent) {
        removeCallbacks(longPress)
        val stroke = live ?: return
        val at = Offset(event.x, event.y)
        if (stroke.tool == InkTool.SELECT && !moved) {
            target.tap(at, TOLERANCE_DP * resources.displayMetrics.density)
            return forget()
        }
        target.extend(stroke, at, pressOf(event, 0))
        val handover = target.end(stroke)
        val line = wetLine
        if (line != null && handover != null) {
            finishing[line.id] = handover
            line.finish(event)
        }
        forget()
    }

    /** 긋던 선을 버림 */
    private fun stop() {
        removeCallbacks(longPress)
        wetLine?.cancel()
        if (live != null) target.cancel()
        forget()
    }

    private fun forget() {
        live = null
        target.drawing = false
        wetLine = null
        pointer = MotionEvent.INVALID_POINTER_ID
    }

    override fun onStrokesFinished(strokes: Map<InProgressStrokeId, Stroke>) {
        for (id in strokes.keys) finishing.remove(id)?.invoke { wet.removeFinishedStrokes(setOf(id)) }
    }

    override fun onShapesCompleted(shapes: Map<InProgressStrokeId, PenDrawing>) {
        for (id in shapes.keys) finishing.remove(id)?.invoke { this.shapes?.removeCompletedShapes(setOf(id)) }
    }

    private fun startPinch(event: MotionEvent) {
        stop()
        pinch = pinchOf(event)
    }

    private fun movePinch(event: MotionEvent) {
        val from = pinch ?: return
        val to = pinchOf(event)
        val zoom = if (from.spread > 0 && to.spread > 0) to.spread / from.spread else 1f
        target.transform(to.centroid - from.centroid, zoom, from.centroid)
        pinch = to
    }

    /** [without]번째 손가락은 떼는 중이라 빼고 셈 */
    private fun pinchOf(
        event: MotionEvent,
        without: Int = -1,
    ): Pinch {
        val points = (0 until event.pointerCount).filter { it != without }.map { Offset(event.getX(it), event.getY(it)) }
        val centroid = points.reduce(Offset::plus) / points.size.toFloat()
        return Pinch(centroid, points.map { (it - centroid).getDistance() }.average().toFloat())
    }

    /** [index]번째 손가락이나 펜의 힘과 기울기. [past]가 있으면 묶여 온 중간 점의 것. S펜만 재고, 손가락이 주는 힘은 믿을 수 없어 쓰지 않음 */
    private fun pressOf(
        event: MotionEvent,
        index: Int,
        past: Int? = null,
    ): PenPress {
        val at = if (past != null) event.getHistoricalEventTime(past) else event.eventTime
        if (event.getToolType(index) != MotionEvent.TOOL_TYPE_STYLUS) return PenPress(at = at)
        val read = { axis: Int -> if (past != null) event.getHistoricalAxisValue(axis, index, past) else event.getAxisValue(axis, index) }
        val tilt = Math.toDegrees(read(MotionEvent.AXIS_TILT).toDouble()).toFloat()
        return PenPress(read(MotionEvent.AXIS_PRESSURE).coerceIn(0f, 1f), tilt.coerceIn(0f, 90f), at)
    }

    private fun isFinger(event: MotionEvent) = event.getToolType(event.actionIndex) == MotionEvent.TOOL_TYPE_FINGER

    private fun brush(style: InkStyle): Brush {
        val width = style.width * target.pxPerPt
        val argb = ((style.opacity * 255).roundToInt() shl 24) or style.color
        return Brush.createWithColorIntArgb(StockBrushes.marker(), argb, width, BRUSH_EPSILON)
    }

    /** 저지연 화면 둘 가운데 하나가 그리고 있는 선 */
    private interface WetLine {
        val id: InProgressStrokeId

        fun extend(event: MotionEvent)

        fun finish(event: MotionEvent)

        fun cancel()
    }

    private inner class BrushLine(
        event: MotionEvent,
        style: InkStyle,
    ) : WetLine {
        override val id = wet.startStroke(event, pointer, brush(style))

        override fun extend(event: MotionEvent) = wet.addToStroke(event, pointer, id)

        override fun finish(event: MotionEvent) = wet.finishStroke(event, pointer, id)

        override fun cancel() = wet.cancelStroke(id)
    }

    private inner class ShapeLine(
        private val view: PenShapesView,
        event: MotionEvent,
        drawing: PenDrawing,
    ) : WetLine {
        override val id = view.startShape(event, pointer, drawing, shapeToWorldTransform = drawing.toView)

        override fun extend(event: MotionEvent) = view.addToShape(event, pointer, id)

        override fun finish(event: MotionEvent) = view.finishShape(event, pointer, id)

        override fun cancel() = view.cancelShape(id)
    }

    private companion object {
        /** 층의 크기가 이만큼 그대로이면 자리가 잡힌 것으로 봄 */
        const val SETTLE_MS = 500L

        /** 긋는 손이 떨리는 폭. 이보다 작은 움직임은 다듬음 */
        const val JITTER_DP = 1.5f

        /** S펜으로 누를 때 주석 둘레의 여유 */
        const val TOLERANCE_DP = 6f

        /** 긋는 동안 선 가장자리를 얼마나 곱게 그릴지(px) */
        const val BRUSH_EPSILON = 0.1f
    }
}
