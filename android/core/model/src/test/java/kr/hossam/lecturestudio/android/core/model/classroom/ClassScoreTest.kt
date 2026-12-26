package kr.hossam.lecturestudio.android.core.model.classroom

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kr.hossam.lecturestudio.android.core.model.lesson.Fault
import kr.hossam.lecturestudio.android.core.model.lesson.InkPoint
import kr.hossam.lecturestudio.android.core.model.lesson.LessonKind
import kr.hossam.lecturestudio.android.core.model.lesson.Spot
import kr.hossam.lecturestudio.android.core.model.lesson.parseLesson
import kr.hossam.lecturestudio.android.core.model.lesson.timesOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** PC판 desktop/test/class.test.ts의 장면과 시계 시험을 옮김 */
class ClassScoreTest {
    private val head = ClassHead("수업", "slides.pdf")

    private fun place(
        t: Number,
        page: Int,
        click: Int = 0,
    ) = ClassNote.Place(t.toDouble(), page, click)

    private fun line(
        ink: Int,
        t: Int,
        page: Int,
        ms: Int = 400,
        width: Double = 3.0,
        points: List<InkPoint> = listOf(InkPoint(0.1, 0.1, 0.0), InkPoint(0.2, 0.2, ms / 2.0), InkPoint(0.3, 0.1, ms.toDouble())),
    ) = ClassNote.Written(t.toDouble(), ink, page, isMarker = false, "#ff3b30", width, points)

    private fun gone(
        t: Number,
        vararg inks: Int,
    ) = ClassNote.Gone(t.toDouble(), inks.toList())

    /** 강의의 검사를 지나고 길이가 녹음 전체인 장면들과 음성의 자리 */
    private fun made(
        total: Long,
        vararg notes: ClassNote,
        kind: LessonKind = LessonKind.PAGES,
    ): Pair<List<JsonObject>, List<Pair<Long, Long>>> {
        val made = classLessonOf(head, notes.toList(), total)!!
        val text = buildString { made.writeTo(this) }
        val read = parseLesson(text) { kind }
        assertEquals(emptyList<Fault>(), read.errors + read.warnings)
        val times = timesOf(read.lesson!!.scenes, made.cuts.map { (it.to - it.from).toDouble() })
        assertEquals(emptyList<Fault>(), times.warnings)
        assertEquals(total.toDouble(), times.total, 0.0)
        // 음성이 빈틈없이 이어짐
        assertEquals(0, made.cuts[0].from)
        made.cuts.zipWithNext { a, b -> assertEquals(a.to, b.from) }
        val scenes =
            Json
                .parseToJsonElement(text)
                .jsonObject
                .getValue("scenes")
                .jsonArray
        return scenes.map { it.jsonObject } to made.cuts.map { it.from to it.to }
    }

    private fun JsonObject.number(name: String) = get(name)?.jsonPrimitive?.long

    private fun JsonObject.steps() = get("steps")?.jsonArray.orEmpty().map { it.jsonObject }

    @Test
    fun `a scene for each page and click, with its part of the sound`() {
        val (scenes, cuts) =
            made(9000, place(0, 1), place(3000.4, 1, 1), place(5000, 1, 1), place(7000, 2), kind = LessonKind.SLIDES)
        assertEquals(
            listOf(
                listOf("s001", 1L, null, "audio/s001.wav"),
                listOf("s002", 1L, 1L, "audio/s002.wav"),
                listOf("s003", 2L, null, "audio/s003.wav"),
            ),
            scenes.map {
                listOf(
                    it["id"]!!.jsonPrimitive.content,
                    it.number("page"),
                    it.number("click"),
                    it["audio"]!!.jsonPrimitive.content,
                )
            },
        )
        assertEquals(listOf(0L to 3000L, 3000L to 7000L, 7000L to 9000L), cuts)
    }

    @Test
    fun `a page passed by makes no scene, and its sound goes to the next, or the last`() {
        fun at(
            total: Long,
            vararg places: Pair<Int, Int>,
        ): List<List<Long>> {
            val (scenes, cuts) = made(total, *places.map { (t, page) -> place(t, page) }.toTypedArray())
            return scenes.mapIndexed { i, scene -> listOf(scene.number("page")!!, cuts[i].first, cuts[i].second) }
        }
        assertEquals(listOf(listOf(1L, 0L, 3000L), listOf(4L, 3000L, 9000L)), at(9000, 0 to 1, 3000 to 2, 3200 to 3, 3499 to 4))
        assertEquals(listOf(listOf(1L, 0L, 3400L)), at(3400, 0 to 1, 3000 to 2))
        // 다음 쪽에 갔다 돌아옴
        assertEquals(listOf(listOf(1L, 0L, 9000L)), at(9000, 0 to 1, 3000 to 2, 3300 to 1))
        assertEquals(
            listOf(listOf(1L, 0L, 3000L), listOf(2L, 3000L, 3500L), listOf(1L, 3500L, 9000L)),
            at(9000, 0 to 1, 3000 to 2, 3500 to 1),
        )
        assertEquals(listOf(listOf(2L, 0L, 300L)), at(300, 0 to 1, 200 to 2))
    }

