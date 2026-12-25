package kr.hossam.lecturestudio.android.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InkMathTest {
    private val line = listOf(Pt(0f, 0f), Pt(100f, 0f))
    private val far = listOf(Pt(0f, 50f), Pt(100f, 50f))

    @Test
    fun smoothKeepsEndsAndStraightLines() {
        val drawn = (0..100).map { Pt(it.toFloat(), 0f) }
        assertEquals(line, InkMath.smooth(drawn, 1.5f))
    }

    @Test
    fun smoothRoundsCorners() {
        val smooth = InkMath.smooth(listOf(Pt(0f, 0f), Pt(50f, 0f), Pt(50f, 50f)), 1f)
        assertEquals(Pt(0f, 0f), smooth.first())
        assertEquals(Pt(50f, 50f), smooth.last())
        assertTrue(Pt(50f, 0f) !in smooth)
    }

    @Test
    fun eraseMissesLinesOutOfReach() {
        assertNull(InkMath.erase(listOf(line, far), listOf(Pt(50f, 25f)), 5f, part = false))
    }

    @Test
    fun eraseTakesWholeLines() {
        assertEquals(listOf(far), InkMath.erase(listOf(line, far), listOf(Pt(50f, 3f)), 5f, part = false))
    }

    @Test
    fun erasePartSplitsLine() {
        val left = InkMath.erase(listOf(line), listOf(Pt(50f, -10f), Pt(50f, 10f)), 5f, part = true)!!
        assertEquals(2, left.size)
        assertEquals(Pt(0f, 0f), left[0].first())
        assertTrue(left[0].last().x in 40f..45f)
        assertTrue(left[1].first().x in 55f..60f)
        assertEquals(Pt(100f, 0f), left[1].last())
    }

    /** 점이 드문 긴 선도 두 점 사이로 지나간 지우개에 닿음 */
    @Test
    fun eraseTouchesBetweenPoints() {
        assertEquals(emptyList<List<Pt>>(), InkMath.erase(listOf(line), listOf(Pt(33f, 0f)), 1f, part = false))
    }

    @Test
    fun erasePartKeepsPressure() {
        val pressed = listOf(Pt(0f, 0f, 0.2f, 10f), Pt(100f, 0f, 0.8f, 50f))
        val left = InkMath.erase(listOf(pressed), listOf(Pt(50f, 0f)), 5f, part = true)!!
        assertEquals(pressed.first(), left[0].first())
        assertEquals(pressed.last(), left[1].last())
        assertTrue(left[0].last().pressure in 0.4f..0.5f)
    }

    @Test
    fun eraseReachesTheEdgeOfThickLines() {
        val path = listOf(Pt(50f, 8f))
        assertNull(InkMath.erase(listOf(line), path, 5f, part = false))
        assertEquals(listOf(far), InkMath.erase(listOf(line, far), path, 5f, part = false) { 4f })
    }

    @Test
    fun screenOntoPageKeepsPointsOnPage() {
        val geometry = PageGeometry(listOf(PageSize(100f, 200f)), viewportWidth = 200f, viewportHeight = 400f, gap = 0f)
        val view = CanvasView(zoom = 1f, scroll = 0f, panX = 0f)
        assertEquals(Pt(50f, 25f), geometry.screenOntoPage(0, 100f, 50f, view))
        assertEquals(Pt(0f, 200f), geometry.screenOntoPage(0, -30f, 900f, view))
    }
}
