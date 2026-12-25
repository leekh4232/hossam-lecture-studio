package kr.hossam.lecturestudio.android.engine.pdf

import kr.hossam.lecturestudio.android.core.model.FloatRect
import kr.hossam.lecturestudio.android.core.model.NoteMark
import kr.hossam.lecturestudio.android.core.model.NoteSheet
import kr.hossam.lecturestudio.android.core.model.PageSize
import kr.hossam.lecturestudio.android.core.model.Pt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfNotesTest {
    private val glyphs = mapOf('가' to Glyph(0x1A2B, 1f), '1' to Glyph(0x12, 0.5f))

    private fun content(vararg marks: NoteMark) = NoteSheet(PageSize(100f, 200f), marks.toList()).content(glyphs).trim().lines()

    @Test
    fun heightIsCountedFromTheBottom() {
        assertEquals(
            listOf("1.000 0.000 0.000 rg 10.00 160.00 20.00 10.00 re f", "0.000 0.000 1.000 RG 0.50 w", "0.00 199.00 m 5.00 199.00 l S"),
            content(
                NoteMark.Fill(FloatRect(10f, 30f, 30f, 40f), 0xFF0000),
                NoteMark.Line(Pt(0f, 1f), Pt(5f, 1f), 0.5f, 0x0000FF),
            ),
        )
    }

    @Test
    fun dotsShareOneStyle() {
        val dots = listOf(1f, 2f).map { NoteMark.Dot(Pt(it, 0f), 0.5f, 0) }.toTypedArray()
        assertEquals(
            listOf("1 J", "0.000 0.000 0.000 RG 1.00 w", "1.00 200.00 m 1.01 200.00 l S", "2.00 200.00 m 2.01 200.00 l S"),
            content(*dots),
        )
    }

    @Test
    fun centeredTextStartsHalfItsWidthEarlier() {
        assertEquals(
            listOf("BT 0.000 0.000 0.000 rg /F0 10.00 Tf 42.50 180.00 Td <1A2B0012> Tj ET"),
            content(NoteMark.Label("가1", Pt(50f, 20f), 10f, 0, centered = true)),
        )
    }

    @Test
    fun glyphsMapBackToLetters() {
        assertTrue("2 beginbfchar\n<1A2B> <AC00>\n<0012> <0031>\nendbfchar" in unicodeMap(glyphs))
    }
}
