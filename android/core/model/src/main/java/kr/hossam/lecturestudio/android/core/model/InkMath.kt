package kr.hossam.lecturestudio.android.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.round

/**
 * 쪽 좌표(pt, 왼쪽 위 원점)의 한 점. 어느 쪽인지는 쓰는 쪽이 앎. [pressure]는 누르는 힘(0~1), [tilt]는 펜을 눕힌 각도(0이 곧게 세운 것)이고,
 * 이 값을 쓰는 펜([PenLook])으로 그은 선에만 있음. 처음 값은 손가락처럼 잴 수 없을 때의 값
 */
@Serializable
data class Pt(
    val x: Float,
    val y: Float,
    @SerialName("p") val pressure: Float = PRESSURE,
    @SerialName("t") val tilt: Float = 0f,
) {
    companion object {
        const val PRESSURE = 0.5f
    }
}

/**
 * 펜 선 셈(원본 `shared/ink.ts`를 옮김). MuPDF는 점 사이를 곧은 선으로 이으므로 굽은 곳은 점이 많고 곧은 곳은 적은 선이 매끈함.
 * 자리는 모두 pt
 */
object InkMath {
    /**
     * 손으로 그은 선 다듬기: 앞서 남긴 점과 [gap]보다 가까운 점을 떨림으로 보고 버리고, 모서리를 두 번 깎고(Chaikin),
     * 선을 [gap]/8보다 덜 움직이는 점을 다시 버림. 양 끝은 그대로 둠
     */
    fun smooth(
        points: List<Pt>,
        gap: Float,
    ): List<Pt> {
        var line = thin(points, gap)
        repeat(2) { line = cutCorners(line) }
        return simplify(line, gap / 8).map(::rounded)
    }

    /** 앞서 남긴 점과 [gap]보다 가까운 점을 버림. 끝 점은 남김 */
    fun thin(
        points: List<Pt>,
        gap: Float,
    ): List<Pt> {
        if (points.size < 3) return points
        val kept = mutableListOf(points.first())
        for (i in 1 until points.lastIndex) if (distance(points[i], kept.last()) >= gap) kept += points[i]
        kept += points.last()
        return kept
    }

    /**
     * 지우개가 [path]를 따라 지나간 뒤 남은 선. 점의 반너비 [half]와 [reach]를 더한 안에 든 곳이 닿은 곳임. [part]면 닿은 부분만 빼고
     * 선을 나누고, 아니면 닿은 선을 통째로 뺌. 닿지 않은 선은 받은 것을 그대로 돌려줌. 하나도 닿지 않았으면 null
     */
    fun erase(
        lines: List<List<Pt>>,
        path: List<Pt>,
        reach: Float,
        part: Boolean,
        half: (Pt) -> Float = { 0f },
    ): List<List<Pt>>? {
        val touches = { p: Pt -> distanceTo(p, path) <= reach + half(p) }
        val box = bounds(path).grow(reach)
        var touched = false
        val left = mutableListOf<List<Pt>>()
        for (line in lines) {
            // 점 사이가 reach / 2를 넘지 않게 채워, 두 점 사이로 지우개가 빠져나가지 않게 함
            val near = line.isNotEmpty() && bounds(line).grow(line.maxOf(half)).overlaps(box)
            val dense = if (near) densify(line, reach / 2) else emptyList()
            if (dense.none(touches)) {
                left += line
                continue
            }
            touched = true
            if (!part) continue
            var run = mutableListOf<Pt>()
            for (p in dense + null) {
                if (p != null && !touches(p)) {
                    run += p
                    continue
                }
                // 점 하나짜리 조각은 티끌이라 함께 버림. 채워 넣은 점은 다시 뺌
                if (run.size > 1) left += simplify(run, 0.01f)
                run = mutableListOf()
            }
        }
        return if (touched) left else null
    }

    /** [p]에서 [line]까지의 거리. 점 하나짜리 선이면 그 점까지 */
    fun distanceTo(
        p: Pt,
        line: List<Pt>,
    ): Float {
        if (line.size == 1) return distance(p, line[0])
        var near = Float.POSITIVE_INFINITY
        for (i in 1 until line.size) near = minOf(near, toSegment(p, line[i - 1], line[i]))
        return near
    }

