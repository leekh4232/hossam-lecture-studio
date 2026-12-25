package kr.hossam.lecturestudio.android.feature.document.output

import kr.hossam.lecturestudio.android.core.model.FloatRect
import org.junit.Assert.assertEquals
import org.junit.Test

class CaptureScaleTest {
    private val small = FloatRect(10f, 10f, 110f, 60f)

    @Test
    fun captureIsAtLeast200DpiAndAsSharpAsTheScreen() {
        assertEquals(200 / 72f, captureScale(small, shown = 1f), 0.001f)
        assertEquals(6f, captureScale(small, shown = 6f), 0.001f)
    }

    @Test
    fun wideAreasStayUnderThePixelLimit() {
        assertEquals(0.5f, captureScale(FloatRect(0f, 0f, 10_000f, 10_000f), shown = 6f), 0.001f)
    }
}
