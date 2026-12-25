package kr.hossam.lecturestudio.android.feature.document.ink

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kr.hossam.lecturestudio.android.core.model.FloatRect
import kr.hossam.lecturestudio.android.core.model.Pt
import kr.hossam.lecturestudio.android.engine.api.AnnotKind
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.roundToInt

/** 테두리에서 잡은 곳. [right]·[bottom]은 끌려 움직이는 모서리 */
internal sealed interface Grip {
    data object Inside : Grip

    data object Turn : Grip

    data class Corner(
        val right: Boolean,
        val bottom: Boolean,
    ) : Grip
}

/** 끄는 동안의 모습. 손을 떼면 문서에 넣음 */
private data class Preview(
    val rect: FloatRect,
    val degrees: Float = 0f,
)

/** 고른 주석의 테두리와 손잡이, 그 아래 막대(S16). 끌면 옮기고, 모서리는 크기, 위 손잡이는 돌리기, 길게 누르면 메뉴 */
@Composable
internal fun PickedFrame(session: InkSession) {
    val picked = session.picked ?: return
    val g = session.canvas.geometry ?: return
    val view = session.canvas.view
    val annot = picked.annot
    val scale = g.pxPerPt(view)
    val origin = g.pageOnScreen(picked.page, view)
    var preview by remember(picked) { mutableStateOf<Preview?>(null) }
    val margin = with(LocalDensity.current) { MARGIN.toPx() }
    val tolerance = with(LocalDensity.current) { TAP_TOLERANCE.toPx() }
    val accent = MaterialTheme.colorScheme.primary
    val paper = MaterialTheme.colorScheme.surface
    // 누르는 판은 고른 자리보다 손잡이만큼 큼. 끄는 동안에도 움직이지 않아야 손가락 자리를 바로 셈
    val left = origin.left + annot.rect.left * scale - margin
    val top = origin.top + annot.rect.top * scale - margin
    val width = annot.rect.width * scale
    val height = annot.rect.height * scale
    val box = Rect(margin, margin, margin + width, margin + height)
    val currentBox by rememberUpdatedState(box)
    val currentScale by rememberUpdatedState(scale)
    val currentCorner by rememberUpdatedState(Offset(left, top))

    Canvas(
        Modifier
            .layout { measurable, constraints ->
                val placeable =
                    measurable.measure(
                        Constraints.fixed(ceil(width + margin * 2).toInt(), ceil(height + margin * 2).toInt()),
                    )
                layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(left.roundToInt(), top.roundToInt()) }
            }.pointerInput(picked) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    val grip = gripAt(down.position, currentBox, HANDLE_REACH.toPx(), TURN_HANDLE.toPx(), annot.kind)
                    when (pressOf(down)) {
                        // 테두리 안의 빈 곳을 누르면 아래 있는 다른 것을 고르거나 놓음
                        Press.TAP -> session.tap(currentCorner + down.position, tolerance)
                        Press.LONG -> session.openPanel(currentCorner + down.position, forPicked = true)
                        Press.DRAG -> {
                            do {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                val by = (change.position - down.position) / currentScale
                                preview = drag(annot.rect, annot.kind, grip, by, change.position - currentBox.center)
                                change.consume()
                            } while (change.pressed)
                            preview?.let { drop(session, annot.rect, it) }
                        }
                    }
                }
            },
    ) {
        val shown = preview
        if (shown == null) {
            drawFrame(box, annot.kind, accent, paper)
            return@Canvas
        }
        val shownBox =
            Rect(
                Offset(
                    margin + (shown.rect.left - annot.rect.left) * scale,
                    margin + (shown.rect.top - annot.rect.top) * scale,
                ),
                Size(shown.rect.width * scale, shown.rect.height * scale),
            )
        rotate(shown.degrees, shownBox.center) {
            drawFrame(shownBox, annot.kind, accent, paper)
            // 판서는 옮겨질 모습도 보여 줌. 원래 것은 손을 뗄 때까지 그대로 있음
            translate(-left, -top) {
                val color = inkColor(annot.style.color, annot.style.opacity / 2)
                val lines = annot.lines.map { line -> line.map { it.mapped(annot.rect, shown.rect) } }
                drawLines(g, view, picked.page, lines, color, annot.style.width)
            }
        }
    }

    if (preview == null) {
        val gap = with(LocalDensity.current) { BAR_GAP.toPx() }
        PickedBar(
            session,
            picked,
            // 위에 둘 때 돌리기 손잡이도 비킴
            Modifier.nextTo(Rect(left + margin, top, left + margin + width, top + margin + height), gap, session.canvas.room),
        )
    }
}

private enum class Press { TAP, LONG, DRAG }

private suspend fun AwaitPointerEventScope.pressOf(down: PointerInputChange): Press =
    try {
        withTimeout(viewConfiguration.longPressTimeoutMillis) {
            var press: Press? = null
            while (press == null) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                press =
                    when {
                        change == null || !change.pressed -> Press.TAP
                        (change.position - down.position).getDistance() > viewConfiguration.touchSlop -> Press.DRAG
                        else -> null
                    }
            }
            press
        }
    } catch (_: PointerEventTimeoutCancellationException) {
        Press.LONG
    }

