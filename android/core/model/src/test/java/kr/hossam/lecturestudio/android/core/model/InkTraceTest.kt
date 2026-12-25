package kr.hossam.lecturestudio.android.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InkTraceTest {
    private val drawn = (0..60).map { Pt(it.toFloat(), (it % 7).toFloat(), it / 60f, 30f) }

    /** 긋는 동안 그린 것과 저장한 것이 같으려면 낸 점이 바뀌지 않아야 함 */
    @Test
    fun givenPointsNeverChange() {
        val trace = InkTrace(1f)
        for (p in drawn) {
            val before = trace.points.toList()
            trace.add(p)
            assertEquals(before, trace.points.take(before.size))
        }
        val before = trace.points.toList()
        trace.finish()
        assertEquals(before, trace.points.take(before.size))
        assertEquals(drawn.first(), trace.points.first())
        assertEquals(drawn.last(), trace.points.last())
    }

    @Test
    fun dotKeepsTheStrongestPressure() {
        val trace = InkTrace(1f)
        for (pressure in listOf(0.1f, 0.6f, 0f)) trace.add(Pt(5f, 5f, pressure))
        trace.finish()
        assertTrue(trace.points.all { it.x == 5f && it.y == 5f })
        assertEquals(0.6f, trace.points.last().pressure, 0f)
    }
}
