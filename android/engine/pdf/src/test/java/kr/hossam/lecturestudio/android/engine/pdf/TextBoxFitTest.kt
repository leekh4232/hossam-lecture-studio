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
}