    /** 점들을 두른 사각형 */
    fun bounds(points: List<Pt>) = FloatRect(points.minOf { it.x }, points.minOf { it.y }, points.maxOf { it.x }, points.maxOf { it.y })

    private fun cutCorners(line: List<Pt>): List<Pt> {
        if (line.size < 3) return line
        val cut = mutableListOf(line.first())
        for (i in 1 until line.size) {
            cut += between(line[i - 1], line[i], 0.25f)
            cut += between(line[i - 1], line[i], 0.75f)
        }
        cut += line.last()
        return cut
    }

    /** Ramer–Douglas–Peucker: 선이 [tolerance] 안에 머무는 가장 적은 점. 누르는 힘과 기울기가 달라지는 점도 남김 */
    private fun simplify(
        line: List<Pt>,
        tolerance: Float,
    ): List<Pt> {
        if (line.size < 3) return line
        val keep = BooleanArray(line.size)
        keep[0] = true
        keep[line.lastIndex] = true
        val spans = ArrayDeque(listOf(0 to line.lastIndex))
        while (spans.isNotEmpty()) {
            val (first, last) = spans.removeLast()
            var far = 0f
            var at = -1
            for (i in first + 1 until last) {
                val d = offBy(line[i], line[first], line[last])
                if (d > far) {
                    far = d
                    at = i
                }
            }
            if (far > tolerance) {
                keep[at] = true
                spans += first to at
                spans += at to last
            }
        }
        return line.filterIndexed { i, _ -> keep[i] }
    }

    /** 점 사이가 [step]을 넘지 않게 채움 */
    internal fun densify(
        line: List<Pt>,
        step: Float,
    ): List<Pt> {
        val dense = mutableListOf(line.first())
        for (i in 1 until line.size) {
            val pieces = ceil(distance(line[i - 1], line[i]) / step).toInt()
            for (k in 1 until pieces) dense += between(line[i - 1], line[i], k.toFloat() / pieces)
            dense += line[i]
        }
        return dense
    }

    private fun toSegment(
        p: Pt,
        a: Pt,
        b: Pt,
    ) = distance(p, nearest(p, a, b))

    private fun offBy(
        p: Pt,
        a: Pt,
        b: Pt,
    ): Float {
        val on = nearest(p, a, b)
        return maxOf(distance(p, on), abs(p.pressure - on.pressure), abs(p.tilt - on.tilt) / 100)
    }

    /** [a]와 [b]를 이은 선에서 [p]에 가장 가까운 점 */
    private fun nearest(
        p: Pt,
        a: Pt,
        b: Pt,
    ): Pt {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val length = dx * dx + dy * dy
        val t = if (length > 0) (((p.x - a.x) * dx + (p.y - a.y) * dy) / length).coerceIn(0f, 1f) else 0f
        return between(a, b, t)
    }

    internal fun between(
        a: Pt,
        b: Pt,
        t: Float,
    ) = Pt(
        a.x + (b.x - a.x) * t,
        a.y + (b.y - a.y) * t,
        a.pressure + (b.pressure - a.pressure) * t,
        a.tilt + (b.tilt - a.tilt) * t,
    )

    internal fun distance(
        a: Pt,
        b: Pt,
    ) = hypot(b.x - a.x, b.y - a.y)

    /** 0.01pt보다 잘게 그리는 화면이나 인쇄기는 없고, 파일도 작아짐. 누르는 힘은 1%, 기울기는 1° 단위 */
    internal fun rounded(p: Pt) = Pt(hundredths(p.x), hundredths(p.y), hundredths(p.pressure), round(p.tilt))

    private fun hundredths(v: Float) = round(v * 100) / 100
}

/** 사각형의 가운데 */
val FloatRect.center get() = Pt((left + right) / 2, (top + bottom) / 2)

/** 두 사각형을 모두 두른 사각형 */
fun FloatRect.union(other: FloatRect) =
    FloatRect(minOf(left, other.left), minOf(top, other.top), maxOf(right, other.right), maxOf(bottom, other.bottom))

/** 네 변을 [by]만큼 바깥으로 */
fun FloatRect.grow(by: Float) = FloatRect(left - by, top - by, right + by, bottom + by)

fun FloatRect.contains(p: Pt) = p.x in left..right && p.y in top..bottom

private fun FloatRect.overlaps(other: FloatRect) = left <= other.right && other.left <= right && top <= other.bottom && other.top <= bottom
