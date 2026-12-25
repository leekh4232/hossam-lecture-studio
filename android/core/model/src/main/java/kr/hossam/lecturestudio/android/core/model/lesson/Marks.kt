package kr.hossam.lecturestudio.android.core.model.lesson

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

// 강의 판서의 모양(PC판 desktop/src/ink/marks.ts를 옮김). 손으로 그은 듯 조금 흔들리되, 같은 seed면 늘 똑같이 흔들림.
// PC판과 같은 선이 나와야 하므로 셈은 모두 Double이고 차례도 그대로 둠

data class Spot(
    val x: Double,
    val y: Double,
)

/** 쪽 위의 사각형(pt, 왼쪽 위 원점) */
data class Box(
    val left: Double,
    val top: Double,
    val right: Double,
    val bottom: Double,
) {
    val width get() = right - left
    val height get() = bottom - top
    internal val middle get() = Spot((left + right) / 2, (top + bottom) / 2)

    internal fun overlaps(other: Box) = right > other.left && bottom > other.top && left < other.right && top < other.bottom

    internal fun grown(by: Double) = Box(left - by, top - by, right + by, bottom + by)
}

enum class Shape { HIGHLIGHT, UNDERLINE, CIRCLE, BOX, ARROW, INK }

/** 펜의 선 하나와 그 굵기 */
data class PenLine(
    val points: List<Spot>,
    val width: Double,
)

/** 굽은 선을 나누는 수 */
private const val STEPS = 72

/** 곧은 선을 나누는 수 */
private const val STRAIGHT_STEPS = 24

/** 곧은 선에서 벗어나는 폭. 100%로 볼 때의 화면 점 */
private const val SWAY = 1.2

/** 100%로 볼 때 화면 점 하나의 pt */
const val PEN_UNIT = 1 / (96.0 / 72)

/** [boxes]를 모두 두른 사각형 */
fun around(boxes: List<Box>) = Box(boxes.minOf { it.left }, boxes.minOf { it.top }, boxes.maxOf { it.right }, boxes.maxOf { it.bottom })

/** [text]가 늘 똑같이 주는 0~1의 수(FNV-1a) */
internal fun seedOf(text: String): Double {
    var hash = 0x811c9dc5.toInt()
    for (c in text) hash = (hash xor c.code) * 0x01000193
    return hash.toUInt().toDouble() / 4294967296.0
}

private fun steps(count: Int) = List(count + 1) { it.toDouble() / count }

private fun straight(
    a: Spot,
    b: Spot,
    sway: Double,
    seed: Double,
): List<Spot> {
    val length = hypot(b.x - a.x, b.y - a.y).takeIf { it != 0.0 } ?: 1.0
    val nx = -(b.y - a.y) / length
    val ny = (b.x - a.x) / length
    return steps(STRAIGHT_STEPS).map { t ->
        val off = sway * sin(PI * t) * sin(2 * PI * (t + seed))
        Spot(a.x + (b.x - a.x) * t + nx * off, a.y + (b.y - a.y) * t + ny * off)
    }
}

/** [box]의 가운데에서 [to]로 가는 선이 상자를 나오는 자리 */
private fun edge(
    box: Box,
    to: Spot,
): Spot {
    val (cx, cy) = box.middle
    val dx = to.x - cx
    val dy = to.y - cy
    val out =
        minOf(
            if (dx != 0.0) box.width / 2 / abs(dx) else Double.POSITIVE_INFINITY,
            if (dy != 0.0) box.height / 2 / abs(dy) else Double.POSITIVE_INFINITY,
            1.0,
        )
    return Spot(cx + dx * out, cy + dy * out)
}

/** [box]를 왼쪽 위에서 시작해 한 바퀴 조금 넘게 두름. 타원보다 모서리에 가까움 */
private fun loop(
    box: Box,
    seed: Double,
): List<Spot> {
    val (cx, cy) = box.middle
    val rx = box.width / 2
    val ry = box.height / 2
    val bent = { v: Double -> sign(v) * abs(v).pow(0.72) }
    return steps(STEPS).map { t ->
        val angle = -2.3 + 2 * PI * 1.07 * t
        val reach = 1 + 0.02 * sin(2 * angle + 2 * PI * seed) + 0.03 * t
        Spot(cx + rx * reach * bent(cos(angle)), cy + ry * reach * bent(sin(angle)))
    }
}

