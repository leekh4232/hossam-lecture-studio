package kr.hossam.lecturestudio.android.core.model.lesson

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** 손으로 쓴 판서. 문구와 시각은 PC판과 같아야 함 */
class InkTest {
    private fun read(
        steps: String,
        kind: LessonKind = LessonKind.PAGES,
        after: String = "",
    ) = parseLesson(
        """{"format":"hossam-lecture","version":1,"title":"가","document":"a","scenes":[""" +
            """{"id":"s","page":1,"duration_ms":1000,"lead_ms":100,"tail_ms":0,"steps":[$steps]}$after]}""",
    ) { kind }

    private fun ink(
        start: Int = 200,
        duration: Int = 100,
        more: String = "",
        points: String = "[[0,0,0],[0.5,0.5,100]]",
    ) = """{"do":"ink","pen":"pen","color":"#ff3b30","width":3,"start_ms":$start,"duration_ms":$duration,"points":$points$more}"""

    private fun told(faults: List<Fault>) = faults.map { it.toString().removePrefix("[s] 1번째 판서: ") }

    private fun fault(step: String) = told(read(step).errors).single()

    private val page =
        object : PlaceFinder {
            override suspend fun texts(needle: String) = emptyList<FoundPlace>()

            override suspend fun pictures() = emptyList<FoundPlace>()

            override val whole = Box(0.0, 0.0, 200.0, 100.0)
        }

    @Test
    fun `the first thing wrong with a stroke is told`() {
        assertEquals(emptyList<Fault>(), read(ink()).errors)
        assertEquals(listOf("ink는 쪽이 있는 문서(PDF, Slidev)에서만 씁니다"), told(read(ink(), LessonKind.FLOW).errors))
        assertEquals("start_ms는 0 이상의 수(밀리초)여야 합니다", fault("""{"do":"ink"}"""))
        assertEquals("color는 \"#ff3b30\"처럼 적어야 합니다", fault("""{"do":"ink","start_ms":0,"duration_ms":0}"""))
        val inked = { more: String -> fault("""{"do":"ink","start_ms":5,"duration_ms":5,"color":"#000000"$more}""") }
        assertEquals("pen은 pen이나 highlighter여야 합니다", inked(""))
        assertEquals("width는 0보다 크고 100 이하인 수여야 합니다", inked(""","pen":"pen","width":101"""))
        assertEquals(
            "end_ms는 start_ms보다 크고 start_ms + duration_ms보다 작지 않아야 합니다",
            inked(""","pen":"highlighter","width":100,"end_ms":9"""),
        )
        val shape = "points는 [가로, 세로, 밀리초]를 하나 이상 적은 목록이어야 합니다"
        for (points in listOf("[]", "3", "[[0,0]]", "[[0,0,\"0\"]]")) assertEquals(shape, fault(ink(points = points)))
        val times = "points의 시각은 0 이상이고 줄지 않으며 duration_ms를 넘지 않아야 합니다"
        for (points in listOf("[[0,0,-1]]", "[[0,0,2],[0,0,1]]", "[[0,0,101]]")) assertEquals(times, fault(ink(points = points)))
        assertEquals("points가 모두 쪽 밖에 있습니다", fault(ink(points = "[[1.1,0,0],[0,-0.1,0]]")))
        assertEquals("do는 highlight, underline, circle, box, arrow, ink, erase 중 하나여야 합니다", fault("""{"do":"x"}"""))
    }

    @Test
    fun `fields of the other kind of mark are warned of`() {
        assertEquals(
            listOf("ink에서는 target을 쓰지 않습니다", "ink에서는 from을 쓰지 않습니다"),
            told(read(ink(more = ""","from":3,"target":{"x":1}""")).warnings),
        )
        val box = """{"do":"box","target":{"area":[0,0,1,1]},"end_ms":1,"points":1,"width":1,"pen":1}"""
        val said = read(box)
        assertEquals(emptyList<Fault>(), said.errors)
        assertEquals(listOf("pen은", "width는", "points는", "end_ms는").map { "$it ink에서만 씁니다" }, told(said.warnings))
    }

