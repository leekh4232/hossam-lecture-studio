package kr.hossam.lecturestudio.android.core.model.classroom

import kr.hossam.lecturestudio.android.core.model.lesson.Spot
import org.junit.Assert.assertEquals
import org.junit.Test

/** PC판 desktop/test/class.test.ts의 선 시험을 옮김 */
class ClassLinesTest {
    private val said = mutableListOf<List<Any>>()
    private var keeps = true
    private val lines =
        ClassLines(
            line = {
                said += listOf(it.id, if (it.isMarker) "highlighter" else "pen") + it.at
                keeps
            },
            gone = { ids, _ -> said += ids },
        )

    private fun across(
        y: Double,
        from: Double = 0.0,
        to: Double = 100.0,
    ) = ClassLine(listOf(Spot(from, y), Spot((from + to) / 2, y), Spot(to, y)), "#ff0000", 2.0)

    private fun write(
        line: ClassLine,
        before: List<ClassLine>,
        vararg at: Double,
    ) {
        lines.wrote(DrawnLine(line.copy(isMarker = true), line.points, at.toList()))
        lines.now(1, before + line, 900.0)
    }

    private fun told() = said.toList().also { said.clear() }

    @Test
    fun `a line is told as it was written, and goes and comes back by eraser and undo`() {
        val a = across(10.0)
        val b = across(50.0)
        write(a, emptyList(), 1.0, 2.0, 3.0)
        write(b, listOf(a), 4.0, 5.0, 6.0)
        assertEquals(listOf(listOf(1, "highlighter", 1.0, 2.0, 3.0), listOf(2, "highlighter", 4.0, 5.0, 6.0)), told())
        lines.now(1, listOf(b), 20.0)
        // 파일에 적으면 수를 어림함
        lines.now(1, listOf(across(10.01), b), 30.0)
        assertEquals(listOf(listOf(1), listOf(3, "highlighter", 30.0, 30.0, 30.0)), told())
        // 일부만 지움
        lines.now(1, listOf(across(10.01), across(50.0, 0.0, 40.0), across(50.0, 60.0, 100.0)), 40.0)
        assertEquals(listOf(listOf(2), listOf(4, "highlighter", 40.0, 40.0, 40.0), listOf(5, "highlighter", 40.0, 40.0, 40.0)), told())
    }

    @Test
    fun `lines of the document and those written while paused are never told`() {
        val own = across(10.0)
        val paused = across(50.0)
        lines.begin(1, listOf(own))
        lines.now(1, listOf(across(10.0, 0.0, 40.0)), 5.0)
        lines.now(1, listOf(own), 6.0)
        assertEquals(emptyList<Any>(), told())
        keeps = false
        write(paused, listOf(own), 7.0, 8.0, 9.0)
        keeps = true
        told()
        lines.now(1, listOf(own, across(50.0, 60.0, 100.0)), 10.0)
        lines.now(1, listOf(own), 11.0)
        lines.now(1, listOf(own, paused), 12.0)
        assertEquals(emptyList<Any>(), told())
    }

    @Test
    fun `a smoothed line keeps the time of the pen`() {
        val along = { all: List<Int> -> all.map { Spot(it.toDouble(), 0.0) } }
        val at = timesAlong(along(listOf(0, 5, 10, 20)), along(listOf(0, 10, 10, 20)), listOf(100.0, 200.0, 300.0, 350.0))
        assertEquals(listOf(100.0, 150.0, 300.0, 350.0), at)
    }
}
