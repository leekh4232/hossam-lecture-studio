package kr.hossam.lecturestudio.android.engine.lesson

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** 강의의 소리는 모두 이 빠르기로 바꿔 씀(PC판과 같음) */
const val RATE = 48_000

/**
 * 소리의 빠르기를 [from]에서 [RATE]로 바꿈. 앞뒤가 밀리지 않으므로 소리가 나는 때는 그대로임.
 * 값은 채널을 번갈아 적은 16비트이고, 토막으로 나누어 [add]한 뒤 [finish]함
 */
internal class Resampler(
    private val channels: Int,
    from: Int,
) {
    // 나올 샘플 up개마다 들어온 샘플 down개를 씀
    private val up: Int
    private val down: Int

    /** 나올 샘플 하나에 쓰는 앞쪽 샘플 수. 뒤쪽도 같음 */
    private val reach: Int
    private val taps: FloatArray

    // [reach]만큼 앞의 빈 소리로 시작함
    private var held: ShortArray
    private var heldFrames: Int

    /** [held]의 첫 샘플이 들어온 것 가운데 몇 번째인지 */
    private var heldFrom: Long
    private var received = 0L
    private var given = 0L

    init {
        val common = gcd(RATE, from)
        up = RATE / common
        down = from / common
        // 느리게 바꿀 때는 담을 수 없는 높은 소리를 함께 뺌
        val cut = minOf(1.0, RATE.toDouble() / from)
        reach = ceil(ZEROS / cut).toInt()
        taps = FloatArray(up * reach * 2)
        for (phase in 0 until up) {
            for (k in 0 until reach * 2) {
                val away = k - (reach - 1) - phase.toDouble() / up
                taps[phase * reach * 2 + k] = (cut * sinc(away * cut) * window(away / reach)).toFloat()
            }
        }
        held = ShortArray(reach * channels)
        heldFrames = reach
        heldFrom = -reach.toLong()
    }

    fun add(
        samples: ShortArray,
        frames: Int,
    ): ShortArray {
        held = held.copyOf((heldFrames + frames) * channels)
        samples.copyInto(held, heldFrames * channels, 0, frames * channels)
        heldFrames += frames
        received += frames
        return give(until = Long.MAX_VALUE)
    }

    /** 남은 것. 모두 합하면 들어온 길이와 같음 */
    fun finish(): ShortArray {
        held = held.copyOf((heldFrames + reach) * channels)
        heldFrames += reach
        return give(until = (received * up + down / 2) / down)
    }

    private fun give(until: Long): ShortArray {
        // 뒤쪽 샘플까지 다 온 것만 냄
        val ready = heldFrom + heldFrames - reach
        val next = minOf(until, (ready * up + down - 1).floorDiv(down.toLong())).coerceAtLeast(given)
        val out = ShortArray((next - given).toInt() * channels)
        for (i in 0 until out.size / channels) {
            val at = (given + i) * down
            val phase = (at % up).toInt() * reach * 2
            val first = (at / up - (reach - 1) - heldFrom).toInt()
            for (c in 0 until channels) {
                var sum = 0f
                for (k in 0 until reach * 2) sum += taps[phase + k] * held[(first + k) * channels + c]
                out[i * channels + c] = sum.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
        }
        given = next
        val drop = (given * down / up - (reach - 1) - heldFrom).toInt().coerceIn(0, heldFrames)
        held = held.copyOfRange(drop * channels, heldFrames * channels)
        heldFrames -= drop
        heldFrom += drop
        return out
    }

    private companion object {
        /** 창 한쪽에 드는 sinc의 0의 수 */
        const val ZEROS = 24.0

        fun sinc(x: Double) = if (x == 0.0) 1.0 else sin(PI * x) / (PI * x)

        /** 블랙맨 창. [x]는 -1~1 */
        fun window(x: Double) = if (x <= -1 || x >= 1) 0.0 else 0.42 + 0.5 * cos(PI * x) + 0.08 * cos(2 * PI * x)

        tailrec fun gcd(
            a: Int,
            b: Int,
        ): Int = if (b == 0) a else gcd(b, a % b)
    }
}
