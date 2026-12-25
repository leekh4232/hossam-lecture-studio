package kr.hossam.lecturestudio.android.core.model

import kotlin.math.hypot

/** 글자에 맞춰 칠한 형광펜의 한 줄. 글이 가는 방향으로 [start]에서 [end]까지가 윗변이고 [below]는 [start] 아래의 모서리. 기울어진 글이면 함께 기울어짐 */
data class MarkLine(
    val start: Pt,
    val end: Pt,
    val below: Pt,
) {
    internal val length = InkMath.distance(start, end)
    internal val height = InkMath.distance(start, below)

    /** [start]가 원점이고 글이 가는 방향이 x인 자리로 */
    internal fun local(p: Pt): Pt {
        val (x, y) = p.x - start.x to p.y - start.y
        return Pt(
            (x * (end.x - start.x) + y * (end.y - start.y)) / length,
            (x * (below.x - start.x) + y * (below.y - start.y)) / height,
        )
    }

    internal fun piece(range: ClosedFloatingPointRange<Float>): MarkLine {
        val from = InkMath.between(start, end, range.start / length)
        val to = InkMath.between(start, end, range.endInclusive / length)
        val under = Pt(below.x + from.x - start.x, below.y + from.y - start.y)
        return MarkLine(InkMath.rounded(from), InkMath.rounded(to), InkMath.rounded(under))
    }
}

object MarkMath {
    /**
     * 지우개가 [path]를 따라 [reach] 안을 지나간 뒤 남은 형광펜 줄. [part]면 닿은 글자만 빼고 줄을 나누며, 글자를 모르는 줄은 통째로 뺌.
     * 아니면 한 줄만 닿아도 모두 뺌. [letters]는 빈칸을 뺀 글자마다의 네 모서리. 하나도 닿지 않았으면 null
     */
    fun erase(
        lines: List<MarkLine>,
        letters: List<List<Pt>>,
        path: List<Pt>,
        reach: Float,
        part: Boolean,
    ): List<MarkLine>? {
        val dense = InkMath.densify(path, reach / 4)
        val left = lines.map { erase(it, letters, dense, reach) }
        return when {
            left.all { it == null } -> null
            part -> lines.zip(left).flatMap { (line, pieces) -> pieces ?: listOf(line) }
            else -> emptyList()
        }
    }

    /** [line]에서 남은 조각. 닿지 않았으면 null */
    private fun erase(
        line: MarkLine,
        letters: List<List<Pt>>,
        path: List<Pt>,
        reach: Float,
    ): List<MarkLine>? {
        if (line.length <= 0f || line.height <= 0f) return null
        val near = path.map(line::local).filter { it.isWithin(reach, FloatRect(0f, 0f, line.length, line.height)) }
        if (near.isEmpty()) return null
        val boxes =
            letters
                .map { InkMath.bounds(it.map(line::local)) }
                .filter { it.center.x in 0f..line.length && it.center.y in 0f..line.height }
                .sortedBy { it.left }
        if (boxes.isEmpty()) return emptyList()
        val touched = boxes.map { box -> near.any { it.isWithin(reach, box) } }
        if (touched.none { it }) return null
        val left = mutableListOf<MarkLine>()
        var run = mutableListOf<FloatRect>()
        for ((box, gone) in boxes.zip(touched) + (null to true)) {
            if (!gone && box != null) {
                run += box
                continue
            }
            if (run.isNotEmpty()) left += line.piece(run.first().left.coerceAtLeast(0f)..run.maxOf { it.right }.coerceAtMost(line.length))
            run = mutableListOf()
        }
        return left
    }

    private fun Pt.isWithin(
        reach: Float,
        box: FloatRect,
    ) = hypot(x - x.coerceIn(box.left, box.right), y - y.coerceIn(box.top, box.bottom)) <= reach
}
