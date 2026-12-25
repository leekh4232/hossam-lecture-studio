package kr.hossam.lecturestudio.android.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class NotePageTest {
    private fun page(
        kind: NoteKind,
        date: String,
        mondayFirst: Boolean = false,
        wide: Boolean = false,
        size: NoteSize = NoteSize.A4,
    ) = NotePage(NoteStyle(kind, wide, mondayFirst, size), LocalDate.parse(date).toEpochDay())

    private fun weeks(
        date: String,
        mondayFirst: Boolean = false,
    ) = weeksOfMonth(LocalDate.parse(date), mondayFirst)

    @Test
    fun weekStartsOnTheChosenDay() {
        assertEquals("2026년 12월 20일 ~ 26일", page(NoteKind.WEEK, "2026-12-23").title)
        assertEquals("2026년 12월 21일 ~ 27일", page(NoteKind.WEEK, "2026-12-23", mondayFirst = true).title)
        // 첫날과 끝날을 골라도 같은 주
        assertEquals("2026년 12월 20일 ~ 26일", page(NoteKind.WEEK, "2026-12-20").title)
        assertEquals("2026년 12월 21일 ~ 27일", page(NoteKind.WEEK, "2026-12-27", mondayFirst = true).title)
    }

    @Test
    fun weekTitleNamesNewMonthAndYear() {
        assertEquals("2026년 11월 29일 ~ 12월 5일", page(NoteKind.WEEK, "2026-12-01").title)
        assertEquals("2026년 12월 27일 ~ 2027년 1월 2일", page(NoteKind.WEEK, "2027-01-01").title)
    }

    @Test
    fun monthTakesFourToSixWeeks() {
        assertEquals(4, weeks("2026-02-10").size)
        assertEquals(5, weeks("2026-02-10", mondayFirst = true).size)
        assertEquals(5, weeks("2026-12-23").size)
        assertEquals(6, weeks("2026-08-31").size)
    }

    @Test
    fun monthIsFilledWithDaysAround() {
        val days = weeks("2026-12-23").flatten()
        assertEquals(LocalDate.parse("2026-11-29"), days.first())
        assertEquals(LocalDate.parse("2027-01-02"), days.last())
    }

    @Test
    fun leapDayIsInItsMonth() {
        assertTrue(LocalDate.parse("2028-02-29") in weeks("2028-02-01").flatten())
        assertEquals("2028년 2월", page(NoteKind.MONTH, "2028-02-29").title)
        assertEquals("2028년 2월 27일 ~ 3월 4일", page(NoteKind.WEEK, "2028-02-29").title)
    }

    @Test
    fun fileIsStampedWithWhatThePageShows() {
        val today = LocalDate.parse("2026-12-23")
        assertEquals("2027-01", page(NoteKind.MONTH, "2027-01-15").fileStamp(today))
        assertEquals("2026-12-27", page(NoteKind.WEEK, "2027-01-01").fileStamp(today))
        assertEquals("2026-12-23", page(NoteKind.LINED, "2027-01-15").fileStamp(today))
        assertNull(page(NoteKind.LINED, "2027-01-15").title)
    }

    @Test
    fun linesAreSpacedFromTheMiddle() {
        assertEquals(listOf(1f, 4f, 7f), evenly(0f, 8f, 3f))
    }

    @Test
    fun weekFillsTheLeftColumnFirst() {
        // 해를 넘는 주
        val sunday = listOf("12/27", "12/28", "12/29", "12/30", "12/31", "1/1", "1/2", "메모")
        val monday = listOf("12/28", "12/29", "12/30", "12/31", "1/1", "1/2", "1/3", "메모")
        for (wide in listOf(false, true)) {
            for ((mondayFirst, expected) in listOf(false to sunday, true to monday)) {
                val labels =
                    page(NoteKind.WEEK, "2027-01-01", mondayFirst, wide)
                        .draw()
                        .marks
                        .filterIsInstance<NoteMark.Label>()
                        .filter { it.text in expected }
                val columns =
                    labels
                        .sortedWith(compareBy({ it.at.x }, { it.at.y }))
                        .groupBy { it.at.x }
                        .values
                        .toList()
                assertEquals(expected.chunked(4), columns.map { column -> column.map { it.text } })
                assertEquals(columns[0].map { it.at.y }, columns[1].map { it.at.y })
            }
        }
    }

    @Test
    fun weekCellsAreRuledEvenlyToTheBottom() {
        // 칸마다 쓰는 자리의 수. 날짜 아래 구분선까지 줄은 하나 더 많음
        val expected =
            listOf(
                Triple(NoteSize.A4, false, 7),
                Triple(NoteSize.A4, true, 4),
                Triple(NoteSize.SCREEN, false, 8),
                Triple(NoteSize.SCREEN, true, 3),
            )
        for ((size, wide, spaces) in expected) {
            val sheet = page(NoteKind.WEEK, "2026-12-23", wide = wide, size = size).draw()
            val columns =
                sheet.marks
                    .filterIsInstance<NoteMark.Line>()
                    .groupBy({ it.from.x to it.to.x }, { it.from.y })
                    .toSortedMap(compareBy { it.first })
            assertEquals(2, columns.size)
            val (left, right) = columns.keys.toList()
            assertEquals(left.second - left.first, right.second - right.first, 0.01f)
            assertTrue(left.second < right.first)
            for (ys in columns.values) {
                assertEquals(4 * (spaces + 1), ys.size)
                val gaps = ys.sorted().chunked(spaces + 1).flatMap { cell -> cell.zipWithNext { upper, lower -> lower - upper } }
                // 7.5~9.1mm
                for (gap in gaps) {
                    assertEquals(gaps.first(), gap, 0.01f)
                    assertTrue("$gap", gap in 21.3f..25.8f)
                }
            }
        }
    }

    @Test
    fun everyNoteStaysOnItsPage() {
        val sizes =
            mapOf(
                (NoteSize.A4 to false) to PageSize(595f, 842f),
                (NoteSize.A4 to true) to PageSize(842f, 595f),
                (NoteSize.SCREEN to false) to PageSize(540f, 960f),
                (NoteSize.SCREEN to true) to PageSize(960f, 540f),
            )
        for (kind in NoteKind.entries) {
            for ((shape, expected) in sizes) {
                val (size, wide) = shape
                val sheet = page(kind, "2026-08-05", wide = wide, size = size).draw()
                assertEquals(expected, sheet.size)
                val whole = FloatRect(0f, 0f, sheet.size.width, sheet.size.height)
                val paper = if (kind == NoteKind.LEGAL) 0xFFF9D6 else 0xFFFFFF
                assertEquals(NoteMark.Fill(whole, paper), sheet.marks.first())
                assertEquals(kind == NoteKind.BLANK, sheet.marks.size == 1)
                for (point in sheet.marks.flatMap(::corners)) {
                    assertTrue("$kind $point", point.x in 0f..sheet.size.width && point.y in 0f..sheet.size.height)
                }
            }
        }
    }

    private fun corners(mark: NoteMark): List<Pt> =
        when (mark) {
            is NoteMark.Fill -> listOf(Pt(mark.area.left, mark.area.top), Pt(mark.area.right, mark.area.bottom))
            is NoteMark.Line -> listOf(mark.from, mark.to)
            is NoteMark.Dot -> listOf(mark.at)
            is NoteMark.Label -> listOf(mark.at)
        }
}
