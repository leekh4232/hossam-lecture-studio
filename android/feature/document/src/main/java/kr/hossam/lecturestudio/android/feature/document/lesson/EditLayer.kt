package kr.hossam.lecturestudio.android.feature.document.lesson

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import kr.hossam.lecturestudio.android.core.model.lesson.Box
import kr.hossam.lecturestudio.android.core.model.lesson.LessonMark
import kr.hossam.lecturestudio.android.core.model.lesson.Spot
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.engine.lesson.Held
import kr.hossam.lecturestudio.android.engine.lesson.Spread

/** 장면 편집에서 그림 위에 겹치는 층: 판서를 눌러 고르고, 끌어 옮기고, 손잡이로 크기를 바꾸고, 네모를 끌어 더함 */
@Composable
internal fun EditLayer(
    viewModel: LessonViewModel,
    editor: LessonEditor,
    ready: LessonLoad.Ready,
) {
    val latest by rememberUpdatedState(ready)
    // 더하려고 끄는 네모(화면 px)
    var drawn by remember { mutableStateOf<Rect?>(null) }
    val accent = MaterialTheme.colorScheme.primary
    val fill = MaterialTheme.colorScheme.surface
    Canvas(
        Modifier
            .fillMaxSize()
            .pointerInput(editor) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    val sight = sightOf(latest, size.toSize()) ?: return@awaitEachGesture
                    if (editor.busy) return@awaitEachGesture
                    if (editor.adding != null) {
                        dragBox(down) { drawn = it }
                        val box = drawn
                        drawn = null
                        when {
                            box == null -> Unit
                            minOf(box.width, box.height) < LEAST_BOX.toPx() -> viewModel.say(R.string.edit_box_small)
                            else -> editor.add(sight.toDocument(box))
                        }
                    } else {
                        grab(down, viewModel, editor, latest, sight)
                    }
                }
            },
    ) {
        drawn?.let { drawRect(accent, it.topLeft, it.size, style = Stroke(2.dp.toPx(), pathEffect = DASHES)) }
        // 장면과 화면의 크기가 바뀌면 다시 그림
        viewModel.shown
        val held = editor.held ?: return@Canvas
        val sight = sightOf(ready, size) ?: return@Canvas
        val handles = sight.handles(held, size, this)
        drawRect(accent, handles.frame.topLeft, handles.frame.size, style = Stroke(1.5.dp.toPx(), pathEffect = DASHES))
        for (at in handles.spots.values) {
            drawCircle(fill, HANDLE.toPx(), at)
            drawCircle(accent, HANDLE.toPx(), at, style = Stroke(3.dp.toPx()))
        }
    }
}

/** 네모를 끎. 손을 떼지 않고 끝났으면 null을 알림 */
private suspend fun AwaitPointerEventScope.dragBox(
    down: PointerInputChange,
    onDrag: (Rect?) -> Unit,
) {
    val ended =
        drag(down.id) {
            onDrag(rectOf(down.position, it.position))
            it.consume()
        }
    if (!ended) onDrag(null)
}

/** 손잡이나 판서를 쥐면 끌고, 움직이지 않고 떼면 그 자리의 판서를 고름 */
private suspend fun AwaitPointerEventScope.grab(
    down: PointerInputChange,
    viewModel: LessonViewModel,
    editor: LessonEditor,
    ready: LessonLoad.Ready,
    sight: Sight,
) {
    val handles = editor.held?.let { sight.handles(it, size.toSize(), this) }
    val under = sight.markAt(down.position, ready, viewModel.now, this)
    val grab = handles?.grabAt(down.position, HANDLE_REACH.toPx())
    val first = awaitTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
    if (first == null) {
        // 다른 곳이 손짓을 가져갔으면 누른 것이 아님
        if (currentEvent.changes.any { it.id == down.id && it.pressed }) return
        if (grab == null || under != null) viewModel.pickMark(under)
        return
    }
    if (grab == null) {
        if (under == null || !viewModel.pickMark(under)) return
    }
    val part = grab ?: Grab.BODY
    val move = { change: PointerInputChange ->
        val by = change.position - down.position
        editor.drag(part, by.x / sight.scale, by.y / sight.scale, sight.spread)
        change.consume()
    }
    move(first)
    if (drag(first.id, move)) editor.drop(part) else editor.cancelDrag()
}

private fun rectOf(
    a: Offset,
    b: Offset,
) = Rect(minOf(a.x, b.x), minOf(a.y, b.y), maxOf(a.x, b.x), maxOf(a.y, b.y))

