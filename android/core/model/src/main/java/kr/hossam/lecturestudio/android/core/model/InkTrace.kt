package kr.hossam.lecturestudio.android.core.model

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sqrt

/**
 * 긋는 대로 다듬어 이어 가는 선. [InkMath.smooth]와 달리 한 번 낸 점을 바꾸지 않으므로, 긋는 동안 그린 것과 저장한 것이 같음.
 * 떨림을 줄이고, 앞서 남긴 점과 [gap]보다 가까운 점은 건너뛰고, 남긴 점의 가운데끼리 2차 곡선으로 이음. 자리는 pt
 */
class InkTrace(
    private val gap: Float,
) {
    private val made = mutableListOf<Pt>()

    /** 지금까지 낸 점 */
    val points: List<Pt> get() = made

    // 떨림을 줄인 펜 자리, 마지막으로 남긴 점, 펜이 실제로 있는 자리
    private var eased: Pt? = null
    private lateinit var corner: Pt
    private lateinit var tip: Pt
    private var strongest = 0f

    fun add(p: Pt) {
        tip = p
        strongest = maxOf(strongest, p.pressure)
        val from = eased
        if (from == null) {
            eased = p
            corner = p
            emit(p)
            return
        }
        val next = InkMath.between(from, p, FOLLOW)
        eased = next
        if (InkMath.distance(corner, next) < gap) return
        curve(InkMath.between(corner, next, 0.5f))
        corner = next
    }

    /** 펜을 뗀 자리까지 마저 이음. 닿는 순간의 힘은 약하므로, 움직이지 않은 점은 가장 셌던 힘으로 한 번 더 남김 */
    fun finish() {
        if (eased == null) return
        curve(tip)
        made.singleOrNull()?.let { made += InkMath.rounded(it.copy(pressure = strongest)) }
    }

    /** 마지막으로 낸 점에서 [to]까지, [corner] 쪽으로 휜 곡선 */
    private fun curve(to: Pt) {
        val from = made.last()
        val bend = maxOf(abs(from.x - 2 * corner.x + to.x), abs(from.y - 2 * corner.y + to.y)) / 4
        val pieces = ceil(sqrt(bend / FLAT)).toInt().coerceIn(1, MOST_PIECES)
        for (i in 1..pieces) {
            val t = i.toFloat() / pieces
            emit(InkMath.between(InkMath.between(from, corner, t), InkMath.between(corner, to, t), t))
        }
    }

    private fun emit(p: Pt) {
        val rounded = InkMath.rounded(p)
        if (made.lastOrNull()?.let { it.x == rounded.x && it.y == rounded.y } != true) made += rounded
    }

    private companion object {
        /** 새 자리를 따라가는 정도. 작을수록 매끈하지만 펜 끝에서 멀어짐 */
        const val FOLLOW = 0.6f

        /** 곡선이 곧은 선에서 이만큼(pt) 벗어나면 점을 더 냄 */
        const val FLAT = 0.05f
        const val MOST_PIECES = 8
    }
}
