package kr.hossam.lecturestudio.android.core.model

/** 도구 막대를 붙인 가장자리. 이름은 설정에 저장되므로 바꾸지 않음 */
enum class BarEdge {
    BOTTOM,
    TOP,
    LEFT,
    RIGHT,

    /** 붙이지 않고 띄움 */
    FLOAT,
    ;

    /** 막대가 세로로 늘어서는지 */
    val isUpright get() = this == LEFT || this == RIGHT
}

/**
 * 도구 막대를 둔 자리. [x]·[y]는 띄웠을 때 손잡이가 있는 곳의 화면 대비 비율이라, 화면이 돌거나 막대 길이가 달라져도 맞음.
 * 가장자리에 붙여도 마지막으로 띄운 자리를 기억함
 */
data class BarPlace(
    val edge: BarEdge = BarEdge.BOTTOM,
    val x: Float = 0.2f,
    val y: Float = 0.7f,
)

/**
 * 도구 막대를 놓는 판의 셈. 단위는 px. 막대는 화면 끝에서 [margin]만큼 띄움.
 * 손잡이 가운데는 막대 왼쪽 위에서 가로세로 [grip]만큼 들어간 곳으로 치고, 가장자리에서 [reach] 안에 놓으면 붙음
 */
class BarBoard(
    val width: Float,
    val height: Float,
    private val margin: Float,
    private val grip: Float,
    private val reach: Float,
) {
    /** 막대의 왼쪽 위 */
    fun barAt(
        place: BarPlace,
        barWidth: Float,
        barHeight: Float,
    ): Pair<Float, Float> {
        val x =
            when (place.edge) {
                BarEdge.LEFT -> 0f
                BarEdge.RIGHT -> width
                BarEdge.FLOAT -> place.x * width - grip
                BarEdge.TOP, BarEdge.BOTTOM -> (width - barWidth) / 2
            }
        val y =
            when (place.edge) {
                BarEdge.TOP -> 0f
                BarEdge.BOTTOM -> height
                BarEdge.FLOAT -> place.y * height - grip
                BarEdge.LEFT, BarEdge.RIGHT -> (height - barHeight) / 2
            }
        return inside(x, y, barWidth, barHeight)
    }

    /** 왼쪽 위가 ([x], [y])인 것을 화면 안으로 당김 */
    fun inside(
        x: Float,
        y: Float,
        itemWidth: Float,
        itemHeight: Float,
    ): Pair<Float, Float> = inside(x, itemWidth, width) to inside(y, itemHeight, height)

    private fun inside(
        at: Float,
        length: Float,
        room: Float,
    ) = at.coerceIn(margin, maxOf(margin, room - margin - length))

    /**
     * 끌던 막대 [bar]를 손가락이 ([fingerX], [fingerY])일 때 놓으면 갈 자리. 막대의 긴 쪽은 늘 화면 끝에 가까우므로
     * 긴 쪽 방향의 가장자리는 손가락으로만 봄. [reach] 안에 가장자리가 없으면 띄움. [before]는 끌기 전 자리
     */
    fun dropped(
        before: BarPlace,
        bar: FloatRect,
        fingerX: Float,
        fingerY: Float,
    ): BarPlace {
        val upright = before.edge.isUpright
        val rooms =
            mapOf(
                BarEdge.LEFT to if (upright) bar.left else fingerX,
                BarEdge.RIGHT to width - if (upright) bar.right else fingerX,
                BarEdge.TOP to if (upright) fingerY else bar.top,
                BarEdge.BOTTOM to height - if (upright) fingerY else bar.bottom,
            )
        val (edge, room) = rooms.minBy { it.value }
        if (room <= reach) return before.copy(edge = edge)
        return BarPlace(BarEdge.FLOAT, (bar.left + grip) / width, (bar.top + grip) / height)
    }

    /** 막대 [bar]에 딸린 띠의 왼쪽 위. 붙인 가장자리의 반대쪽, 띄웠으면 위아래 가운데 넓은 쪽 */
    fun stripAt(
        edge: BarEdge,
        bar: FloatRect,
        stripWidth: Float,
        stripHeight: Float,
        gap: Float,
    ): Pair<Float, Float> {
        val above = edge == BarEdge.BOTTOM || edge == BarEdge.FLOAT && bar.top > height - bar.bottom
        val x =
            when (edge) {
                BarEdge.LEFT -> bar.right + gap
                BarEdge.RIGHT -> bar.left - gap - stripWidth
                else -> (bar.left + bar.right - stripWidth) / 2
            }
        val y =
            when {
                edge.isUpright -> (bar.top + bar.bottom - stripHeight) / 2
                above -> bar.top - gap - stripHeight
                else -> bar.bottom + gap
            }
        return inside(x, y, stripWidth, stripHeight)
    }
}
