package kr.hossam.lecturestudio.android.feature.document.look

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kr.hossam.lecturestudio.android.core.model.BarBoard
import kr.hossam.lecturestudio.android.core.model.BarEdge
import kr.hossam.lecturestudio.android.core.model.BarPlace
import kr.hossam.lecturestudio.android.core.model.FloatRect
import kr.hossam.lecturestudio.android.core.ui.KEY_SIZE
import kr.hossam.lecturestudio.android.core.ui.LocalBarUpright
import kr.hossam.lecturestudio.android.core.ui.LocalLook
import kr.hossam.lecturestudio.android.core.ui.R
import kotlin.math.roundToInt

/** 손잡이를 끄는 동안의 자리. 좌표는 문서 위 판([Floats.board])의 px. 배치할 때 적은 크기와 자리를 끌기 시작할 때 읽음 */
@Stable
internal class BarDrag {
    /** 손가락 자리. 끌지 않으면 null */
    var finger by mutableStateOf<Offset?>(null)
        private set

    /** 손가락이 움직일 때마다 다시 그리지 않게, 끄는지만 볼 때 읽음 */
    val moving by derivedStateOf { finger != null }

    /** 지금 놓으면 붙을 가장자리. 바뀔 때만 다시 그리게 배치할 때 적어 둠 */
    var target by mutableStateOf<BarEdge?>(null)

    /** 막대 왼쪽 위에서 잡은 곳까지 */
    var grab = Offset.Zero
        private set

    /** 판에 놓인 막대. 위의 줄에 든 것이면 null */
    var bar: FloatRect? = null
    var board: BarBoard? = null

    /** 판 위끝에서 [board]까지 */
    var top = 0f

    fun start(
        at: Offset,
        grip: Float,
    ) {
        grab = bar?.let { at - Offset(it.left, it.top) } ?: Offset(grip, grip)
        finger = at
    }

    fun move(by: Offset) {
        finger = finger?.plus(by)
    }

    fun end() {
        finger = null
    }

    fun dropped(before: BarPlace): BarPlace? {
        val at = finger ?: return null
        return bar?.let { board?.dropped(before, it.copy(top = it.top - top, bottom = it.bottom - top), at.x, at.y - top) }
    }
}

/**
 * 문서 위에 도구 막대 [bar]를 놓는 판. 막대는 [ToolKit.place]의 가장자리에 붙거나 떠 있고, [BarHandle]로 옮김. [strip]은 막대에 딸린 띠.
 * 화면 끝에서 [margin]만큼, 위아래는 [top]과 [bottom]만큼 더 띄움. 판 자체는 입력을 받지 않아 막대 밖을 누른 것은 문서로 감
 */
@Composable
internal fun ToolBoard(
    kit: ToolKit,
    floats: Floats,
    margin: Dp,
    top: Dp = 0.dp,
    bottom: Dp = 0.dp,
    gap: Dp = 8.dp,
    modifier: Modifier = Modifier,
    strip: (@Composable () -> Unit)? = null,
    bar: @Composable () -> Unit,
) {
    val place = kit.place
    val drag = floats.drag
    val moving = drag.moving
    val target = MaterialTheme.colorScheme.primary
    val (barSpot, stripSpot) = place.edge.spots
    DisposableEffect(drag) { onDispose { drag.bar = null } }
    CompositionLocalProvider(LocalBarUpright provides place.edge.isUpright) {
        Layout(
            content = {
                Box((if (moving || barSpot == null) Modifier else floats.takes(barSpot)).then(modifier)) { bar() }
                Box((if (moving || strip == null || stripSpot == null) Modifier else floats.takes(stripSpot)).then(modifier)) {
                    if (!moving) strip?.invoke()
                }
            },
            modifier = Modifier.fillMaxSize().drawBehind { drawTarget(drag.target, target) },
        ) { (barItem, stripItem), constraints ->
            val width = constraints.maxWidth
            val height = (constraints.maxHeight - (top + bottom).roundToPx()).coerceAtLeast(0)
            val over = top.toPx()
            val board = BarBoard(width.toFloat(), height.toFloat(), margin.toPx(), GRIP.toPx(), REACH.toPx())
            val room =
                Constraints(
                    maxWidth = (width - margin.roundToPx() * 2).coerceAtLeast(0),
                    maxHeight = (height - margin.roundToPx() * 2).coerceAtLeast(0),
                )
            val barPart = barItem.measure(room)
            // 세로로 선 막대의 띠는 막대 옆에 놓이므로 그 폭을 뺌
            val beside = if (place.edge.isUpright) barPart.width + gap.roundToPx() else 0
            val stripPart = stripItem.measure(room.copy(maxWidth = (room.maxWidth - beside).coerceAtLeast(0)))
            layout(constraints.maxWidth, constraints.maxHeight) {
                val at = drag.finger?.minus(drag.grab)
                val barWidth = barPart.width.toFloat()
                val barHeight = barPart.height.toFloat()
                val (x, y) =
                    if (at ==
                        null
                    ) {
                        board.barAt(place, barWidth, barHeight)
                    } else {
                        board.inside(at.x, at.y - over, barWidth, barHeight)
                    }
                val box = FloatRect(x, y, x + barWidth, y + barHeight)
                drag.board = board
                drag.top = over
                drag.bar = box.copy(top = box.top + over, bottom = box.bottom + over)
                drag.target = drag.dropped(place)?.edge
                barPart.place(x.roundToInt(), (y + over).roundToInt())
                if (stripPart.width > 0) {
                    val (stripX, stripY) = board.stripAt(place.edge, box, stripPart.width.toFloat(), stripPart.height.toFloat(), gap.toPx())
                    stripPart.place(stripX.roundToInt(), (stripY + over).roundToInt())
                }
            }
        }
    }
}

