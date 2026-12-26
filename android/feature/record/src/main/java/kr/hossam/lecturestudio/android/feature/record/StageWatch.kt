package kr.hossam.lecturestudio.android.feature.record

import kr.hossam.lecturestudio.android.core.model.IntRect

// 화면에서 문서만 골라 담는 셈. 시각은 모두 마이크로초

/** 화면에 문서만 있는지 봄. 다른 것이 덮거나 문서 자리가 바뀌면, 그것이 사라지는 움직임까지 끝날 [SETTLE] 뒤에 다시 참 */
internal class StageWatch {
    private var place: Any? = null
    private var clearAt = 0L

    /** [place]는 화면 크기와 문서 자리 */
    fun isClear(
        now: Long,
        covered: Boolean,
        place: Any,
    ): Boolean {
        val moved = this.place != null && this.place != place
        this.place = place
        if (covered || moved) clearAt = now + SETTLE
        return now >= clearAt
    }

    companion object {
        const val SETTLE = 1_000_000L
    }
}

/**
 * 담은 화면을 [DELAY]만큼 늦게 내보내는 줄. 회전이나 나가기는 화면에 먼저 나타난 뒤 앱에 알려지므로, 그사이에 담은 것을 [drop]으로 버림.
 * 화면은 번호 0부터 [SLOTS] 앞까지의 자리에 담음
 */
internal class FrameDelay {
    private val free = ArrayDeque((0 until SLOTS).toList())
    private val waiting = ArrayDeque<Pair<Int, Long>>()
    private var shown: Int? = null

    /** [now]의 화면을 담을 자리. 모두 차 있으면 null */
    fun add(now: Long): Int? = free.removeFirstOrNull()?.also { waiting += it to now }

    /** 아직 내보내지 않은 것을 모두 버림. 마지막으로 내보낸 화면은 남음 */
    fun drop() {
        free += waiting.map { it.first }
        waiting.clear()
    }

    /** 지금 내보낼 화면. 새것이 없으면 앞서 내보낸 것이고, 내보낸 적이 없으면 null */
    fun next(now: Long): Int? {
        while (waiting.isNotEmpty() && waiting.first().second <= now - DELAY) {
            shown?.let { free += it }
            shown = waiting.removeFirst().first
        }
        return shown
    }

    companion object {
        const val DELAY = 300_000L
        const val SLOTS = 13
    }
}

/**
 * [screen](가로, 세로) 크기의 화면 그림에서 [area]의 네 모서리. GL 띠 차례(왼쪽 아래, 오른쪽 아래, 왼쪽 위, 오른쪽 위)이고 세로는 아래가 0.
 * 늘려 그릴 때 옆의 점이 번져 들지 않게 반 점씩 안으로 들임
 */
internal fun cropCorners(
    area: IntRect,
    screen: Pair<Int, Int>,
): FloatArray {
    val (width, height) = screen
    val left = (area.left + 0.5f) / width
    val right = (area.right - 0.5f) / width
    val top = 1 - (area.top + 0.5f) / height
    val bottom = 1 - (area.bottom - 0.5f) / height
    return floatArrayOf(left, bottom, right, bottom, left, top, right, top)
}
