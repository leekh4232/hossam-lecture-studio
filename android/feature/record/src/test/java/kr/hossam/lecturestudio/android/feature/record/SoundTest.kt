package kr.hossam.lecturestudio.android.feature.record

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class SoundTest {
    private val queue = SoundQueue(cushion = 2, limit = 4)

    private fun take(pairs: Int) = FloatArray(pairs * 2).also { queue.addTo(it, gain = 1f) }

    @Test
    fun waitsForTheCushion() {
        queue.add(shortArrayOf(1), 1, channels = 1)
        assertArrayEquals(floatArrayOf(0f, 0f), take(1), 0f)
        queue.add(shortArrayOf(2), 1, channels = 1)
        assertArrayEquals(floatArrayOf(1f, 1f), take(1), 0f)
        assertArrayEquals(floatArrayOf(2f, 2f), take(1), 0f)
    }

    @Test
    fun emptiedQueueWaitsAgain() {
        queue.add(shortArrayOf(1, 2), 2, channels = 1)
        assertArrayEquals(floatArrayOf(1f, 1f, 2f, 2f, 0f, 0f), take(3), 0f)
        queue.add(shortArrayOf(3), 1, channels = 1)
        assertArrayEquals(floatArrayOf(0f, 0f), take(1), 0f)
    }

    @Test
    fun oldSoundIsDroppedWhenFull() {
        queue.add(shortArrayOf(1, 2, 3, 4, 5), 5, channels = 1)
        assertEquals(3, queue.size)
        assertArrayEquals(floatArrayOf(3f, 3f, 4f, 4f, 5f, 5f), take(3), 0f)
    }

    @Test
    fun stereoKeepsItsSidesAndGainIsApplied() {
        queue.add(shortArrayOf(10, 20, 30, 40), 4, channels = 2)
        val mix = floatArrayOf(1f, 1f)
        queue.addTo(mix, gain = 0.5f)
        assertArrayEquals(floatArrayOf(6f, 11f), mix, 0f)
    }

    @Test
    fun loudMixIsCut() {
        val pcm = ShortArray(3)
        floatArrayOf(40_000f, -40_000f, 12.4f).toPcm(pcm)
        assertArrayEquals(shortArrayOf(32_767, -32_768, 12), pcm)
    }

    @Test
    fun levelIsThePeakInDecibels() {
        assertEquals(QUIET, levelOf(shortArrayOf(0, 0), 2), 0f)
        assertEquals(-6f, levelOf(shortArrayOf(100, -16_384), 2), 0.1f)
        // 읽은 만큼만 봄
        assertEquals(QUIET, levelOf(shortArrayOf(0, 16_384), 1), 0f)
    }
}
