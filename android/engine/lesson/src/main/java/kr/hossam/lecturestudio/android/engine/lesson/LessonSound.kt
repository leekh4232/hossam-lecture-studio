package kr.hossam.lecturestudio.android.engine.lesson

import java.io.IOException
import kotlin.math.floor

/** 강의 전체의 소리. 재생과 영상이 함께 씀 */
internal class LessonSound(
    private val opened: OpenedLesson,
) {
    /** 전체의 [from]번째 샘플부터 [to]를 채움. 왼쪽과 오른쪽을 번갈아 적고, 음성이 없는 곳은 비움 */
    suspend fun read(
        from: Long,
        to: ShortArray,
    ) {
        to.fill(0)
        val end = from + to.size / 2
        opened.times.scenes.forEachIndexed { i, timed ->
            val start = sampleAt(timed.voice)
            if (start >= end || start + timed.voiceMs * RATE / 1000 <= from) return@forEachIndexed
            val voice = opened.voice(i) ?: return@forEachIndexed
            val first = maxOf(from, start)
            val last = minOf(end, start + voice.frames)
            if (last > first) voice.read(first - start, (last - first).toInt(), to, (first - from).toInt())
        }
    }

    /** [t]ms에 보이는 장면의 다음 음성을 미리 풀어 둠 */
    suspend fun prepareAfter(t: Double) {
        val next = opened.times.sceneAt(t) + 1
        if (next < opened.times.scenes.size) {
            try {
                opened.voice(next)
            } catch (_: IOException) {
                // 그 장면이 되면 다시 읽어 보고 알림
            }
        }
    }

    companion object {
        fun sampleAt(ms: Double): Long = floor(ms * RATE / 1000 + 0.5).toLong()
    }
}