/** 이 가장자리에 붙은 막대와 그 띠가 가리는 자리. 띄운 막대는 사용자가 비켜 놓으므로 셈하지 않음 */
private val BarEdge.spots: Pair<Spot?, Spot?>
    get() =
        when (this) {
            BarEdge.BOTTOM -> Spot.BOTTOM to Spot.BOTTOM_STRIP
            BarEdge.TOP -> Spot.TOP to Spot.TOP_STRIP
            BarEdge.LEFT -> Spot.LEFT to null
            BarEdge.RIGHT -> Spot.RIGHT to null
            BarEdge.FLOAT -> null to null
        }

/** 지금 놓으면 붙을 자리 */
private fun DrawScope.drawTarget(
    edge: BarEdge?,
    color: Color,
) {
    val thick = TARGET.toPx()
    val (at, area) =
        when (edge) {
            BarEdge.TOP -> Offset.Zero to Size(size.width, thick)
            BarEdge.BOTTOM -> Offset(0f, size.height - thick) to Size(size.width, thick)
            BarEdge.LEFT -> Offset.Zero to Size(thick, size.height)
            BarEdge.RIGHT -> Offset(size.width - thick, 0f) to Size(thick, size.height)
            BarEdge.FLOAT, null -> return
        }
    drawRoundRect(color.copy(alpha = 0.25f), at, area, CornerRadius(12.dp.toPx()))
}

/** 도구 막대의 손잡이. 끌면 옮기고, 누르면 붙일 자리를 고름. 접을 수 있는 줄이면 [onFold]도 메뉴에 둠 */
@Composable
internal fun BarHandle(
    kit: ToolKit,
    floats: Floats,
    onFold: (() -> Unit)? = null,
) {
    val upright = LocalBarUpright.current
    val drag = floats.drag
    var open by remember { mutableStateOf(false) }
    var self by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val now by rememberUpdatedState(kit)
    Box(
        Modifier
            .size(KEY_SIZE)
            .onPlaced { self = it }
            .clickable(onClickLabel = stringResource(R.string.bar_move), role = Role.Button) { open = true }
            .pointerInput(drag) {
                detectDragGestures(
                    onDragStart = { at -> floats.locate(self, at)?.let { drag.start(it, GRIP.toPx()) } },
                    onDragEnd = {
                        drag.dropped(now.place)?.let(now.onPlace)
                        drag.end()
                    },
                    onDragCancel = drag::end,
                ) { change, by ->
                    change.consume()
                    drag.move(by)
                }
            },
        Alignment.Center,
    ) {
        Icon(painterResource(R.drawable.ic_grip), stringResource(R.string.bar_handle), Modifier.rotate(if (upright) 90f else 0f))
        DropdownMenu(open, onDismissRequest = { open = false }) {
            val pick = { act: () -> Unit ->
                open = false
                act()
            }
            if (onFold != null) {
                DropdownMenuItem(text = { Text(stringResource(R.string.line_fold)) }, onClick = { pick(onFold) })
                HorizontalDivider()
            }
            for (edge in BarEdge.entries) {
                DropdownMenuItem(
                    text = { Text(stringResource(edge.label)) },
                    onClick = { pick { kit.onPlace(kit.place.copy(edge = edge)) } },
                    trailingIcon = {
                        if (edge == kit.place.edge) Icon(painterResource(R.drawable.ic_check), stringResource(R.string.bar_now))
                    },
                )
            }
            HorizontalDivider()
            val first = LocalLook.current.firstBar
            DropdownMenuItem(text = { Text(stringResource(R.string.bar_first)) }, onClick = { pick { kit.onPlace(first) } })
        }
    }
}

private val BarEdge.label
    @StringRes get() =
        when (this) {
            BarEdge.BOTTOM -> R.string.bar_bottom
            BarEdge.TOP -> R.string.bar_top
            BarEdge.LEFT -> R.string.bar_left
            BarEdge.RIGHT -> R.string.bar_right
            BarEdge.FLOAT -> R.string.bar_float
        }

/** 막대 왼쪽 위에서 손잡이 가운데까지 */
private val GRIP = 24.dp

/** 가장자리에서 이만큼 안에 놓으면 붙음 */
private val REACH = 40.dp

/** 붙을 자리를 칠하는 두께 */
private val TARGET = 72.dp
