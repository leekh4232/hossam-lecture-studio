package kr.hossam.lecturestudio.android.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BarPlaceTest {
    private val board = BarBoard(width = 1000f, height = 600f, margin = 16f, grip = 24f, reach = 40f)

    private fun boxAt(
        at: Pair<Float, Float>,
        width: Float,
        height: Float,
    ) = FloatRect(at.first, at.second, at.first + width, at.second + height)

    @Test
    fun dockedBarTouchesItsEdge() {
        assertEquals(300f to 536f, board.barAt(BarPlace(), 400f, 48f))
        assertEquals(300f to 16f, board.barAt(BarPlace(BarEdge.TOP), 400f, 48f))
        assertEquals(16f to 100f, board.barAt(BarPlace(BarEdge.LEFT), 48f, 400f))
        assertEquals(936f to 100f, board.barAt(BarPlace(BarEdge.RIGHT), 48f, 400f))
    }

    @Test
    fun floatingBarStaysOnScreenAfterRotation() {
        for (screen in listOf(board, BarBoard(600f, 1000f, 16f, 24f, 40f), BarBoard(300f, 200f, 16f, 24f, 40f))) {
            for (x in listOf(-1f, 0f, 0.5f, 1f, 2f)) {
                val width = minOf(400f, screen.width - 32f)
                val (left, top) = screen.barAt(BarPlace(BarEdge.FLOAT, x, x), width, 48f)
                assertTrue(left >= 16f && left + width <= screen.width - 16f + 1e-3f)
                assertTrue(top >= 16f && top + 48f <= screen.height - 16f + 1e-3f)
            }
        }
    }

    @Test
    fun droppedNearAnEdgeDocks() {
        val drop = { left: Float, top: Float -> board.dropped(BarPlace(), boxAt(left to top, 400f, 48f), left + 24f, top + 24f) }
        assertEquals(BarEdge.BOTTOM, drop(300f, 530f).edge)
        assertEquals(BarEdge.TOP, drop(300f, 30f).edge)
        assertEquals(BarEdge.LEFT, drop(16f, 300f).edge)
        assertEquals(BarEdge.FLOAT, drop(300f, 300f).edge)
        // 막대 오른쪽 끝이 화면 끝에 닿아도 손가락이 멀면 띄움
        assertEquals(BarEdge.FLOAT, drop(584f, 300f).edge)
        val byFinger = board.dropped(BarPlace(), boxAt(584f to 300f, 400f, 48f), 980f, 324f)
        assertEquals(BarEdge.RIGHT, byFinger.edge)
    }

    @Test
    fun uprightBarIsPulledOffItsEdge() {
        val left = BarPlace(BarEdge.LEFT)
        // 세로 막대는 위아래 끝에 거의 닿아도 손가락이 멀면 위나 아래에 붙지 않음
        assertEquals(BarEdge.FLOAT, board.dropped(left, boxAt(200f to 16f, 48f, 568f), 224f, 60f).edge)
        assertEquals(BarEdge.TOP, board.dropped(left, boxAt(200f to 16f, 48f, 568f), 224f, 20f).edge)
    }

    @Test
    fun floatingBarComesBackWhereItWasDropped() {
        val place = board.dropped(BarPlace(), boxAt(210f to 330f, 400f, 48f), 234f, 354f)
        val (left, top) = board.barAt(place, 400f, 48f)
        assertEquals(210f, left, 1e-3f)
        assertEquals(330f, top, 1e-3f)
        // 붙였다가 다시 띄워도 같은 자리
        assertEquals(place, board.dropped(place, boxAt(300f to 16f, 400f, 48f), 324f, 40f).copy(edge = BarEdge.FLOAT))
    }

    @Test
    fun stripOpensAwayFromTheEdge() {
        val strip = { edge: BarEdge, bar: FloatRect -> board.stripAt(edge, bar, 100f, 48f, 8f) }
        assertEquals(450f to 480f, strip(BarEdge.BOTTOM, boxAt(300f to 536f, 400f, 48f)))
        assertEquals(450f to 72f, strip(BarEdge.TOP, boxAt(300f to 16f, 400f, 48f)))
        assertEquals(72f to 276f, strip(BarEdge.LEFT, boxAt(16f to 100f, 48f, 400f)))
        assertEquals(828f to 276f, strip(BarEdge.RIGHT, boxAt(936f to 100f, 48f, 400f)))
        assertEquals(450f to 156f, strip(BarEdge.FLOAT, boxAt(300f to 100f, 400f, 48f)))
        assertEquals(450f to 344f, strip(BarEdge.FLOAT, boxAt(300f to 400f, 400f, 48f)))
    }
}
