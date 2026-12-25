package kr.hossam.lecturestudio.android.feature.document.select

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import kr.hossam.lecturestudio.android.core.model.InkMath
import kr.hossam.lecturestudio.android.core.model.Pt
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.engine.api.MarkKind
import kr.hossam.lecturestudio.android.feature.document.ink.Bar
import kr.hossam.lecturestudio.android.feature.document.ink.InkSession
import kr.hossam.lecturestudio.android.feature.document.ink.nextTo
import kr.hossam.lecturestudio.android.feature.document.ink.onScreen
import kr.hossam.lecturestudio.android.feature.document.lock.LockMark

/** 고른 글의 칠, 양 끝 손잡이, 메뉴(S10) */
@Composable
internal fun SelectionOverlay(session: InkSession) {
    val selection = session.selection
    val found = selection.found ?: return
    val g = session.canvas.geometry ?: return
    val view = session.canvas.view
    val lines = found.areas.map { g.onScreen(found.page, it, view) }
    val first = lines.first()
    val last = lines.last()
    val accent = MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxSize()) {
        for (line in lines) drawRect(accent.copy(alpha = 0.3f), line.topLeft, line.size)
        drawHandle(first.topLeft, first.bottomLeft, accent)
        drawHandle(last.topRight, last.bottomRight, accent)
    }
    val drag = { at: Offset -> selection.drag(g.screenOntoPage(found.page, at.x, at.y, session.canvas.view)) }
    Handle(first.bottomLeft, first.centerLeft, onGrab = { selection.grab(start = true) }, drag, selection::drop)
    Handle(last.bottomRight, last.centerRight, onGrab = { selection.grab(start = false) }, drag, selection::drop)
    if (!selection.dragging) {
        val all = InkMath.bounds(found.areas.flatMap { listOf(Pt(it.left, it.top), Pt(it.right, it.bottom)) })
        SelectionBar(session, g.onScreen(found.page, all, view))
    }
}

private fun DrawScope.drawHandle(
    top: Offset,
    bottom: Offset,
    color: Color,
) {
    drawLine(color, top, bottom, 2.dp.toPx())
    val radius = HANDLE_RADIUS.toPx()
    drawRoundRect(color, bottom - Offset(radius, 0f), Size(radius * 2, radius * 2), CornerRadius(radius))
}

/** 손잡이를 누르는 칸. 그림은 [SelectionOverlay]가 그림. [tip]은 줄 아래 끝, [middle]은 줄 가운데 끝 */
@Composable
private fun Handle(
    tip: Offset,
    middle: Offset,
    onGrab: () -> Unit,
    onDrag: (Offset) -> Unit,
    onDrop: () -> Unit,
) {
    // 끄는 동안 칸이 움직이면 손가락 자리를 바로 셀 수 없으므로 잡은 자리에 그대로 둠
    var held by remember { mutableStateOf<Offset?>(null) }
    val now by rememberUpdatedState(Triple(tip, middle, onDrag))
    val grab by rememberUpdatedState(onGrab)
    val reach = with(LocalDensity.current) { HANDLE_REACH.toPx() }
    val at = held ?: tip
    Box(
        Modifier
            .offset { (at - Offset(reach, reach / 2)).round() }
            .size(HANDLE_REACH * 2)
            .pointerInput(Unit) {
                var to = Offset.Zero
                val end = {
                    held = null
                    onDrop()
                }
                detectDragGestures(
                    onDragStart = {
                        held = now.first
                        to = now.second
                        grab()
                    },
                    onDragEnd = end,
                    onDragCancel = end,
                ) { change, by ->
                    change.consume()
                    to += by
                    now.third(to)
                }
            },
    )
}

@Composable
private fun SelectionBar(
    session: InkSession,
    around: Rect,
) {
    val gap = with(LocalDensity.current) { BAR_GAP.toPx() }
    Bar(Modifier.nextTo(around, gap, session.canvas.room)) {
        Action(R.string.ink_copy, locked = !session.selection.canCopy) { session.takeSelection(share = false) }
        Action(R.string.select_highlight) { session.markSelection(MarkKind.HIGHLIGHT) }
        Action(R.string.select_underline) { session.markSelection(MarkKind.UNDERLINE) }
        Action(R.string.select_strike_out) { session.markSelection(MarkKind.STRIKE_OUT) }
        Action(R.string.ink_note, onClick = session::noteOnSelection)
        Action(R.string.action_share, locked = !session.selection.canCopy) { session.takeSelection(share = true) }
    }
}

/** 문서가 막아 둔([locked]) 일은 자물쇠를 붙이고, 누르면 까닭을 알림(S27) */
@Composable
private fun Action(
    @StringRes label: Int,
    locked: Boolean = false,
    onClick: () -> Unit,
) = TextButton(onClick) {
    if (locked) LockMark()
    Text(stringResource(label))
}

private val HANDLE_RADIUS = 9.dp
private val HANDLE_REACH = 24.dp

/** 손잡이를 가리지 않게 메뉴를 띄우는 거리 */
private val BAR_GAP = 28.dp