    @Test
    fun `strokes in the time of their scene, and those there already on a page gone back to`() {
        val (scenes) =
            made(
                9000,
                place(0, 1),
                line(1, 1000, 1),
                line(2, 2000, 1),
                gone(2600, 2),
                place(4000, 2),
                line(3, 4500, 2),
                place(6000, 1),
                gone(7000, 1),
                line(4, 7500, 1),
            )
        assertEquals(
            listOf(
                listOf(listOf(1000L, 400L, null), listOf(2000L, 400L, 2600L)),
                listOf(listOf(500L, 400L, null)),
                listOf(listOf(0L, 0L, 1000L), listOf(1500L, 400L, null)),
            ),
            scenes.map { scene -> scene.steps().map { listOf(it.number("start_ms"), it.number("duration_ms"), it.number("end_ms")) } },
        )
        val times =
            scenes[2]
                .steps()[0]
                .getValue("points")
                .jsonArray
                .map { it.jsonArray[2].jsonPrimitive.int }
        assertEquals(listOf(0, 0, 0), times)
    }

    @Test
    fun `a line ends as its page turns or the class does, and one all out of the page is left out`() {
        val out = listOf(InkPoint(1.2, 0.0, 0.0), InkPoint(1.3, 0.0, 100.0))
        val (scenes) = made(5000, place(0, 1), line(1, 2800, 1), place(3000, 2), line(2, 4900, 2, 1000), line(3, 3500, 2, points = out))
        assertEquals(
            listOf(listOf(listOf(2800L, 200L, 2L)), listOf(listOf(1900L, 0L, 1L))),
            scenes.map { scene ->
                scene.steps().map {
                    listOf(
                        it.number("start_ms"),
                        it.number("duration_ms"),
                        it
                            .getValue("points")
                            .jsonArray.size
                            .toLong(),
                    )
                }
            },
        )
    }

    @Test
    fun `a line rubbed out at once keeps an end after its start`() {
        val dot = line(1, 1000, 1, width = 300.0, points = listOf(InkPoint(0.5, 0.5, 0.0)))
        val (scenes) = made(5000, place(0, 1), dot, gone(1000.2, 1))
        assertEquals(
            listOf(1000L, 1001L, 100L),
            scenes[0].steps()[0].let {
                listOf(it.number("start_ms"), it.number("end_ms"), it.number("width"))
            },
        )
    }

    /** 획 3,000개를 쓰고 여러 쪽을 60번 오간 두 시간. 쓴 글을 통째로 들고 있지 않는지 봄 */
    @Test
    fun `a long class is written a stroke at a time`() {
        val total = 7_200_000L
        val points = List(40) { InkPoint(it / 40.0, 0.5, it * 12.0) }
        val strokes = List(3000) { line(it, it * 2390, it % 5 + 1, points = points) }
        val made = classLessonOf(head, List(60) { place(it * 120_000, it % 5 + 1) } + strokes, total)!!
        var length = 0L
        var longest = 0
        made.writeTo(
            object : Appendable {
                override fun append(text: CharSequence): Appendable {
                    length += text.length
                    longest = maxOf(longest, text.length)
                    return this
                }

                override fun append(
                    text: CharSequence,
                    from: Int,
                    to: Int,
                ) = append(text.subSequence(from, to))

                override fun append(letter: Char) = append(letter.toString())
            },
        )
        assertTrue("$length", length > 10_000_000)
        assertTrue("$longest", longest < 2000)
    }

    @Test
    fun `the time paused is no time of the sound`() {
        val clock = ClassClock()
        assertEquals(0.0 to true, clock.ms(50.0) to clock.isOn(50.0))
        clock.go(100.0)
        clock.pause(1100.0, 998.0)
        clock.go(5000.0)
        assertEquals(
            listOf(500.0 to true, 998.0 to true, 998.0 to false, 998.0 to false, 998.0 to true, 1498.0 to true),
            listOf(600.0, 1099.0, 1100.0, 3000.0, 5000.0, 5500.0).map { clock.ms(it) to clock.isOn(it) },
        )
    }

    @Test
    fun `notes come back as they were, also those of an app cut off in the middle of a line`() {
        val notes = listOf(place(0, 1), line(1, 900, 1), gone(1200.25, 1, 2))
        val text = (listOf(head.toLine()) + notes.map { it.toLine() } + """{"t":900,"in""").asSequence()
        assertEquals(head to notes, classNotesOf(text))
        assertNull(classNotesOf(sequenceOf("")))
    }

    @Test
    fun `a line is kept until the class was paused, and one begun while paused is not`() {
        val clock = ClassClock()
        clock.go(1000.0)
        clock.pause(3000.0, 2000.0)
        val notes = mutableListOf<ClassNote>()
        val scribe = ClassScribe(clock, onClosed = {}, notes::add)

        fun tell(vararg at: Double): Boolean {
            val points = at.map { Spot(1 / 3.0, 0.5) }
            return scribe.line(TimedLine(7, 2, ClassLine(points, "#000000", 1.0, isMarker = true), at.toList()), points, 4.0)
        }
        assertEquals(true, tell(2900.0, 2950.0, 3100.0))
        assertEquals(false, tell(3000.0, 3100.0))
        val kept = listOf(InkPoint(0.33333, 0.5, 0.0), InkPoint(0.33333, 0.5, 50.0))
        assertEquals(listOf<ClassNote>(ClassNote.Written(1900.0, 7, 2, true, "#000000", 4.0, kept)), notes)
    }
}
