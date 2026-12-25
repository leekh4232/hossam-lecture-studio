package kr.hossam.lecturestudio.android.feature.record

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.roundToInt

// 소리의 순수 계산. 모두 48kHz, 섞은 것은 스테레오

internal const val SAMPLE_RATE = 48_000

/** 녹화에 넣을 소리 */
data class SoundChoice(
    val mic: Boolean,
    val device: Boolean,
) {
    val any get() = mic || device
}

/**
 * 한 장치에서 온 소리의 줄. 장치의 시계와 영상의 시계가 조금씩 어긋나므로, 모자라면 [cushion]만큼 다시 모일 때까지 조용히 두고
 * [limit]를 넘으면 오래된 것을 버려 [cushion]만 남김. 크기는 모두 스테레오 한 쌍의 수
 */
internal class SoundQueue(
    private val cushion: Int = SAMPLE_RATE * 80 / 1000,
    private val limit: Int = SAMPLE_RATE * 400 / 1000,
) {
    private val ring = ShortArray(limit * 2)
    private var first = 0
    private var filling = true
    var size = 0
        private set

    /** [samples]의 앞 [count]개. [channels]가 1이면 양쪽에 똑같이 넣음 */
    fun add(
        samples: ShortArray,
        count: Int,
        channels: Int,
    ) {
        for (i in 0 until count / channels) {
            if (size == limit) skip(limit - cushion)
            val at = (first + size) % limit * 2
            ring[at] = samples[i * channels]
            ring[at + 1] = samples[i * channels + channels - 1]
            size++
        }
    }

    /** 앞에서부터 꺼내 [gain]을 곱해 [mix]에 더함 */
    fun addTo(
        mix: FloatArray,
        gain: Float,
    ) {
        if (filling && size < cushion) return
        val count = minOf(size, mix.size / 2)
        filling = count < mix.size / 2
        for (i in 0 until count) {
            val at = (first + i) % limit * 2
            mix[i * 2] += ring[at] * gain
            mix[i * 2 + 1] += ring[at + 1] * gain
        }
        skip(count)
    }

    fun clear() {
        skip(size)
        filling = true
    }

    private fun skip(count: Int) {
        first = (first + count) % limit
        size -= count
    }
}

/** 섞은 소리를 16비트로. 넘치는 것은 자름 */
internal fun FloatArray.toPcm(into: ShortArray) {
    for (i in indices) into[i] = this[i].roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
}

/** 가장 큰 소리의 크기(dBFS). 조용하면 [QUIET] */
internal fun levelOf(
    samples: ShortArray,
    count: Int,
): Float {
    val peak = (0 until count).maxOfOrNull { abs(samples[it].toInt()) } ?: 0
    return if (peak == 0) QUIET else (20 * log10(peak / 32768f)).coerceIn(QUIET, 0f)
}

internal const val QUIET = -60f
