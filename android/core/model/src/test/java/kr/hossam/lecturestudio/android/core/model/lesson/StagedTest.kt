package kr.hossam.lecturestudio.android.core.model.lesson

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class StagedTest {
    private val box = """"target":{"area":[0.1,0.1,0.2,0.2]}"""

    private fun timed(
        kind: LessonKind,
        vararg scenes: String,
    ): List<TimedScene> {
        val all = scenes.withIndex().joinToString(",") { (i, it) -> """{"id":"s$i","duration_ms":1000,$it}""" }
        val read = parseLesson("""{"format":"hossam-lecture","version":1,"title":"t","document":"d","scenes":[$all]}""") { kind }
        assertEquals(emptyList<Fault>(), read.errors)
        return timesOf(read.lesson!!.scenes, scenes.map { 1000.0 }).scenes
    }

    @Test
    fun `scenes that show the same are drawn once with all that is sought there`() {
        val scenes =
            timed(
                LessonKind.SLIDES,
                """"page":1,"steps":[{"do":"arrow","target":{"text":"가"},"from":{"picture":2}},{"do":"box",$box}]""",
                """"page":1,"click":1,"keep_marks":true""",
                """"page":1,"click":0,"steps":[{"do":"box","target":{"text":"나"}},{"do":"box","target":{"text":"가","nth":2}}]""",
            )
        assertEquals(
            listOf(
                """{"slides":true,"page":1,"click":0,"show":null,"seek":[{"text":"가"},{},{"text":"나"}]}""",
                """{"slides":true,"page":1,"click":1,"show":null,"seek":[{"text":"가"},{}]}""",
            ),
            jobsOf(scenes).map { it.toJson(slides = true) },
        )
    }

    @Test
    fun `a scene without show stays where the one before was`() {
        val scenes = timed(LessonKind.FLOW, """"keep_marks":true""", """"show":{"text":"끝"}""", """"steps":[]""").map { it.scene }
        assertEquals(listOf(false, true, false), scenes.map { it.saysShow })
        assertEquals(scenes[1].view, scenes[2].view)
        assertFalse(scenes[0].view == scenes[1].view)
    }

    @Test
    fun `what the page says is read, and refused when it is not right`() =
        runBlocking {
            val job = jobsOf(timed(LessonKind.FLOW, """"show":{"text":"끝"},"steps":[{"do":"box","target":{"text":"끝"}}]""")).single()
            val view =
                job.read(
                    """{"box":[10,5,100,50],"scroll":[0,0],"unit":1.5,"shown":[{"around":"[끝]","rects":[]},{"around":"나[끝]","rects":[]}],
                    "places":[[{"around":"[끝]","rects":[[1,2,3,4],[1,5,3,8]]}]]}""",
                )
            assertEquals(Box(10.0, 5.0, 110.0, 55.0), view.box)
            assertEquals(Box(0.0, 0.0, 100.0, 50.0), view.whole)
            assertEquals(listOf(Box(1.0, 2.0, 3.0, 4.0), Box(1.0, 5.0, 3.0, 8.0)), view.texts("끝").single().boxes)
            assertTrue(view.pictures().isEmpty())
            val told = assertThrows(LessonException::class.java) { runBlocking { view.requireShown() } }
            assertTrue(told.message, told.message.startsWith("show: 글 「끝」: 2곳"))
            assertEquals("없음", assertThrows(LessonException::class.java) { job.read("""{"error":"없음"}""") }.message)
            val fit = """"unit":1,"shown":null,"places":[[]]"""
            for (said in listOf("7", "", """{"box":[0,0,0,50],$fit}""", """{"box":[0,0,9,"x"],$fit}""", """{"box":[0,0,9,9],"unit":1}""")) {
                assertThrows(said, LessonException::class.java) { job.read(said) }
            }
        }

    @Test
    fun `what the page could not show is told with its answer, and what it was kept from also when it failed`() {
        val job = jobsOf(timed(LessonKind.FLOW, """"steps":[]""")).single()
        val more = """"lost":[{"name":"가.png","seen":true},{"name":"나.png","seen":"true"},7],"blocked":["https://a.invalid/",7]"""
        val said = """{"box":[0,0,100,50],"unit":1,"places":[],$more}"""
        assertEquals(listOf(LostPicture("가.png", true), LostPicture("나.png", false)), job.read(said).lost)
        assertEquals(listOf("https://a.invalid/"), blockedIn(said))
        assertEquals(listOf("wss://a.invalid/"), blockedIn("""{"error":"없음","blocked":["wss://a.invalid/"]}"""))
        for (none in listOf("7", "", """{"box":[],"blocked":7}""")) assertEquals(none, emptyList<String>(), blockedIn(none))
    }

    @Test
    fun `a part of the whole cannot be pointed at where the text flows`() {
        val place = { kind: LessonKind, where: String ->
            val scene = timed(kind, """$where"steps":[{"do":"box",$box}]""").single()
            val view = jobsOf(listOf(scene)).single().read("""{"box":[0,0,100,50],"unit":1,"places":[]}""")
            runBlocking { scene.marks[0].place(view, "밖") }
        }
        place(LessonKind.SLIDES, """"page":1,""")
        assertThrows(LessonException::class.java) { place(LessonKind.FLOW, "") }
    }

    @Test
    fun `a mark kept from the scene before has a place of its own`() {
        val scenes = timed(LessonKind.SLIDES, """"page":1,"steps":[{"do":"box",$box}]""", """"page":1,"click":1,"keep_marks":true""")
        val (first, second) = scenes.map { it.marks.single() }
        val view = jobsOf(scenes)[0].read("""{"box":[0,0,100,50],"unit":1,"places":[]}""")
        runBlocking { first.place(view, null) }
        assertTrue(second.boxes.isEmpty())
        second.stay(first)
        assertEquals(first.boxes, second.boxes)
        assertTrue(scenes[1].ownMarks.isEmpty())
    }
}
