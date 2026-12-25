package kr.hossam.lecturestudio.android.core.model

/** 쪽 크기. PDF 포인트(1/72인치) 단위이고 쪽 회전을 반영함 */
data class PageSize(
    val width: Float,
    val height: Float,
)

/** 정수 px 사각형. [right]·[bottom]은 들어가지 않음 */
data class IntRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width get() = right - left
    val height get() = bottom - top
}
