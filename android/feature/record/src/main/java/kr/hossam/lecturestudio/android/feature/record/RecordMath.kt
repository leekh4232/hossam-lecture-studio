package kr.hossam.lecturestudio.android.feature.record

import kr.hossam.lecturestudio.android.core.media.NAME_BYTES
import kr.hossam.lecturestudio.android.core.media.safeName
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/** 영상의 크기. 긴 변이 [longest]이고 비율이 [ratio](가로/세로)에 가장 가까운, 인코더가 받는 배수 */
internal fun videoSize(
    ratio: Float,
    longest: Int,
    widthStep: Int,
    heightStep: Int,
): Pair<Int, Int> {
    fun fit(
        side: Float,
        step: Int,
    ): Int {
        val even = max(step, 2)
        return ((side / even).roundToInt() * even).coerceAtLeast(even)
    }
    return fit(longest * minOf(ratio, 1f), widthStep) to fit(longest / max(ratio, 1f), heightStep)
}

/** 확장자와 겹칠 때의 번호를 뺀 영상 이름. 「2026-12-23 16;30;05ㅣlecture」 */
internal fun videoName(
    time: LocalDateTime,
    title: String,
): String {
    val front = time.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH;mm;ss")) + "ㅣ"
    return front + safeName(title, NAME_BYTES - front.toByteArray().size)
}

/** 「03:07」, 한 시간이 넘으면 「1:03:07」 */
internal fun timeText(seconds: Long): String {
    val hours = seconds / 3600
    val rest = String.format(Locale.ROOT, "%02d:%02d", seconds / 60 % 60, seconds % 60)
    return if (hours > 0) "$hours:$rest" else rest
}
