package kr.hossam.lecturestudio.android.feature.document.ink

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kr.hossam.lecturestudio.android.core.model.CanvasView
import kr.hossam.lecturestudio.android.core.model.FloatRect
import kr.hossam.lecturestudio.android.core.model.InkTool
import kr.hossam.lecturestudio.android.core.model.PageGeometry
import kr.hossam.lecturestudio.android.core.model.PageRoom
import kr.hossam.lecturestudio.android.core.model.Pt
import kr.hossam.lecturestudio.android.feature.document.reader.PageCanvasState
import kr.hossam.lecturestudio.android.feature.document.reader.SWIPE_DISTANCE
import kr.hossam.lecturestudio.android.feature.document.select.SelectionOverlay
import kotlin.math.roundToInt

/**
 * 쪽 판 바로 위에 겹치는 판서: 쪽 그림에 아직 없는 선, 지우개 자리, 판서 층, 고른 글과 고른 주석, 글 쓰는 칸, 길게 누르기 판, 서명 창.
 * 판서 층은 쪽 판과 같은 Box에 바로 두어야 함. 다른 Box로 감싸면 Compose가 그 Box에서 멈춰 [InkLayer]가 흘려보낸 입력이 쪽 판에 가지 않음
 */
@Composable
internal fun BoxScope.InkOverlay(session: InkSession) {
    val layer = Modifier.matchParentSize().clipToBounds()
    Canvas(layer) {
        drawPending(session)
        drawEraser(session)
    }
    if (session.presenting != null) FadingInk(session, layer)
    LaunchedEffect(session) { snapshotFlow { session.canvas.view.page }.drop(1).collect { session.letGoHidden() } }
    if (session.markup) {
        val swipe = with(LocalDensity.current) { SWIPE_DISTANCE.toPx() }
        key(session) { AndroidView(factory = { InkLayer(it, PageInkTarget(session, swipe)) }, modifier = layer) }
    }
    Box(layer) {
        SelectionOverlay(session)
        PickedFrame(session)
        EditorOverlay(session)
        InkPanelPopup(session)
        SignatureDialog(session)
    }
}

/** 지워지는 펜의 선. 마지막 획을 마친 뒤 설정에서 정한 시간이 지나면 옅어지며 사라지고, 그 전에 또 그으면 함께 남음 */
@Composable
private fun FadingInk(
    session: InkSession,
    modifier: Modifier,
) {
    val alpha = remember(session) { Animatable(1f) }
    LaunchedEffect(session, session.fadingInk.size, session.drawingFading) {
        alpha.snapTo(1f)
        if (session.fadingInk.isEmpty() || session.drawingFading) return@LaunchedEffect
        delay(session.options.fadeSeconds * 1_000L)
        alpha.animateTo(0f, tween(FADE_OUT_MS))
        session.fadingInk.clear()
    }
    Canvas(modifier) {
        val g = session.canvas.geometry ?: return@Canvas
        drawInks(g, session.canvas, session.fadingInk, alpha.value)
    }
}

private fun DrawScope.drawPending(session: InkSession) {
    // 그릴 것이 없으면 자리를 읽지 않아, 쪽을 밀 때마다 다시 그리지 않음
    if (session.pending.isEmpty() && session.shaping == null) return
    val g = session.canvas.geometry ?: return
    drawInks(g, session.canvas, session.pending + listOfNotNull(session.shaping))
}

/** 화면에 놓인 쪽의 [inks]. 쪽을 넘기는 동안에는 옆 쪽의 것도 그 쪽과 함께 움직임 */
private fun DrawScope.drawInks(
    g: PageGeometry,
    canvas: PageCanvasState,
    inks: List<PendingInk>,
    alpha: Float = 1f,
) {
    for (view in canvas.views) {
        val visible = g.visiblePages(view)
        for (ink in inks) {
            if (!ink.shown || ink.page !in visible) continue
            if (ink.drawing != null) {
                drawPen(g, view, ink.page, ink.drawing)
            } else {
                drawLines(g, view, ink.page, ink.lines, inkColor(ink.style.color, ink.style.opacity * alpha), ink.style.width)
            }
        }
    }
}

/** 쪽 [page]의 [rect]가 화면에서 차지하는 자리 */
internal fun PageGeometry.onScreen(
    page: Int,
    rect: FloatRect,
    view: CanvasView,
): Rect {
    val origin = pageOnScreen(page, view)
    val scale = pxPerPt(view)
    return Rect(
        origin.left + rect.left * scale,
        origin.top + rect.top * scale,
        origin.left + rect.right * scale,
        origin.top + rect.bottom * scale,
    )
}

/** 화면의 [box] 아래에 둠. 아래에 자리가 없으면 위에 둠. 겹쳐 뜬 도구가 가리는 [room]은 비킴 */
internal fun Modifier.nextTo(
    box: Rect,
    gap: Float,
    room: PageRoom,
) = layout { measurable, constraints ->
    val top = maxOf(room.top, room.strip).roundToInt()
    val bottom = constraints.maxHeight - room.bottom.roundToInt()
    val left = room.left.roundToInt()
    val right = constraints.maxWidth - room.right.roundToInt()
    val placeable = measurable.measure(Constraints(maxWidth = (right - left).coerceAtLeast(0), maxHeight = constraints.maxHeight))
    layout(constraints.maxWidth, constraints.maxHeight) {
        val below = box.bottom + gap
        val y = if (below + placeable.height <= bottom) below else box.top - gap - placeable.height
        placeable.place(
            box.left.roundToInt().coerceIn(left, maxOf(left, right - placeable.width)),
            y.roundToInt().coerceIn(top, maxOf(top, bottom - placeable.height)),
        )
    }
}

/** 쪽 좌표의 선을 화면에 그림. [width]는 pt */
internal fun DrawScope.drawLines(
    g: PageGeometry,
    view: CanvasView,
    page: Int,
    lines: List<List<Pt>>,
    color: Color,
    width: Float,
) {
    val origin = g.pageOnScreen(page, view)
    val scale = g.pxPerPt(view)
    drawPath(pathOf(lines, Offset(origin.left, origin.top), scale), color, style = roundStroke(width * scale))
}

/** 판서 층이 긋는 동안 그린 것을 그대로 화면에 그림 */
private fun DrawScope.drawPen(
    g: PageGeometry,
    view: CanvasView,
    page: Int,
    drawing: PenDrawing,
) {
    val origin = g.pageOnScreen(page, view)
    val scale = g.pxPerPt(view)
    withTransform({
        translate(origin.left, origin.top)
        scale(scale, scale, Offset.Zero)
    }) { drawing.draw(drawContext.canvas.nativeCanvas) }
}

internal fun pathOf(
    lines: List<List<Pt>>,
    origin: Offset,
    scale: Float,
) = Path().apply {
    for (line in lines) {
        line.forEachIndexed { i, p ->
            val x = origin.x + p.x * scale
            val y = origin.y + p.y * scale
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
    }
}

internal fun roundStroke(width: Float) = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)

private fun DrawScope.drawEraser(session: InkSession) {
    val at: Offset = session.eraserAt ?: return
    val radius = session.tools.width(InkTool.ERASER) / 2 * session.canvas.pxPerPt
    drawCircle(Color.White.copy(alpha = 0.5f), radius, at)
    drawCircle(Color.Gray, radius, at, style = Stroke(1.dp.toPx()))
}

private const val FADE_OUT_MS = 500

/** 판서 색(0xRRGGBB)을 화면 색으로 */
internal fun inkColor(
    rgb: Int,
    opacity: Float = 1f,
) = Color(0xFF000000.toInt() or rgb).copy(alpha = opacity)
