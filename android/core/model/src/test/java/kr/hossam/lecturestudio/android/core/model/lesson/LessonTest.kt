package kr.hossam.lecturestudio.android.core.model.lesson

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** PC판의 `desktop/test/lesson.test.ts`와 같은 경우 */
class LessonTest {
    private val area = "\"target\":{\"area\":[0.1,0.1,0.2,0.2]}"

    private fun json(
        scenes: String,
        more: String = "",
    ) = """{"format":"hossam-lecture","version":1,"title":"강의","document":"a.pdf","scenes":$scenes$more}"""

    private fun good(scenes: String): Lesson {
        val read = parseLesson(json(scenes))
        assertEquals(emptyList<Fault>(), read.errors)
        return read.lesson!!
    }

    @Test
    fun `the fields left out take their defaults`() {
        val lesson = good("""[{"id":"s1","page":1,"audio":"a.wav"}]""")
        assertEquals(LessonVideo(1920, 1080, 30, 0xFFFFFF), lesson.video)
        val scene = lesson.scenes[0]
        assertEquals(listOf(300.0, 600.0, false, null), listOf(scene.leadMs, scene.tailMs, scene.keepMarks, scene.captions))
    }

    @Test
    fun `every fault is told with its scene`() {
        val steps = """[{"do":"circle"},{"do":"wave",$area},{"do":"box","target":{"area":[0.1,0.1,0.2,0.2],"texts":1},"page":3}]"""
        val scenes =
            """[{"id":"s1","page":0,"audio":"a.wav","subtitle":"x"},{"id":"s1","page":1},
                {"page":1,"duration_ms":10,"steps":$steps,"captions":[{"start_ms":5,"end_ms":5,"text":"x"}]},7]"""
        val said =
            """{"format":"hossam-lecture","version":2,"title":" ","document":"a.pdf","scenes":$scenes,
                "video":{"width":1921,"fps":0,"color":1}}"""
        val read = parseLesson(said)
        val told = read.errors.map { it.toString() }
        val parts =
            listOf("version", "title", "width", "fps", "[s1] page", "[s1] 같은 id", "[s1] audio나", "[3번째 장면] id") +
                listOf("1번째 판서: target", "2번째 판서: do", "3번째 판서: 장면의 쪽", "1번째 자막", "[4번째 장면] 장면은")
        for (part in parts) assertTrue("$part\n$told", told.any { part in it })
        assertEquals(listOf(null, "s1", "3번째 장면"), read.warnings.map { it.scene })
        assertNull(parseLesson("[]").lesson)
        assertNull(parseLesson(json("[]")).lesson)
    }

    @Test
    fun `each kind of document says where a scene is in its own way`() {
        val told = { scene: String, kind: LessonKind ->
            val read = parseLesson(json("""[{"id":"s","duration_ms":100,$scene}]""")) { kind }
            read.errors.size to read.warnings.size
        }
        assertEquals(1 to 0, told(""""page":1,"click":-1""", LessonKind.SLIDES))
        assertEquals(1 to 0, told(""""click":1""", LessonKind.SLIDES))
        assertEquals(0 to 0, told(""""page":2,"click":0""", LessonKind.SLIDES))
        assertEquals(1 to 0, told(""""show":3""", LessonKind.FLOW))
        assertEquals(0 to 3, told(""""page":1,"click":1,"steps":[{"do":"box",$area,"page":4}]""", LessonKind.FLOW))
        assertEquals(0 to 2, told(""""page":1,"click":1,"show":{"text":"결론"}""", LessonKind.PAGES))
    }

    @Test
    fun `a document is known by its name and what it has in it`() {
        val kind = { name: String, text: String -> LessonKind.of(name) { text } }
        assertEquals(LessonKind.PAGES, LessonKind.of("a/B.PDF") { error("not read") })
        assertEquals(LessonKind.SLIDES, kind("a.html", "<head><META property=\"slidev:version\" content=\"52\">"))
        assertEquals(LessonKind.FLOW, kind("a.htm", "<p>slidev:version</p>"))
        assertEquals(LessonKind.SLIDES, kind("a.md", "---\r\ntitle: x\r\ntheme: seriph\r\n---\r\n# 제목"))
        assertEquals(LessonKind.FLOW, kind("a.markdown", "---\ntitle: x\n---\ntheme: seriph\n---\n"))
        assertEquals(LessonKind.FLOW, kind("a.ipynb", "{}"))
        for (name in listOf("a.pptx", "pdf", "a.pdf.exe")) assertThrows(name, LessonException::class.java) { kind(name, "") }
    }

    @Test
    fun `a mark on what is out of the page is refused`() {
        val scene = """[{"id":"a","page":1,"duration_ms":100,"steps":[{"do":"box","target":{"text":"밖"}}]}]"""
        val mark = { timesOf(good(scene).scenes, listOf(100.0)).scenes[0].marks[0] }
        val page = { box: Box ->
            object : PlaceFinder {
                override val whole = Box(0.0, 0.0, 100.0, 100.0)

                override suspend fun texts(needle: String) = listOf(FoundPlace(needle, listOf(box)))

                override suspend fun pictures() = emptyList<FoundPlace>()
            }
        }
        runBlocking { mark().place(page(Box(90.0, 90.0, 120.0, 120.0)), "밖") }
        assertThrows(LessonException::class.java) { runBlocking { mark().place(page(Box(100.0, 10.0, 120.0, 20.0)), "밖") } }
    }

    @Test
    fun `what is no JSON is refused`() {
        for (said in listOf("", "{", "{\"a\":abc}", "{\"a\":01}", "{} x")) {
            assertThrows(said, LessonException::class.java) { parseLesson(said) }
        }
    }

