package kr.hossam.lecturestudio.android.engine.lesson

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoFramesTest {
    private fun yuv(color: Int) =
        listOf(VideoFrames.lumaOf(color), VideoFrames.blueOf(color), VideoFrames.redOf(color)).map { it.toInt() and 0xFF }

    @Test
    fun colorsAreBt709InLimitedRange() {
        assertEquals(listOf(16, 128, 128), yuv(0x000000))
        assertEquals(listOf(235, 128, 128), yuv(0xFFFFFF))
        assertEquals(listOf(63, 102, 240), yuv(0xFF0000))
        assertEquals(listOf(173, 42, 26), yuv(0x00FF00))
        assertEquals(listOf(32, 240, 118), yuv(0x0000FF))
    }

    @Test
    fun fourPixelsShareTheirMeanColor() {
        assertEquals(0x804001, VideoFrames.mean(0xFF0000, 0xFF0000, 0x008002, 0x008001))
    }
}