/** 화면 px과 문서의 자리를 서로 바꿈. [scale]은 문서의 1이 화면에서 차지하는 px */
private class Sight(
    private val placed: Placed,
    val spread: Spread,
) {
    val scale = placed.scale * spread.scale
    private val left = placed.left + spread.left * placed.scale
    private val top = placed.top + spread.top * placed.scale

    fun toDocument(rect: Rect) =
        Box((rect.left - left) / scale, (rect.top - top) / scale, (rect.right - left) / scale, (rect.bottom - top) / scale)

    private fun toScreen(box: Box) =
        Rect(
            (left + box.left * scale).toFloat(),
            (top + box.top * scale).toFloat(),
            (left + box.right * scale).toFloat(),
            (top + box.bottom * scale).toFloat(),
        )

    private fun toScreen(spot: Spot) = toScreen(Box(spot.x, spot.y, spot.x, spot.y)).topLeft

    /** [at]에 있는 판서. 겹쳤으면 작은 것. 얇은 밑줄도 손가락으로 누를 수 있게 둘레를 넓혀 봄 */
    fun markAt(
        at: Offset,
        ready: LessonLoad.Ready,
        now: Double,
        density: Density,
    ): LessonMark? {
        val times = ready.opened.times
        val near = with(density) { NEAR.toPx() }
        return times.scenes[times.sceneAt(now)]
            .marks
            .filter { it.drawnAt(now) != null }
            .mapNotNull { mark -> mark.frame?.let { mark to toScreen(it) } }
            .filter { (_, frame) -> frame.inflate(near).contains(at) }
            .minByOrNull { (_, frame) -> frame.width * frame.height }
            ?.first
    }

    /** [held]의 둘레와 손잡이. 작은 판서는 손잡이가 겹치지 않게 바깥으로 밀고, 화면 밖으로는 나가지 않게 함 */
    fun handles(
        held: Held,
        room: Size,
        density: Density,
    ): Handles =
        with(density) {
            val real = toScreen(held.mark.frameIn(held.boxes))
            val wide = maxOf(real.width / 2 + GAP.toPx(), LEAST_HALF.toPx())
            val high = maxOf(real.height / 2 + GAP.toPx(), LEAST_HALF.toPx())
            val inset = HANDLE.toPx() + GAP.toPx()
            val middle = real.center
            val frame =
                Rect(
                    maxOf(middle.x - wide, inset),
                    maxOf(middle.y - high, inset),
                    minOf(middle.x + wide, room.width - inset),
                    minOf(middle.y + high, room.height - inset),
                )
            val corners =
                mapOf(
                    Grab.TOP_LEFT to frame.topLeft,
                    Grab.TOP_RIGHT to frame.topRight,
                    Grab.BOTTOM_LEFT to frame.bottomLeft,
                    Grab.BOTTOM_RIGHT to frame.bottomRight,
                )
            val start = startOf(held, spread.unit)?.let { mapOf(Grab.START to toScreen(it)) }.orEmpty()
            Handles(frame, if (held.mark.step.ink != null) emptyMap() else start + corners)
        }
}

private class Handles(
    val frame: Rect,
    val spots: Map<Grab, Offset>,
) {
    /** [at]에서 쥐는 것. 손잡이가 몸통보다 먼저임 */
    fun grabAt(
        at: Offset,
        reach: Float,
    ): Grab? =
        spots.entries
            .filter { (_, spot) -> (spot - at).getDistance() <= reach }
            .minByOrNull { (_, spot) -> (spot - at).getDistance() }
            ?.key
            ?: Grab.BODY.takeIf { frame.contains(at) }
}

private fun sightOf(
    ready: LessonLoad.Ready,
    room: Size,
): Sight? {
    val video = ready.opened.lesson!!.video
    return ready.picture.spread?.let { Sight(placeOf(room, video.width, video.height), it) }
}

private val DASHES = PathEffect.dashPathEffect(floatArrayOf(12f, 8f))

/** 손잡이의 반지름과, 손가락으로 쥘 수 있는 거리. 쥐는 자리의 지름은 48dp보다 큼 */
private val HANDLE = 9.dp
private val HANDLE_REACH = 26.dp

/** 판서와 둘레 사이 */
private val GAP = 6.dp

/** 둘레의 가운데에서 변까지 가장 가까운 거리. 두 손잡이 사이에 몸통을 쥘 곳이 남음 */
private val LEAST_HALF = 44.dp

/** 누른 곳에서 이만큼 떨어진 판서까지 고름 */
private val NEAR = 14.dp

/** 이보다 작은 네모는 잘못 누른 것으로 봄 */
private val LEAST_BOX = 6.dp