    /** PC판의 `JSON.parse`가 거절하는 것 */
    @Test
    fun `what only kotlinx reads is refused in both files`() {
        for (said in listOf("{\"a\":True}", "{\"a\":FALSE}", "{\"a\":\"두\n줄\"}", "{\"a\":\"탭\t\"}", "{\"a\\\"\n\":1}")) {
            assertThrows(said, LessonException::class.java) { parseLesson(said) }
            assertThrows(said, LessonException::class.java) { parseDraft(said) { LessonKind.PAGES } }
        }
        for (said in listOf("{\n\t\"a\": true,\r\n \"b\\\\\": \"두\\n줄\\\"\"\n}", "\uFEFF{}")) {
            assertEquals(
                1,
                parseLesson(said).errors.count {
                    "format" in
                        it.message
                },
            )
        }
    }

    @Test
    fun `a null is a wrong value, not a field left out`() {
        val read = parseLesson(json("""[{"id":"s1","page":1,"audio":null,"lead_ms":null,"steps":[{"do":"box",$area,"color":null}]}]"""))
        assertEquals(3, read.errors.size)
    }

    @Test
    fun `a scene lasts its voice or its last mark, between lead and tail`() {
        val lesson =
            good(
                """[{"id":"a","page":1,"audio":"a.wav","steps":[{"do":"box",$area,"start_ms":1000},{"do":"circle",$area}]},
                    {"id":"b","page":2,"audio":"b.wav","lead_ms":0,"tail_ms":100},{"id":"c","page":2,"duration_ms":500}]""",
            )
        val times = timesOf(lesson.scenes, listOf(2000.0, 3000.0, 500.0))
        // 동그라미는 1000 걸리는 상자가 끝나고 300 뒤에 시작해 900 걸림
        val spans = times.scenes.map { listOf(it.start, it.voice, it.length) }
        assertEquals(listOf(listOf(0.0, 300.0, 4100.0), listOf(4100.0, 4100.0, 3100.0), listOf(7200.0, 7500.0, 1400.0)), spans)
        assertEquals(listOf(1300.0 to 1000.0, 2600.0 to 900.0), times.scenes[0].marks.map { it.begin to it.duration })
        assertEquals(8600.0, times.total, 0.0)
        assertEquals(listOf(258, 3, 4), listOf(8600.0, 100.0, 101.0).map { framesOf(it, 30) })
        assertEquals(listOf(0, 0, 1, 2), listOf(0.0, 4099.0, 4100.0, 8600.0).map(times::sceneAt))
    }

    @Test
    fun `marks go when erased, or with their scene unless kept on the same page`() {
        val box = { id: String, at: Int -> """{"do":"box","id":"$id",$area,"start_ms":$at,"duration_ms":100}""" }
        val bare = """"duration_ms":1000,"lead_ms":0,"tail_ms":0"""
        val lesson =
            good(
                """[{"id":"a","page":1,$bare,"steps":[${box("x", 0)},${box("y", 200)},{"do":"erase","ids":["x","z"],"start_ms":500}]},
                    {"id":"b","page":1,$bare,"keep_marks":true,"steps":[{"do":"erase","start_ms":300},${box("w", 300)}]},
                    {"id":"c","page":2,"duration_ms":1000,"keep_marks":true}]""",
            )
        val times = timesOf(lesson.scenes, listOf(1000.0, 1000.0, 1000.0))
        val shown = { t: Double ->
            times.scenes[times.sceneAt(t)]
                .marks
                .filter { it.drawnAt(t) != null }
                .map { it.step.id }
        }
        assertEquals(
            listOf(listOf("x"), listOf("x", "y"), listOf("y"), listOf("y"), listOf("y"), listOf("w"), listOf()),
            listOf(0.0, 250.0, 500.0, 1000.0, 1299.0, 1300.0, 2000.0).map(shown),
        )
        assertEquals(0.5, times.scenes[0].marks[0].drawnAt(50.0)!!, 0.0)
        assertEquals(listOf("a", "c"), times.warnings.map { it.scene })
        assertEquals(listOf("w"), times.scenes[1].ownMarks.map { it.step.id })
    }

    @Test
    fun `what begins after the voice is a warning`() {
        val lesson =
            good(
                """[{"id":"a","page":1,"audio":"a.wav","steps":[{"do":"box",$area,"start_ms":1000}],
                    "captions":[{"start_ms":1200,"end_ms":1300,"text":"x"}]}]""",
            )
        assertEquals(2, timesOf(lesson.scenes, listOf(1000.0)).warnings.size)
        assertEquals(0, timesOf(lesson.scenes, listOf(1201.0)).warnings.size)
    }

    @Test
    fun `the subtitles are in the time of the whole`() {
        val lesson =
            good(
                """[{"id":"a","page":1,"audio":"a.wav","text":"첫 장면"},
                    {"id":"b","page":1,"audio":"b.wav","captions":[{"start_ms":0,"end_ms":500,"text":"하나\n\n둘"},
                        {"start_ms":500,"end_ms":99999,"text":"셋"}]},
                    {"id":"c","page":1,"duration_ms":100}]""",
            )
        assertEquals(
            "1\n00:00:00,300 --> 01:00:00,300\n첫 장면\n\n2\n01:00:01,200 --> 01:00:01,700\n하나\n둘\n\n" +
                "3\n01:00:01,700 --> 01:00:02,800\n셋\n",
            srtOf(timesOf(lesson.scenes, listOf(3_600_000.0, 1000.0, 100.0)).captions),
        )
    }
}
