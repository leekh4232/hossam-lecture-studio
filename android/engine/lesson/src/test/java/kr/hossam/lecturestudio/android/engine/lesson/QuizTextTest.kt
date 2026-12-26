package kr.hossam.lecturestudio.android.engine.lesson

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuizTextTest {
    private val text = QuizText("평균 \uE000의 뜻", mapOf('\uE000' to Formula(0, 3f, 1f, 0.5f, "\\mu")))

    @Test
    fun splitsAtFormulas() {
        assertEquals(listOf("평균 ", "\uE000", "의 뜻"), text.runs(text.text))
        assertEquals("평균 \\mu의 뜻", text.spoken)
        assertEquals(emptyList<String>(), QuizText("").runs(""))
    }

    @Test
    fun wrapsBetweenWordsAndKeepsFormulasWhole() {
        // 글자는 폭 1, 수식은 폭 3
        val measure = { line: String -> line.sumOf { if (it == '\uE000') 3.0 else 1.0 }.toFloat() }
        val wrap = { it: String -> wrapped(it, 5f, measure) { line -> (line.length downTo 1).first { n -> measure(line.take(n)) <= 5f } } }
        assertEquals(listOf("평균", "\uE000의", "뜻"), wrap("평균 \uE000의 뜻"))
        assertEquals(listOf("가나\uE000", "다라"), wrap("가나\uE000다라"))
    }

    @Test
    fun opensFormulaScreenOnlyForOpenings() {
        assertTrue(mayHaveFormula("\\(x\\)"))
        assertTrue(mayHaveFormula("가격은 $5"))
        assertFalse(mayHaveFormula("**굵게** <b>그대로</b>"))
    }

    @Test
    fun findsColorAndClearness() {
        val ink = 0xFF1F2937.toInt()
        assertEquals(ink, clearOf(ink, ink))
        assertEquals(0, clearOf(-1, 0xFF000000.toInt()))
        // 반쯤 비치는 빨강
        assertEquals(0x80FF0000.toInt(), clearOf(0xFFFF7F7F.toInt(), 0xFF800000.toInt()))
    }
}
