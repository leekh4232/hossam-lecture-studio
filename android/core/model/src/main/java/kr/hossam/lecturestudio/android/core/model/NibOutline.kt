package kr.hossam.lecturestudio.android.core.model

import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * 납작한 촉으로 [line]을 그은 자국의 윤곽. 다각형이 모두 화면에서 시계 방향으로 돌므로, 한 길에 담아
 * 감긴 수가 0이 아닌 곳(nonzero)을 채우면 겹친 곳에 구멍이 나지 않음. [width]는 pt
 */
fun PenLook.Nib.outline(
    line: List<Pt>,
    width: Float,
): List<List<Pt>> {
    // 같은 자리의 점은 마지막 것만 씀
    val points = line.filterIndexed { i, p -> i == line.lastIndex || p.x != line[i + 1].x || p.y != line[i + 1].y }
    val ways =
        points.zipWithNext { a, b ->
            val length = InkMath.distance(a, b)
            Pt((b.x - a.x) / length, (b.y - a.y) / length)
        }
    val shapes = mutableListOf(footprint(points.first(), width))
    var start = 0
    for (i in 1..points.lastIndex) {
        // 급하게 꺾인 곳에서 끊고 촉 자국으로 이음
        if (i < points.lastIndex && ways[i - 1].x * ways[i].x + ways[i - 1].y * ways[i].y > SHARP) continue
        shapes += ribbon(points, ways, start..i, width)
        shapes += footprint(points[i], width)
        start = i
    }
    return shapes
}

/** 완만하게 이어진 [run]의 띠. 꺾인 점에서는 두 방향의 가운데를 봄 */
private fun PenLook.Nib.ribbon(
    points: List<Pt>,
    ways: List<Pt>,
    run: IntRange,
    width: Float,
): List<Pt> {
    val right = mutableListOf<Pt>()
    val left = mutableListOf<Pt>()
    for (i in run) {
        val before = ways[if (i > run.first) i - 1 else i]
        val after = ways[if (i < run.last) i else i - 1]
        val p = points[i]
        // 가는 방향의 왼쪽을 볼 때 촉에서 가장 먼 곳
        val edge = edge(Pt(before.y + after.y, -before.x - after.x), half(width, p))
        left += Pt(p.x + edge.x, p.y + edge.y)
        right += Pt(p.x - edge.x, p.y - edge.y)
    }
    return left + right.asReversed()
}

/** 넓은 쪽 반지름이 [half]인 촉 가운데에서 [way] 쪽으로 가장 멀리 나간 곳 */
private fun PenLook.Nib.edge(
    way: Pt,
    half: Float,
): Pt {
    val (x, y) = toNib(way)
    val length = hypot(x, y * flat)
    return toPage(x / length * half, y * flat / length * half * flat)
}

/** 멈춘 촉의 자국 */
private fun PenLook.Nib.footprint(
    p: Pt,
    width: Float,
): List<Pt> {
    val half = half(width, p)
    return List(CORNERS) {
        val angle = 2 * Math.PI.toFloat() * it / CORNERS
        val edge = toPage(cos(angle) * half, sin(angle) * half * flat)
        Pt(p.x + edge.x, p.y + edge.y)
    }
}

/** 두 방향의 코사인이 이보다 작으면(약 50° 넘게 꺾이면) 급한 꺾임 */
private const val SHARP = 0.64f
private const val CORNERS = 16
