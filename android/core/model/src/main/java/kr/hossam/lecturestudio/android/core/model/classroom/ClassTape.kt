package kr.hossam.lecturestudio.android.core.model.classroom

import java.nio.ByteBuffer
import java.nio.ByteOrder

// 수업 녹음의 순수 계산(PC판 desktop/src-tauri/src/class.rs의 Tape를 옮김). 모두 48kHz 모노 16비트

/** 1ms의 표본 수 */
const val CLASS_FRAMES = 48

/** 표본 하나의 바이트 수 */
const val CLASS_BYTES = 2

/**
 * 마이크의 소리를 시계에 맞춰 [write]로 넘김. 늦게 온 소리는 기다리고, 아주 어긋난 만큼만 침묵을 넣거나 버림.
 * 시각은 모두 기기가 켜진 뒤의 ms
 */
class ClassTape(
    private val write: (samples: ShortArray, from: Int, count: Int) -> Unit,
) {
    /** 지금까지 넘긴 표본 수 */
    var given = 0L
        private set

    /** 마지막으로 이어 가기 시작한 때와 그때의 [given]. 멈춰 있으면 때가 null */
    private var since: Long? = null
    private var base = 0L

    /** 마지막으로 무엇이든 들은 때 */
    private var heard = 0L

    /** 최근 [looked]개 동안 시계보다 뒤처진 가장 작은 값과 큰 값 */
    private var least = Long.MAX_VALUE
    private var most = Long.MIN_VALUE
    private var looked = 0L

    /** 시계를 앞질러 아직 버려야 하는 수 */
    private var skip = 0L

    val ms get() = given / CLASS_FRAMES

    fun go(now: Long) {
        since = now
        base = given
        heard = now
        skip = 0
        lookAgain()
    }

    private fun lookAgain() {
        least = Long.MAX_VALUE
        most = Long.MIN_VALUE
        looked = 0
    }

    /** 시계로는 [now]에 있어야 할 표본 수 */
    private fun due(now: Long) = since?.let { base + (now - it) * CLASS_FRAMES } ?: given

    /** 한참 아무것도 오지 않았는지: 마이크가 빠졌거나 기기가 잠들었음 */
    fun isLost(now: Long) = since != null && now - heard > LOST_MS

    /** [samples]의 앞 [count]개를 들음. 마지막 것이 [now]의 소리임 */
    fun hear(
        samples: ShortArray,
        count: Int,
        now: Long,
    ) {
        // 끊긴 뒤에 온 소리는 사용자가 이어 갈 때까지 받지 않음
        if (since == null || isLost(now)) return
        heard = now
        val due = due(now)
        // 이어 가기 전에 들어온 소리
        if (given == base) skip = (count - (due - base)).coerceAtLeast(0)
        val out = minOf(skip, count.toLong()).toInt()
        skip -= out
        val left = count - out
        val behind = due - given - left
        least = minOf(least, behind)
        most = maxOf(most, behind)
        looked += left
        if (looked >= LOOKS) {
            if (least > OFF) {
                silence(least)
            } else if (most < -OFF) {
                skip = -most
            }
            lookAgain()
        }
        push(samples, out, left)
    }

    /** [now]에 멈춤. ms로 딱 떨어지게 맞추고 녹음의 길이(ms)를 돌려줌. 쓰지 못해 던져도 멈춘 것임 */
    fun pause(now: Long): Long {
        if (since != null) {
            // 끊긴 마이크는 기다릴 것이 없음
            val end = maxOf(if (isLost(now)) 0 else due(now), given)
            since = null
            silence((end + CLASS_FRAMES - 1) / CLASS_FRAMES * CLASS_FRAMES - given)
        }
        return ms
    }

    private fun silence(count: Long) {
        val nothing = ShortArray(minOf(count, CLASS_FRAMES * 1000L).toInt())
        var left = count
        while (left > 0) {
            val some = minOf(left, nothing.size.toLong()).toInt()
            push(nothing, 0, some)
            left -= some
        }
    }

    private fun push(
        samples: ShortArray,
        from: Int,
        count: Int,
    ) {
        if (count == 0) return
        write(samples, from, count)
        given += count
    }

    private companion object {
        const val LOST_MS = 3_000

        /** 이만큼(10초) 본 뒤에 이만큼(40ms) 넘게 어긋나 있으면 맞춤 */
        const val LOOKS = 10_000L * CLASS_FRAMES
        const val OFF = 40L * CLASS_FRAMES
    }
}

/** 소리가 [length]바이트인 wav의 머리 */
fun classWavHeader(length: Int): ByteArray =
    ByteBuffer
        .allocate(44)
        .order(ByteOrder.LITTLE_ENDIAN)
        .put("RIFF".toByteArray())
        .putInt(length + 36)
        .put("WAVEfmt ".toByteArray())
        .putInt(16)
        // PCM, 채널 하나
        .putShort(1)
        .putShort(1)
        .putInt(CLASS_FRAMES * 1000)
        .putInt(CLASS_FRAMES * 1000 * CLASS_BYTES)
        .putShort(CLASS_BYTES.toShort())
        .putShort(16)
        .put("data".toByteArray())
        .putInt(length)
        .array()
