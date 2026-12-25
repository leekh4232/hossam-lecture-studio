package kr.hossam.lecturestudio.android.feature.document.organize

import kr.hossam.lecturestudio.android.core.model.FloatRect
import kotlin.math.abs

/** 격자에 보이는 쪽 하나와 그 칸의 자리(격자 안 px) */
internal data class GridCell(
    val page: Int,
    val box: FloatRect,
)

/** 쪽 사이. [at]은 쪽을 넣을 자리이고, 그 표시는 [beside]쪽의 왼쪽([at]과 같을 때)이나 오른쪽에 그림 */
internal data class GridGap(
    val at: Int,
    val beside: Int,
)

/** 누른 쪽. 칸의 왼쪽과 오른쪽 끝 [edge]만큼은 쪽 사이로 쳐서 손가락으로도 사이를 누를 수 있게 함 */
internal fun List<GridCell>.pageAt(
    x: Float,
    y: Float,
    edge: Float,
): Int? = firstOrNull { (_, box) -> y in box.top..box.bottom && x > box.left + edge && x < box.right - edge }?.page

/** ([x], [y])에서 가장 가까운 쪽 사이. 맨 아랫줄보다 아래면 마지막 쪽 뒤. 보이는 쪽이 없으면 null */
internal fun List<GridCell>.gapAt(
    x: Float,
    y: Float,
): GridGap? {
    val last = lastOrNull() ?: return null
    if (y > last.box.bottom) return GridGap(last.page + 1, last.page)
    val nearest = minBy { (_, box) -> abs(y - y.coerceIn(box.top, box.bottom)) }
    val row = filter { it.box.top == nearest.box.top }
    val next = row.firstOrNull { (_, box) -> x < (box.left + box.right) / 2 }
    return if (next != null) GridGap(next.page, next.page) else GridGap(row.last().page + 1, row.last().page)
}

/** 끄는 손가락이 위아래 끝 [band] 안에 들어오면 한 번에 밀 거리. 끝에 가까울수록 빠르고 가장 빠를 때 [fastest] */
internal fun edgeScroll(
    y: Float,
    height: Float,
    band: Float,
    fastest: Float,
): Float =
    when {
        y < band -> -fastest * ((band - y) / band).coerceAtMost(1f)
        y > height - band -> fastest * ((y - height + band) / band).coerceAtMost(1f)
        else -> 0f
    }
