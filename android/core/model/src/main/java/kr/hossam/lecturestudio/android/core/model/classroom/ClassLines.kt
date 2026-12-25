package kr.hossam.lecturestudio.android.core.model.classroom

import kr.hossam.lecturestudio.android.core.model.lesson.Spot
import kotlin.math.abs
import kotlin.math.hypot

// 수업하는 동안 화면에 있는 선을 따라감(PC판 desktop/src/class/lines.ts를 옮김). 무엇을 했든 바뀐 뒤의 선을 알려 주면
// 앞과 달라진 것을 말함: 펜, 지우개, 되돌리기, 옮기기가 모두 같음

/** 문서가 가진 선. 단위는 문서의 것. 어느 펜인지 늘 알 수는 없음 */
data class ClassLine(
    val points: List<Spot>,
    val color: String,
    val width: Double,
    val isMarker: Boolean? = null,
)

/** 방금 쓴 선: 문서가 가진 모양 [line]과, 펜이 지나간 점 [raw]와 그 시각 [at] */
class DrawnLine(
    val line: ClassLine,
    val raw: List<Spot>,
    val at: List<Double>,
)

/** 말하는 선. 점마다 시각이 있음 */
class TimedLine(
    val id: Int,
    val page: Int,
    val line: ClassLine,
    val at: List<Double>,
) {
    val isMarker get() = line.isMarker == true
}

class ClassLines(
    /** 담지 않는 선(멈춘 동안 쓴 것)이면 거짓 */
    private val line: (TimedLine) -> Boolean,
    private val gone: (ids: List<Int>, at: Double) -> Unit,
) {
    /** 쪽에 있는 선. 말하지 않은 것은 [id]가 없음: 수업 전부터 문서에 있었거나 담지 않은 것 */
    private class Known(
        val line: ClassLine,
        val id: Int?,
    )

    private val pages = mutableMapOf<Int, List<Known>>()

    /** 쪽에 한 번이라도 있던 선 */
    private val known = mutableMapOf<Int, MutableList<Known>>()
    private val drawn = mutableListOf<DrawnLine>()
    private var last = 0

    /** [page]쪽에 수업 전부터 있는 것 */
    fun begin(
        page: Int,
        lines: List<ClassLine>,
    ) {
        val there = lines.map { Known(it, null) }
        pages[page] = there
        known[page] = there.toMutableList()
    }

    /** [page]쪽에 무엇이든 있었는지 */
    fun has(page: Int) = page in pages

    /** 선 하나를 썼음. 쪽은 다음에 바뀔 때 그것을 가짐 */
    fun wrote(line: DrawnLine) {
        drawn += line
    }

    /** 쪽에 남지 않는 선을 말하고 번호를 돌려줌. 담지 않으면 null */
    fun alone(
        page: Int,
        drawn: DrawnLine,
    ): Int? {
        val id = ++last
        return id.takeIf { line(TimedLine(id, page, drawn.line.copy(points = drawn.raw), drawn.at)) }
    }

    /** [at]부터 [page]쪽에 [lines]가 있음 */
    fun now(
        page: Int,
        lines: List<ClassLine>,
        at: Double,
    ) {
        val before = pages[page].orEmpty().toMutableList()
        val known = known.getOrPut(page) { mutableListOf() }
        val kept =
            lines.map { line ->
                before.indexOfFirst { isSame(it.line, line) }.takeIf { it >= 0 }?.let(before::removeAt)
            }
        // 남은 것은 사라진 것
        val ids = before.mapNotNull { it.id }
        if (ids.isNotEmpty()) gone(ids, at)
        pages[page] = lines.mapIndexed { i, line -> kept[i] ?: add(page, line, at, before, known) }
    }

    private fun add(
        page: Int,
        line: ClassLine,
        at: Double,
        went: List<Known>,
        known: MutableList<Known>,
    ): Known {
        val drawn = drawn.indexOfFirst { isSame(it.line, line) }.takeIf { it >= 0 }?.let(drawn::removeAt)
        val isMarker = drawn?.line?.isMarker ?: line.isMarker ?: known.find { isAlike(it.line, line) }?.line?.isMarker ?: false
        val shown = line.copy(isMarker = isMarker)
        var id = if (drawn == null && isUntold(line, went, known)) null else ++last
        if (id != null) {
            val times = drawn?.let { timesAlong(line.points, it.raw, it.at) } ?: line.points.map { at }
            if (!line(TimedLine(id, page, shown, times))) id = null
        }
        return Known(shown, id).also { known += it }
    }

    /** 방금 쓰지 않은 [line]이 말하지 않은 것이 돌아온 것이거나 그 일부가 남은 것인지 */
    private fun isUntold(
        line: ClassLine,
        went: List<Known>,
        known: List<Known>,
    ): Boolean {
        known.find { isSame(it.line, line) }?.let { return it.id == null }
        val from = went.find { lies(line.points.first(), it.line) } ?: went.find { isAlike(it.line, line) }
        return from != null && from.id == null
    }
}

/** 점이 이만큼 달라도 같은 것임. 파일에 적으면 수를 어림함 */
private const val SAME = 0.05

/** 선에서 남은 조각이 원래 선에 이만큼 가까움 */
private const val NEAR = 1.0

private fun apart(
    a: Spot,
    b: Spot,
) = hypot(a.x - b.x, a.y - b.y)

private fun isAlike(
    a: ClassLine,
    b: ClassLine,
) = a.color == b.color && abs(a.width - b.width) < SAME

private fun isSame(
    a: ClassLine,
    b: ClassLine,
) = isAlike(a, b) && a.points.size == b.points.size && a.points.indices.all { apart(a.points[it], b.points[it]) < SAME }

/** [point]가 [line] 위에 있는지 */
private fun lies(
    point: Spot,
    line: ClassLine,
): Boolean =
    line.points.indices.any { i ->
        val a = line.points[maxOf(0, i - 1)]
        val dx = line.points[i].x - a.x
        val dy = line.points[i].y - a.y
        val along =
            if (dx == 0.0 && dy == 0.0) 0.0 else (((point.x - a.x) * dx + (point.y - a.y) * dy) / (dx * dx + dy * dy)).coerceIn(0.0, 1.0)
        apart(point, Spot(a.x + along * dx, a.y + along * dy)) < NEAR
    }

/** 점마다 선의 처음부터 얼마나 갔는지. 0~1 */
private fun alongOf(points: List<Spot>): List<Double> {
    val lengths = points.zipWithNext(::apart).runningFold(0.0, Double::plus)
    val length = lengths.last()
    return lengths.map { if (length > 0) it / length else 0.0 }
}

/** 다듬은 선의 점마다 펜이 있던 시각: [raw]에서 같은 만큼 갔을 때 */
internal fun timesAlong(
    points: List<Spot>,
    raw: List<Spot>,
    at: List<Double>,
): List<Double> {
    val way = alongOf(raw)
    var i = 0
    return alongOf(points).mapIndexed { n, along ->
        if (n == points.lastIndex) return@mapIndexed at.last()
        while (i < way.lastIndex && way[i + 1] <= along) i++
        if (i == way.lastIndex) at[i] else at[i] + (at[i + 1] - at[i]) * (along - way[i]) / (way[i + 1] - way[i])
    }
}