    @Test
    fun `a stroke is drawn as fast as it was written`() =
        runBlocking {
            val mark = timesOf(read(ink()).lesson!!.scenes, listOf(1000.0)).scenes[0].marks.single()
            mark.place(page, null)
            // 음성은 100에, 획은 300에 시작함
            assertEquals(emptyList<PenLine>(), mark.linesAt(299.0, 1.0))
            assertEquals(listOf(PenLine(listOf(Spot(0.0, 0.0), Spot(50.0, 25.0)), 3.0)), mark.linesAt(350.0, 1.0))
            assertEquals(listOf(PenLine(listOf(Spot(0.0, 0.0), Spot(100.0, 50.0)), 6.0)), mark.linesAt(900.0, 2.0))
        }

    @Test
    fun `a stroke goes when it was erased, even just as its scene ends, and stays into the next scene when it was not`() {
        val after = """,{"id":"n","page":1,"duration_ms":10,"keep_marks":true}"""
        val steps =
            listOf(
                ink(0, 0, points = "[[0,0,0]]"),
                ink(more = ""","end_ms":600,"id":"a""""),
                ink(more = ""","end_ms":1000"""),
                """{"do":"erase","ids":["a"],"start_ms":500}""",
            ).joinToString()
        val times = timesOf(read(steps, after = after).lesson!!.scenes, listOf(1000.0, 10.0))
        assertEquals(emptyList<Fault>(), times.warnings)
        val (first, next) = times.scenes
        // 이미 있는 획은 음성보다 먼저 보임
        assertEquals(listOf(0.0, 300.0, 300.0), first.marks.map { it.begin })
        assertEquals(listOf(Double.POSITIVE_INFINITY, 600.0, 1100.0), first.marks.map { it.end })
        assertEquals(1100.0, first.length, 0.0)
        assertEquals(listOf(0), next.marks.map { it.at })
        assertEquals(listOf(1.0), next.marks.map { it.drawnAt(next.start) })
        assertEquals(listOf(Double.POSITIVE_INFINITY), next.marks.map { it.end })
    }

    @Test
    fun `a stroke there from the start goes as the voice starts, even when the erase is written before it`() {
        val steps = """{"do":"erase","start_ms":0},""" + ink(0, 0, points = "[[0,0,0]]")
        val mark = timesOf(read(steps).lesson!!.scenes, listOf(1000.0)).scenes[0].marks.single()
        assertEquals(0.0, mark.begin, 0.0)
        assertEquals(100.0, mark.end, 0.0)
    }

    @Test
    fun `a mark erased just as its scene ends is not kept`() {
        val steps =
            listOf(
                """{"do":"box","id":"x","target":{"area":[0,0,1,1]},"start_ms":0,"duration_ms":100}""",
                ink(more = ""","id":"y","end_ms":700"""),
                ink(more = ""","id":"z""""),
                """{"do":"erase","ids":["x"],"start_ms":700}""",
            ).joinToString()
        val scene = { id: String, more: String -> """{"id":"$id","page":1,"audio":"$id.wav","lead_ms":300,"tail_ms":0$more}""" }
        val scenes = listOf(scene("a", ""), scene("b", ""","steps":[$steps]"""), scene("c", ""","keep_marks":true""")).joinToString()
        val read = parseLesson("""{"format":"hossam-lecture","version":1,"title":"x","document":"x.pdf","scenes":[$scenes]}""")
        assertEquals(emptyList<Fault>(), read.errors)
        for (first in listOf(1000.0, 0.1, 1234.567, 3333.3333)) {
            val times = timesOf(read.lesson!!.scenes, listOf(first, 700.0, 500.0))
            assertEquals(listOf("z"), times.scenes[2].marks.map { it.step.id })
        }
    }
}
