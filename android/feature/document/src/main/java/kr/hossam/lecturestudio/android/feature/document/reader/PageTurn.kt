package kr.hossam.lecturestudio.android.feature.document.reader

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import kr.hossam.lecturestudio.android.core.model.CanvasView
import kr.hossam.lecturestudio.android.core.model.PageGeometry
import kotlin.math.abs

/** 쪽을 넘기는 손짓 하나. [sideways]면 가로로 밂 */
internal class PageSwipe(
    val sideways: Boolean,
) {
    /** 넘기는 방향으로 민 px. 다른 방향으로 민 것은 버림 */
    var drag = 0f
        private set

    val dx get() = if (sideways) drag else 0f
    val dy get() = if (sideways) 0f else drag

    fun add(pan: Offset) {
        drag += if (sideways) pan.x else pan.y
    }
}

/** 지금 쪽이 제자리에서 [offset]px 밀린 모습. [beside]는 이어 보일 옆 쪽의 제자리이고, 옆 쪽이 없으면 null */
internal class Slide(
    val sideways: Boolean,
    val offset: Float,
    val beside: CanvasView?,
)

/** 손을 뗀 뒤 제자리로 가는 움직임 하나. [velocity]는 뗄 때의 px/s */
internal class Glide(
    val velocity: Float,
)

internal fun CanvasView.slidBy(
    offset: Float,
    sideways: Boolean,
) = if (sideways) copy(panX = panX - offset) else copy(scroll = scroll - offset)

/** [views]에 보이는 쪽과 그 쪽이 놓인 자리 */
internal fun PageGeometry.placedPages(views: List<CanvasView>) = views.flatMap { view -> visiblePages(view).map { it to view } }

/** 손가락을 뗄 때 쪽을 넘길지. [flick]보다 빠르면 튕긴 방향을, 아니면 [distance]에 견주어 넉넉히 밀었는지를 봄 */
internal fun turnsPage(
    drag: Float,
    velocity: Float,
    distance: Float,
    flick: Float,
) = if (abs(velocity) >= flick) drag * velocity > 0 else abs(drag) >= distance * TURNING_PART

/** 처음과 마지막 쪽에서 버티는 느낌. 밀수록 덜 밀리고 [distance]의 1/8을 넘지 않음 */
internal fun resisted(
    drag: Float,
    distance: Float,
): Float {
    val limit = distance / 8
    return limit * drag / (abs(drag) + limit * 2)
}

internal val GLIDE = spring(stiffness = Spring.StiffnessMediumLow, visibilityThreshold = 1f)

/** 이보다 빨리 튕기면 조금만 밀어도 넘김(초마다) */
internal val FLICK_SPEED = 400.dp

/** 천천히 밀었을 때 넘어가는 거리의 비율 */
private const val TURNING_PART = 0.2f