private fun DrawScope.drawFrame(
    box: Rect,
    kind: AnnotKind,
    accent: Color,
    paper: Color,
) {
    val line = Stroke(2.dp.toPx())
    val handle = { at: Offset ->
        drawCircle(paper, HANDLE_RADIUS.toPx(), at)
        drawCircle(accent, HANDLE_RADIUS.toPx(), at, style = line)
    }
    drawRect(accent, box.topLeft, box.size, style = line)
    if (kind.turns) {
        val turn = Offset(box.center.x, box.top - TURN_HANDLE.toPx())
        drawLine(accent, box.topCenter, turn, line.width)
        handle(turn)
    }
    if (kind.resizes) listOf(box.topLeft, box.topRight, box.bottomLeft, box.bottomRight).forEach(handle)
}

private fun drop(
    session: InkSession,
    from: FloatRect,
    to: Preview,
) {
    if (to.degrees != 0f) {
        session.turnPicked(to.degrees)
    } else if (to.rect != from) {
        session.movePicked(to.rect)
    }
}

/** 테두리 [box]에서 [at]이 잡는 곳. [reach]는 손잡이 둘레 여유, [turnGap]은 돌리기 손잡이가 테두리 위로 떨어진 거리 */
internal fun gripAt(
    at: Offset,
    box: Rect,
    reach: Float,
    turnGap: Float,
    kind: AnnotKind,
): Grip {
    if (kind.turns && (at - Offset(box.center.x, box.top - turnGap)).getDistance() <= reach) return Grip.Turn
    if (!kind.resizes) return Grip.Inside
    val right = at.x > box.center.x
    val bottom = at.y > box.center.y
    val corner = Offset(if (right) box.right else box.left, if (bottom) box.bottom else box.top)
    return if ((at - corner).getDistance() <= reach) Grip.Corner(right, bottom) else Grip.Inside
}

/** [by]는 끈 거리(pt), [fromCenter]는 테두리 가운데에서 손가락까지 */
private fun drag(
    rect: FloatRect,
    kind: AnnotKind,
    grip: Grip,
    by: Offset,
    fromCenter: Offset,
): Preview? =
    when (grip) {
        Grip.Turn -> Preview(rect, turnDegrees(fromCenter))
        is Grip.Corner -> Preview(if (kind == AnnotKind.PICTURE) scaled(rect, grip, by) else stretch(rect, grip, by))
        Grip.Inside ->
            Preview(FloatRect(rect.left + by.x, rect.top + by.y, rect.right + by.x, rect.bottom + by.y)).takeIf { kind.moves }
    }

/** 위를 0으로 시계 방향. 15° 단위로 맞춤 */
internal fun turnDegrees(fromCenter: Offset): Float {
    val degrees = Math.toDegrees(atan2(fromCenter.x, -fromCenter.y).toDouble())
    return (degrees / TURN_STEP).roundToInt() * TURN_STEP.toFloat()
}

/** 맞은편 모서리를 두고 늘림. [SMALLEST]보다 작아지지 않음 */
internal fun stretch(
    rect: FloatRect,
    grip: Grip.Corner,
    by: Offset,
) = FloatRect(
    left = if (grip.right) rect.left else minOf(rect.left + by.x, rect.right - SMALLEST),
    top = if (grip.bottom) rect.top else minOf(rect.top + by.y, rect.bottom - SMALLEST),
    right = if (grip.right) maxOf(rect.right + by.x, rect.left + SMALLEST) else rect.right,
    bottom = if (grip.bottom) maxOf(rect.bottom + by.y, rect.top + SMALLEST) else rect.bottom,
)

/** 가로세로 비율을 지켜 늘림 */
internal fun scaled(
    rect: FloatRect,
    grip: Grip.Corner,
    by: Offset,
): FloatRect {
    val free = stretch(rect, grip, by)
    val scale = maxOf(free.width / rect.width, free.height / rect.height)
    val width = rect.width * scale
    val height = rect.height * scale
    val left = if (grip.right) rect.left else rect.right - width
    val top = if (grip.bottom) rect.top else rect.bottom - height
    return FloatRect(left, top, left + width, top + height)
}

private fun Pt.mapped(
    from: FloatRect,
    to: FloatRect,
): Pt {
    val scaleX = if (from.width > 0) to.width / from.width else 1f
    val scaleY = if (from.height > 0) to.height / from.height else 1f
    return copy(x = to.left + (x - from.left) * scaleX, y = to.top + (y - from.top) * scaleY)
}

private val MARGIN = 48.dp
private val HANDLE_RADIUS = 7.dp
private val HANDLE_REACH = 22.dp
private val TURN_HANDLE = 28.dp
private val BAR_GAP = 14.dp
private const val TURN_STEP = 15
private const val SMALLEST = 4f

/** 손가락으로 누를 때 주석 둘레의 여유 */
internal val TAP_TOLERANCE = 12.dp
