package kr.hossam.lecturestudio.android.feature.document.reader

import kr.hossam.lecturestudio.android.core.model.ReadTheme
import kr.hossam.lecturestudio.android.feature.document.OpenStatusTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PageColorsTest {
    private fun ReadTheme.turn(vararg rgb: Float): FloatArray {
        val m = colorMatrix()!!
        return FloatArray(3) { row -> (0..2).map { m[row * 5 + it] * rgb[it] }.sum() + m[row * 5 + 4] }
    }

    @Test
    fun whiteAndBlackBecomePaperAndInk() {
        assertNull(ReadTheme.LIGHT.colorMatrix())
        assertArrayEquals(floatArrayOf(0xF4.toFloat(), 0xEC.toFloat(), 0xD8.toFloat()), ReadTheme.SEPIA.turn(255f, 255f, 255f), 0.5f)
        assertArrayEquals(floatArrayOf(74f, 59f, 40f), ReadTheme.SEPIA.turn(0f, 0f, 0f), 0.5f)
        assertArrayEquals(FloatArray(3) { 0x1F.toFloat() }, ReadTheme.DARK.turn(255f, 255f, 255f), 0.5f)
        assertArrayEquals(FloatArray(3) { 224.4f }, ReadTheme.DARK.turn(0f, 0f, 0f), 0.5f)
    }

    @Test
    fun onlyNotesKeepTheirColors() {
        val document = OpenStatusTest.FakeDocument(repaired = false, notes = setOf(1))
        for (theme in ReadTheme.entries) {
            assertEquals(listOf(theme, ReadTheme.LIGHT, theme), (0..2).map { theme.on(document, it) })
        }
    }
}
