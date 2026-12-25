package kr.hossam.lecturestudio.android.core.model

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** 도형 도구가 그리는 것. 이름은 임시 보관 기록과 설정에 남으므로 바꾸지 않음 */
enum class ShapeKind {
    SQUARE,
    CIRCLE,
    ARROW,
    ;

    /** [from]에서 [to]까지 끌 때 화면에 미리 그릴 선 */
    fun outline(
        from: Pt,
        to: Pt,
    ): List<List<Pt>> =
        when (this) {
            SQUARE -> listOf(listOf(from, Pt(to.x, from.y), to, Pt(from.x, to.y), from))
            CIRCLE -> {
                val middle = Pt((from.x + to.x) / 2, (from.y + to.y) / 2)
                val turn = { i: Int -> 2 * PI.toFloat() * i / CIRCLE_POINTS }
                listOf(
                    List(CIRCLE_POINTS + 1) {
                        Pt(middle.x + (to.x - from.x) / 2 * cos(turn(it)), middle.y + (to.y - from.y) / 2 * sin(turn(it)))
                    },
                )
            }
            ARROW -> {
                val angle = atan2(to.y - from.y, to.x - from.x)
                val barb = { turn: Float -> Pt(to.x - HEAD * cos(angle + turn), to.y - HEAD * sin(angle + turn)) }
                listOf(listOf(from, to), listOf(barb(-HEAD_TURN), to, barb(HEAD_TURN)))
            }
        }

    private companion object {
        const val CIRCLE_POINTS = 64

        // 화살촉 길이(pt)와 벌어진 각도(라디안). MuPDF가 그리는 OpenArrow와 비슷함
        const val HEAD = 9f
        const val HEAD_TURN = 0.5f
    }
}
