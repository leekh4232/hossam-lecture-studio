package kr.hossam.lecturestudio.android.engine.pdf

import org.junit.Assert.assertEquals
import org.junit.Test

class PdfColorTest {
    @Test
    fun readsEveryColorSpace() {
        assertEquals(0xFFFFFF, floatArrayOf(1f).toRgb())
        assertEquals(0xFF0000, floatArrayOf(1f, 0f, 0f).toRgb())
        assertEquals(0x00FFFF, floatArrayOf(1f, 0f, 0f, 0f).toRgb())
        assertEquals(0x000000, floatArrayOf().toRgb())
    }
}
