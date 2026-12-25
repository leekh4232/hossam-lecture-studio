package kr.hossam.lecturestudio.android.core.model

import kotlin.math.roundToInt

/** 녹화하는 동안의 화면(ARCHITECTURE 「영상 녹화」). [page]는 영상에 담는 문서 자리, [bar]는 도구 막대 자리이고 [upright]면 세로로 늘어섬 */
data class StagePlan(
    val page: IntRect,
    val bar: IntRect,
    val upright: Boolean,
)

/**
 * [width]×[height]를 [ratio](가로/세로)의 문서 자리와 막대 자리로 나눔. 막대는 위에 [above]만큼 두거나 오른쪽에 [beside]만큼 두고,
 * 문서가 더 커지는 쪽을 고름. 둘이 같으면 시스템 상태 표시줄이 내려올 때 막대를 덮게 위에 둠. [status]는 상태 표시줄의 높이이고,
 * 막대가 오른쪽이면 문서를 그 아래에 둠
 */
fun stagePlan(
    width: Int,
    height: Int,
    ratio: Float,
    above: Int,
    beside: Int,
    status: Int,
): StagePlan {
    val under = fit(0, above, width, height, ratio)
    val left = fit(0, status, width - beside, height, ratio)
    return if (under.width >= left.width) {
        StagePlan(under, IntRect(0, 0, width, above), upright = false)
    } else {
        StagePlan(left, IntRect(width - beside, 0, width, height), upright = true)
    }
}

/** 주어진 자리 안 가운데에 [ratio]로 가장 크게 놓은 사각형 */
private fun fit(
    left: Int,
    top: Int,
    right: Int,
    bottom: Int,
    ratio: Float,
): IntRect {
    val roomWidth = (right - left).coerceAtLeast(1)
    val roomHeight = (bottom - top).coerceAtLeast(1)
    val width = minOf(roomWidth, (roomHeight * ratio).roundToInt()).coerceAtLeast(1)
    val height = minOf(roomHeight, (width / ratio).roundToInt()).coerceAtLeast(1)
    val x = left + (roomWidth - width) / 2
    val y = top + (roomHeight - height) / 2
    return IntRect(x, y, x + width, y + height)
}
