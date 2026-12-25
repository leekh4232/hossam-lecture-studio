package kr.hossam.lecturestudio.android.core.model.lesson

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.floor

/** PC판의 `desktop/test/draft.test.ts`와 같은 경우 */
class LectureDraftTest {
    private val area = """"target":{"area":[0.1,0.1,0.2,0.2]}"""

    private fun draft(
        scenes: String,
        more: String = ""","document":"a.pdf","about":{"topic":"주제"}""",
    ) = """{"format":"hossam-lecture-draft","version":1,"title":"강의","scenes":$scenes$more}"""

    /** [told]가 [parts]를 차례대로 하나씩 담고 있는지 */
    private fun has(
        told: List<Fault>,
        vararg parts: String,
    ) {
        val lines = told.map { it.toString() }
        assertEquals(lines.joinToString("\n"), parts.size, lines.size)
        parts.zip(lines).forEach { (part, line) -> assertTrue("$part\n$line", part in line) }
    }

    private fun lengthOf(letters: Int) = floor(letters / 370.0 * 60_000 + 0.5)

    @Test
    fun `a draft is the lecture its letters would take`() {
        val say = """["${"가".repeat(37)}",{"say":"에이아이 도구를 씁니다","text":"AI 도구를 씁니다","sources":["a"]}]"""
        val more = ""","document":"a.pdf","about":{"topic":"주제"},"sources":[{"id":"a","title":"자료"}]"""
        val read = parseDraft(draft("""[{"id":"s1","page":1,"say":$say}]""", more))
        assertEquals(emptyList<Fault>(), read.errors + read.warnings)
        val (first, second) = read.draft.scenes[0].sentences
        assertEquals(listOf(0.0, 6000.0, 6000.0), listOf(first.from, first.length, second.from))
        val scene = read.lesson!!.scenes[0]
        assertEquals("${"가".repeat(37)} AI 도구를 씁니다", scene.text)
        assertEquals(lengthOf(47), scene.durationMs, 0.0)
        assertEquals(300 + scene.durationMs + 600, read.draft.aboutMs, 0.0)
        assertEquals(4, lettersOf("가 나.\n다"))
        assertEquals(listOf("59초", "1분", "5분 3초"), listOf(59_400.0, 60_000.0, 303_000.0).map(::minutesOf))
    }

    @Test
    fun `a mark starts with its words, those shown first`() {
        val say = """["가나다라",{"say":"에이아이 도구","text":"AI 도구"},"도구는 끝"]"""
        val read = { on: String -> parseDraft(draft("""[{"id":"s1","page":1,"say":$say,"steps":[{"do":"box",$area,"on":"$on"}]}]""")) }
        val start = { on: String ->
            read(on)
                .lesson!!
                .scenes[0]
                .steps[0]
                .startMs
        }
        assertEquals(lengthOf(2), start("다라"))
        assertEquals(lengthOf(4), start("AI 도구"))
        // 보일 글에 없으면 읽을 말에서 찾음
        assertEquals(lengthOf(6), start("아이 도구"))
        has(read("도구").errors, "[s1] 1번째 판서: on의 말 「도구」이(가) 대본에 2번")
        has(read("다라 AI").errors, "한 문장 안에 없습니다")
    }

    @Test
    fun `every fault is told in order, with its scene`() {
        val scenes =
            """[{"id":"s1","page":0,"say":[],"audio":"a.wav","text":"x","captions":[],"audio_text":"x","duration_ms":1,"mood":1},
                {"page":1,"say":["",{"say":"말","text":" ","sources":["b"],"unsure":""},{"say":"말","extra":1}]},
                {"id":"s3","page":1,"say":["말"],"steps":[{"do":"ink"},{"do":"box",$area,"start_ms":1,"end_ms":2},{"do":"wave",$area,"on":1}]}]"""
        val read =
            parseDraft(
                """{"format":"hossam-lecture","version":2,"document":"a.pdf",
                    "about":{"audience":1,"minutes":0,"goals":[""],"who":1},
                    "sources":[{"id":"a"},{"id":"a","title":"x","url":"javascript:alert(1)"},1],"scenes":$scenes}""",
            )
        has(
            read.errors,
            *arrayOf("format이", "about.topic", "audience", "goals", "minutes"),
            *arrayOf("1번째 근거: title", "2번째 근거: 같은 id", "2번째 근거: url", "3번째 근거", "version", "title(강의"),
            *arrayOf("[s1] audio", "[s1] text", "[s1] captions", "[s1] audio_text", "[s1] say", "[s1] page"),
            *arrayOf("[2번째 장면] 1번째 문장: say", "[2번째 장면] 2번째 문장: text", "[2번째 장면] 2번째 문장: unsure"),
            *arrayOf("[2번째 장면] 2번째 문장: 근거 「b」", "[2번째 장면] id"),
            *arrayOf("[s3] 1번째 판서: ink", "[s3] 2번째 판서: start_ms", "[s3] 2번째 판서: end_ms"),
            *arrayOf("[s3] 3번째 판서: on", "[s3] 3번째 판서: do"),
        )
        has(
            read.warnings,
            "about의 모르는 필드 「who」",
            "[s1] 모르는 필드 「duration_ms」",
            "[s1] 모르는 필드 「mood」",
            "[2번째 장면] 3번째 문장의 모르는 필드 「extra」",
        )
    }

