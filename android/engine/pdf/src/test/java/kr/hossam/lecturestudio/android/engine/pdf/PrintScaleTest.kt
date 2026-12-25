package kr.hossam.lecturestudio.android.engine.pdf

import org.junit.Assert.assertEquals
import org.junit.Test

class PrintScaleTest {
    @Test
    fun lowQualityIs150Dpi() {
        assertEquals(150 / 72f, printScale(595f, 842f), 0.001f)
    }

    @Test
    fun hugePagesStayUnderThePixelLimit() {
        val scale = printScale(10_000f, 10_000f)
        assertEquals(0.5f, scale, 0.001f)
    }
}
