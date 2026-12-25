package kr.hossam.lecturestudio.android.feature.document.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PageTurnTest {
    private fun turns(
        drag: Float,
        velocity: Float,
    ) = turnsPage(drag, velocity, distance = 1000f, flick = 400f)

    @Test
    fun turnsAfterLongDragOrQuickFlick() {
        assertEquals(true, turns(-300f, 0f))
        assertEquals(false, turns(-100f, 0f))
        assertEquals(true, turns(-30f, -500f))
        // 많이 밀었어도 되돌리는 쪽으로 튕기면 넘기지 않음
        assertEquals(false, turns(-300f, 500f))
    }

    @Test
    fun edgePagesMoveLittle() {
        assertEquals(0f, resisted(0f, 1000f))
        assertTrue(resisted(100f, 1000f) in 1f..50f)
        assertTrue(resisted(-5000f, 1000f) in -125f..-100f)
    }
}
