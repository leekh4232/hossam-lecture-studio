package kr.hossam.lecturestudio.android.feature.document.output

import org.junit.Assert.assertEquals
import org.junit.Test

class SavedPercentTest {
    @Test
    fun percentIsRoundedDown() {
        assertEquals(27, savedPercent(248, 181))
        assertEquals(0, savedPercent(1000, 991))
    }

    @Test
    fun growingIsNoGain() {
        assertEquals(0, savedPercent(100, 100))
        assertEquals(0, savedPercent(100, 120))
        assertEquals(0, savedPercent(0, 120))
    }
}