private fun arrow(
    target: Box,
    from: Box?,
    unit: Double,
    seed: Double,
): List<List<Spot>> {
    val to = target.grown(4 * unit)
    // 시작할 곳이 없으면 왼쪽 아래에서, 왼쪽에 자리가 없으면 오른쪽 아래에서
    val side = if (to.left > 110 * unit) to.left - 90 * unit else to.right + 90 * unit
    val start = if (from != null) edge(from.grown(4 * unit), to.middle) else Spot(side, to.bottom + 50 * unit)
    val tip = edge(to, start)
    val dx = tip.x - start.x
    val dy = tip.y - start.y
    val length = hypot(dx, dy).takeIf { it != 0.0 } ?: 1.0
    val bend = 0.12 * if (seed < 0.5) -1 else 1
    val turn = Spot((start.x + tip.x) / 2 - dy * bend, (start.y + tip.y) / 2 + dx * bend)
    val shaft =
        steps(STEPS).map { t ->
            val a = (1 - t).pow(2)
            val b = 2 * t * (1 - t)
            val c = t.pow(2)
            Spot(a * start.x + b * turn.x + c * tip.x, a * start.y + b * turn.y + c * tip.y)
        }
    val back = atan2(turn.y - tip.y, turn.x - tip.x)
    val head = (length * 0.25).coerceIn(8 * unit, 18 * unit)
    val barb = { angle: Double -> Spot(tip.x + head * cos(back + angle), tip.y + head * sin(back + angle)) }
    return listOf(shaft, listOf(barb(0.5), tip, barb(-0.5)))
}

/** [boxes](글이면 줄마다 하나)에 그리는 [shape]의 선. 화살표는 [from]에서 시작함. [unit]은 100%로 볼 때 화면 점 하나의 크기 */
fun linesOf(
    shape: Shape,
    boxes: List<Box>,
    from: Box?,
    unit: Double,
    seed: Double,
): List<PenLine> {
    val box = around(boxes)
    val low = boxes.minOf { it.height }
    val width = (low * 0.1).coerceIn(2 * unit, 4 * unit)
    val sway = SWAY * unit
    return when (shape) {
        Shape.HIGHLIGHT ->
            boxes.map {
                val y = (it.top + it.bottom) / 2
                PenLine(listOf(Spot(it.left, y), Spot(it.right, y)), it.height)
            }
        Shape.UNDERLINE ->
            boxes.mapIndexed { i, it ->
                val y = it.bottom + unit
                PenLine(straight(Spot(it.left, y), Spot(it.right, y), sway, seed + i * 0.37), width)
            }
        Shape.CIRCLE -> listOf(PenLine(loop(box.grown((low * 0.35).coerceIn(5 * unit, 14 * unit)), seed), width))
        Shape.BOX -> {
            val (x0, y0, x1, y1) = box.grown((low * 0.2).coerceIn(4 * unit, 10 * unit))
            val corners = listOf(Spot(x0, y0), Spot(x1, y0), Spot(x1, y1), Spot(x0, y1), Spot(x0, y0 - width / 2))
            val sides = corners.zipWithNext().withIndex()
            listOf(PenLine(sides.flatMap { (i, side) -> straight(side.first, side.second, sway, seed + i * 0.37) }, width))
        }
        Shape.ARROW -> arrow(box, from, unit, seed).map { PenLine(it, width) }
        Shape.INK -> error("ink has its own points")
    }
}

private fun lengthOf(points: List<Spot>) = points.zipWithNext { a, b -> hypot(b.x - a.x, b.y - a.y) }.sum()

/** [lines]를 길이로 앞에서부터 [part](0~1)만큼. 펜이 긋는 동안의 모양 */
internal fun upTo(
    lines: List<PenLine>,
    part: Double,
): List<PenLine> {
    if (part >= 1) return lines
    var left = part * lines.sumOf { lengthOf(it.points) }
    val drawn = mutableListOf<PenLine>()
    for ((points, width) in lines) {
        if (left <= 0) break
        val kept = mutableListOf(points[0])
        for ((a, b) in points.zipWithNext()) {
            if (left <= 0) break
            val step = hypot(b.x - a.x, b.y - a.y)
            val t = if (step > left) left / step else 1.0
            kept += Spot(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)
            left -= step
        }
        drawn += PenLine(kept, width)
    }
    return drawn
}

/** 판서의 시간이 [t](0~1)만큼 지났을 때의 선. 펜을 대고 뗄 때 느림 */
fun linesAt(
    shape: Shape,
    boxes: List<Box>,
    from: Box?,
    unit: Double,
    seed: Double,
    t: Double,
): List<PenLine> = upTo(linesOf(shape, boxes, from, unit, seed), t * t * (3 - 2 * t))
