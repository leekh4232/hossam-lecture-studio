package kr.hossam.lecturestudio.android.engine.lesson

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

class ResamplerTest {
    private fun tone(
        rate: Int,
        frames: Int,
        channels: Int = 1,
    ) = ShortArray(frames * channels) { (10_000 * sin(2 * PI * 440 * (it / channels) / rate)).roundToInt().toShort() }

    /** [step]개씩 나누어 넣음 */
    private fun change(
        samples: ShortArray,
        from: Int,
        channels: Int,
        step: Int,
    ): ShortArray {
        val resampler = Resampler(channels, from)
        val parts = samples.asList().chunked(step * channels).map { resampler.add(it.toShortArray(), it.size / channels) }
        return (parts + resampler.finish()).flatMap { it.asList() }.toShortArray()
    }

    @Test
    fun soundKeepsItsLengthAndItsPlace() {
        for (from in listOf(16_000, 22_050, 24_000, 44_100, 96_000)) {
            val out = change(tone(from, from), from, channels = 1, step = 1_000)
            assertEquals("$from", RATE, out.size)
            val same = tone(RATE, RATE)
            // 처음과 끝은 소리가 갑자기 나고 그쳐서 다를 수 있음
            val worst = (500 until RATE - 500).maxOf { abs(out[it] - same[it]) }
            assertEquals("$from", 0.0, worst.toDouble(), 20.0)
        }
    }

    @Test
    fun piecesDoNotChangeTheSound() {
        val samples = tone(44_100, 5_000, channels = 2)
        assertArrayEquals(change(samples, 44_100, 2, step = 5_000), change(samples, 44_100, 2, step = 7))
    }

    @Test
    fun soundShorterThanTheFilterKeepsItsLength() {
        assertEquals(6, change(tone(16_000, 2), 16_000, channels = 1, step = 1).size)
        assertEquals(0, change(ShortArray(0), 16_000, channels = 1, step = 1).size)
    }
}
