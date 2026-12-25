package kr.hossam.lecturestudio.android.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MarkMathTest {
    private val line = line(0f, 0f, 50f, 10f)
    private val next = line(0f, 30f, 50f, 40f)

    /** 10pt짜리 글자 다섯 */
    private val letters = List(5) { corners(it * 10f, 0f, it * 10f + 10f, 10f) }

    private fun line(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
    ) = MarkLine(Pt(left, top), Pt(right, top), Pt(left, bottom))

    private fun corners(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
    ) = listOf(Pt(left, top), Pt(right, top), Pt(left, bottom), Pt(right, bottom))

    private fun erase(
        path: List<Pt>,
        part: Boolean = true,
        letters: List<List<Pt>> = this.letters,
    ) = MarkMath.erase(listOf(line, next), letters, path, 2f, part)

    @Test
    fun missesMarksOutOfReach() = assertNull(erase(listOf(Pt(25f, 20f))))

    @Test
    fun wholeMarkGoesWhenOneLineIsTouched() = assertEquals(emptyList<MarkLine>(), erase(listOf(Pt(25f, 5f)), part = false))

    @Test
    fun partTakesOnlyTouchedLetters() =
        assertEquals(listOf(line(0f, 0f, 20f, 10f), line(30f, 0f, 50f, 10f), next), erase(listOf(Pt(25f, -1f), Pt(25f, 11f))))

    /** 점이 드문 빠른 손짓도 사이에 든 글자를 빠뜨리지 않음 */
    @Test
    fun partTakesLettersBetweenSparsePoints() = assertEquals(listOf(line(0f, 0f, 10f, 10f), next), erase(listOf(Pt(15f, 5f), Pt(60f, 5f))))

    @Test
    fun partTakesWholeLineWithoutLetters() = assertEquals(listOf(next), erase(listOf(Pt(25f, 5f)), letters = emptyList()))

    /** 아래로 쓴 글 */
    @Test
    fun partFollowsTurnedText() {
        val turned = MarkLine(Pt(10f, 0f), Pt(10f, 50f), Pt(0f, 0f))
        val letters = List(5) { corners(0f, it * 10f, 10f, it * 10f + 10f) }
        assertEquals(
            listOf(MarkLine(Pt(10f, 20f), Pt(10f, 50f), Pt(0f, 20f))),
            MarkMath.erase(listOf(turned), letters, listOf(Pt(5f, 0f), Pt(5f, 15f)), 2f, part = true),
        )
    }
}