    @Test
    fun `what to look at is warned of`() {
        val say = """["${"가".repeat(61)}",{"say":"3개의 AI입니다","unsure":"근거 없음"}]"""
        val more = ""","document":"a.pdf","about":{"topic":"주제","minutes":5}"""
        val read = parseDraft(draft("""[{"id":"s1","page":1,"note":"더 짧게","say":$say}]""", more))
        assertEquals(emptyList<Fault>(), read.errors)
        has(
            read.warnings,
            "바라는 길이(5분)와 30%",
            "[s1] 답하지 않은 부탁이 있습니다: 더 짧게",
            "1번째 문장이 61자",
            "2번째 문장은 확인이 필요합니다: 근거 없음",
            "숫자나 영어가 있습니다: 3, AI",
        )
    }

    @Test
    fun `one not written yet needs no document, and says how far it is`() {
        val stage = { text: String, approved: Boolean, voiced: Boolean ->
            parseDraft(text).run { errors.size to DraftStage.of(draft, errors, approved, voiced) }
        }
        val bare = ""","about":{"topic":"주제"}"""
        assertEquals(0 to DraftStage.PLANNED, stage(draft("[]", bare), false, false))
        assertEquals(1 to DraftStage.WRITING, stage(draft("""[{"id":"s1","page":1,"say":["말"]}]""", bare), false, false))
        assertEquals(0 to DraftStage.WRITING, stage(draft("""[{"id":"s1","page":1,"say":["말"],"note":"부탁"}]"""), false, false))
        val written = draft("""[{"id":"s1","page":1,"say":["말"],"note":" "}]""")
        assertEquals(0 to DraftStage.READABLE, stage(written, false, true))
        assertEquals(0 to DraftStage.APPROVED, stage(written, true, false))
        assertEquals(0 to DraftStage.VOICED, stage(written, true, true))
        has(parseDraft(draft("null")).errors, "scenes")
    }

    @Test
    fun `marks seen together on the same place are told of once`() {
        val here = Box(0.0, 0.0, 100.0, 10.0)
        val half = Box(50.0, 0.0, 150.0, 10.0)
        val far = Box(0.0, 50.0, 9.0, 59.0)
        val box = """{"do":"box","target":{"text":"말"}}"""
        val scene = { id: String, steps: String, more: String -> """{"id":"$id","page":1,"say":["말"],"steps":[$steps]$more}""" }
        val overlaps = { scenes: List<String>, places: List<Box> ->
            val read = parseDraft(draft(scenes.joinToString(",", "[", "]"))).lesson!!.scenes
            val times = timesOf(read, read.map { 1000.0 }, guessed = true)
            val left = places.toMutableList()
            for (timed in times.scenes) {
                for (mark in timed.marks) {
                    // 이어받은 것은 있던 자리에 있음
                    val at = if (mark in timed.ownMarks) left.removeAt(0) else places[0]
                    runBlocking { mark.place(At(at), null) }
                }
            }
            overlapsOf(times).map { it.toString() }
        }
        assertEquals(
            listOf("[s1] 1번째 판서와 2번째 판서의 대상이 겹칩니다"),
            overlaps(listOf(scene("s1", "$box,$box", "")), listOf(here, here)),
        )
        assertEquals(emptyList<String>(), overlaps(listOf(scene("s1", "$box,$box,$box", "")), listOf(here, half, far)))
        val arrow = box.replace("box", "arrow")
        assertEquals(emptyList<String>(), overlaps(listOf(scene("s1", "$box,$arrow", "")), listOf(here, here)))
        val erased = """{"do":"box","id":"a","target":{"text":"말"}},{"do":"erase","ids":["a"]},$box"""
        assertEquals(emptyList<String>(), overlaps(listOf(scene("s1", erased, "")), listOf(here, here)))
        assertEquals(
            listOf("[s2] 앞 장면에서 남긴 판서와 1번째 판서의 대상이 겹칩니다"),
            overlaps(listOf(scene("s1", box, ""), scene("s2", box, ""","keep_marks":true""")), listOf(here, here)),
        )
        assertEquals(emptyList<String>(), overlaps(listOf(scene("s1", box, ""), scene("s2", box, "")), listOf(here, here)))
    }

    /** 무엇이든 [box]에 있음 */
    private class At(
        private val box: Box,
    ) : PlaceFinder {
        override suspend fun texts(needle: String) = listOf(FoundPlace("", listOf(box)))

        override suspend fun pictures() = emptyList<FoundPlace>()

        override val whole = box
    }

    @Test
    fun `only web addresses are opened`() {
        val right =
            listOf("https://a.b", "HTTP://A.B", "https://한글.한국/길?x=1", "http://1.2.3", "http://a:80/x", "https://u:p@h/", "http://[::1]/")
        assertEquals(right, right.filter(::isWebAddress))
        val wrong =
            listOf("ftp://a", "javascript:alert(1)", "/etc", "http:/a.b", " https://a.b", "http://", "http://#x", "https://a b.c") +
                listOf("http://1.2.3.999", "http://a:99999", "http://a:b/", "https://@/", "http://[1:2]/", "intent://a#Intent;end")
        assertEquals(emptyList<String>(), wrong.filter(::isWebAddress))
    }
}
