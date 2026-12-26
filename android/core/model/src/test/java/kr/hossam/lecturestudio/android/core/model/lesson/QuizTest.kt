package kr.hossam.lecturestudio.android.core.model.lesson

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 챕터와 멈춤 문제, 대본이 바뀐 음성. 문구와 시각은 PC판과 같아야 함 */
class QuizTest {
    private fun read(
        scenes: String,
        kind: LessonKind = LessonKind.PAGES,
    ) = parseLesson("""{"format":"hossam-lecture","version":1,"title":" 강의\n 제목 ","document":"a","scenes":[$scenes]}""") { kind }

    private fun told(faults: List<Fault>) = faults.map { it.toString() }

    private val quiz =
        """"quiz":{"question":"문제","choices":["가","나","다"],"answer":2,"explain":"까닭","think_ms":3000,"answer_ms":2000}"""

    @Test
    fun `each fault of a quiz is told in the words of the format`() {
        val faults = { said: String -> told(read("""{"id":"q","page":1,"quiz":$said}""").errors) }
        assertEquals(listOf("[q] quiz는 { }로 적어야 합니다"), faults("3"))
        assertEquals(
            listOf(
                "[q] quiz의 question(문제)이 없습니다",
                "[q] quiz의 choices(보기)는 비지 않은 글 2~5개여야 합니다",
                "[q] quiz의 answer는 1에서 보기의 수 사이의 정수여야 합니다",
                "[q] quiz의 explain은 글자여야 합니다",
                "[q] quiz의 think_ms는 1000에서 120000 사이의 수(밀리초)여야 합니다",
                "[q] quiz의 answer_ms는 1000에서 120000 사이의 수(밀리초)여야 합니다",
            ),
            faults("""{"question":" ","choices":["가"],"answer":6,"explain":1,"think_ms":999,"answer_ms":"x"}"""),
        )
        assertEquals(1, faults("""{"question":"가","choices":["가"," "],"answer":5}""").size)
        assertEquals(1, faults("""{"question":"가","choices":["가","나"],"answer":3}""").size)
        assertEquals(0, faults("""{"question":"가","choices":["가","나"],"answer":2}""").size)
    }

    @Test
    fun `what a quiz does not use is a warning and is not read`() {
        val after = """{"id":"n","page":1,"duration_ms":1,"keep_marks":true}"""
        val said = read("""{"id":"q","page":1,$quiz,"steps":7,"show":7,"keep_marks":7},$after""")
        assertEquals(emptyList<Fault>(), said.errors)
        assertEquals(
            listOf("steps", "show", "keep_marks").map { "[q] 멈춤 문제 장면에서는 ${it}를 쓰지 않습니다" },
            told(said.warnings),
        )
        assertEquals(
            listOf("[n] 앞 장면이 멈춤 문제라 keep_marks를 쓰지 않습니다"),
            told(timesOf(said.lesson!!.scenes, listOf(0.0, 1.0)).warnings),
        )
        val unknown = """{"question":"가","choices":["가","나"],"answer":1,"hint":"x"}"""
        assertEquals(
            listOf("[q] quiz의 모르는 필드 「hint」은 쓰지 않습니다"),
            told(read("""{"id":"q","page":1,"quiz":$unknown}""").warnings),
        )
    }

    @Test
    fun `a scene after a quiz stays where the one before it was`() {
        val before = """{"id":"a","duration_ms":1,"show":{"text":"가"}}"""
        val scenes = read("""$before,{"id":"q",$quiz,"show":{"text":"나"}},{"id":"b","duration_ms":1}""", LessonKind.FLOW).lesson!!.scenes
        assertEquals(listOf(true, false, false), scenes.map { it.saysShow })
        assertEquals(1, scenes.map { it.view }.distinct().size)
    }

    @Test
    fun `a quiz waits after its voice and then shows the answer to its end`() {
        val plain = { id: String -> """{"id":"$id","page":1,"duration_ms":1000}""" }
        val scenes = read("""${plain("a")},{"id":"q","page":1,"text":"글",$quiz},${plain("b")}""").lesson!!.scenes
        val times = timesOf(scenes, listOf(1000.0, 0.0, 1000.0))
        val asked = times.scenes[1]
        assertEquals(listOf(1900.0, 2200.0, 5200.0, 7800.0), listOf(asked.start, asked.asked, asked.answered, asked.end))
        assertEquals(listOf(false, true, true, false), listOf(2199.0, 2200.0, 5199.0, 5200.0).map { times.askedAt(it) != null })
        assertEquals(listOf(2200.0, 9700.0, 9700.0), listOf(0.0, 2200.0, 6000.0).map(times::nextStop))
        // 음성이 없으면 대본의 자막도 없음
        assertEquals(emptyList<Caption>(), times.captions)
    }

    @Test
    fun `the chapters begin with the scenes that name them`() {
        val scene = { id: String, ms: Int, more: String -> """{"id":"$id","page":1,"duration_ms":$ms,"lead_ms":0,"tail_ms":0$more}""" }
        val named = scene("b", 9_999, ""","chapter":"  읽는\n\t 법 """")
        val list = { rest: Int ->
            val lesson = read("${scene("a", 72_999, "")},$named,${scene("c", rest, ""","chapter":"끝"""")}").lesson!!
            val times = timesOf(lesson.scenes, lesson.scenes.map { it.durationMs })
            times to chaptersOf(lesson.title, times)
        }
        val (times, chapters) = list(20_000)
        assertEquals("00:00 강의 제목\n01:12 읽는 법\n01:22 끝\n", chapterText(chapters, times.total))
        assertEquals(
            listOf("[b] 「읽는 법」 챕터가 10초보다 짧습니다. 유튜브가 챕터로 쓰지 않습니다"),
            told(chapterWarnings(chapters, times.total)),
        )
        assertEquals(
            listOf("챕터가 2개입니다. 유튜브는 3개 이상이어야 챕터로 씁니다"),
            told(chapterWarnings(chapters.take(2), times.total)),
        )
        val (long, hours) = list(3_600_000 - 72_999 - 9_999)
        assertEquals("0:00:00 강의 제목\n0:01:12 읽는 법\n0:01:22 끝\n", chapterText(hours, long.total))
        assertEquals(emptyList<Chapter>(), chaptersOf("강의", LessonTimes(times.scenes.take(1), emptyList())))
        val wrong = read("""{"id":"a","page":1,"duration_ms":1,"chapter":" "}""")
        assertEquals(listOf("[a] chapter는 챕터의 제목이어야 합니다"), told(wrong.errors))
        assertNull(wrong.lesson!!.scenes[0].chapter)
    }

    @Test
    fun `a text changed after its voice was made is a warning`() {
        val said = { voice: String, before: String -> read("""{"id":"a","page":1,$voice,"text":"새 글 ","audio_text":$before}""") }
        val audio = """"audio":"a.wav""""
        assertEquals(
            listOf("[a] 대본이 음성과 다릅니다. 음성을 다시 만들고 audio_text를 새 대본으로 고치세요"),
            told(said(audio, "\"옛 글\"").warnings),
        )
        assertEquals(emptyList<Fault>(), said(audio, "\" 새 글\"").warnings)
        assertEquals(emptyList<Fault>(), said(""""duration_ms":1""", "\"옛 글\"").warnings)
        assertEquals(listOf("[a] audio_text는 글자여야 합니다"), told(said(audio, "3").errors))
    }
}
