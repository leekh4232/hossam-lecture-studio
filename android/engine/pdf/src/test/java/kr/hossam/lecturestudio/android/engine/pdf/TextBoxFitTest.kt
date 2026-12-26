package kr.hossam.lecturestudio.android.engine.pdf

import kr.hossam.lecturestudio.android.core.model.FloatRect
import org.junit.Assert.assertEquals
import org.junit.Test

class TextBoxFitTest {
    // 라틴 글자는 모두 0.5em으로 봄
    private fun widths(
        text: String,
        room: Float = Float.POSITIVE_INFINITY,
    ) = lineWidths(text, size = 10f, room) { 0.5f }

    @Test
    fun koreanAndWhatFollowsItTakeWholeEm() {
        assertEquals(listOf(20f), widths("abcd"))
        // 한글 뒤의 숫자와 빈칸도 1em
        assertEquals(listOf(40f), widths("가 12"))
    }

    @Test
    fun breaksOnlyAtSpacesAndNewlines() {
        assertEquals(listOf(20f, 20f), widths("abcd efgh", room = 30f))
        assertEquals(listOf(20f, 10f), widths("abcd\nef"))
        assertEquals(listOf(40f), widths("abcdefgh", room = 10f))
    }

    @Test
    fun boxGrowsUntilTextFits() {
        val rect = FloatRect(10f, 10f, 40f, 20f)
        val oneLine = fitText("abcd efgh", 10f, rect, pad = 0f, wrap = false) { 0.5f }
        assertEquals(FloatRect(10f, 10f, 56f, 22f), oneLine)
        val wrapped = fitText("abcd efgh", 10f, rect, pad = 0f, wrap = true) { 0.5f }
        assertEquals(FloatRect(10f, 10f, 40f, 34f), wrapped)
    }

    @Test
    fun turnedBoxGrowsFromWhereItsTextStarts() {
        val rect = FloatRect(100f, 100f, 120f, 200f)
        // 글줄은 10, 줄이 쌓이는 쪽은 30 넓어지게 함
        val fit = { upright: FloatRect -> upright.copy(right = upright.right + 10, bottom = upright.bottom + 30) }
        assertEquals(FloatRect(100f, 100f, 130f, 230f), fitTurned(rect, 0, fit))
        assertEquals(FloatRect(70f, 100f, 120f, 210f), fitTurned(rect, 1, fit))
        assertEquals(FloatRect(90f, 70f, 120f, 200f), fitTurned(rect, 2, fit))
        assertEquals(FloatRect(100f, 90f, 150f, 200f), fitTurned(rect, 3, fit))
    }
}
