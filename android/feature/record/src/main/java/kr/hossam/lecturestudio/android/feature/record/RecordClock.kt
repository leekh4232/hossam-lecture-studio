package kr.hossam.lecturestudio.android.feature.record

/** 영상의 시각. 일시 정지한 동안은 흐르지 않음. 모두 마이크로초이고, 받는 시각은 화면과 같은 단조 시계의 것 */
internal class RecordClock {
    private var startedAt = 0L

    // 끝난 일시 정지의 처음과 끝
    private val pauses = mutableListOf<Pair<Long, Long>>()
    private var pausedAt: Long? = null

    val paused get() = pausedAt != null

    fun start(now: Long) {
        startedAt = now
    }

    fun pause(now: Long) {
        if (pausedAt == null) pausedAt = now
    }

    fun resume(now: Long) {
        pausedAt?.let { pauses += it to now }
        pausedAt = null
    }

    /**
     * [at]이 영상의 몇 초인지. 시작하기 전은 0, 일시 정지한 동안은 멈춘 때.
     * 그동안 나온 화면을 버리면 그것을 바탕으로 만든 다음 화면이 깨지므로, 버리지 않게 가까운 시각을 돌려줌
     */
    fun timeOf(at: Long): Long {
        val until = pausedAt?.let { minOf(at, it) } ?: at
        val skipped = pauses.sumOf { (from, to) -> (minOf(until, to) - from).coerceAtLeast(0) }
        return (until - startedAt - skipped).coerceAtLeast(0)
    }
}
