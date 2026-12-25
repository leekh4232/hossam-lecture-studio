package kr.hossam.lecturestudio.android.core.model

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.roundToInt

/** 노트 쪽에 그릴 것 하나. 길이는 pt, 원점은 왼쪽 위, 색은 0xRRGGBB */
sealed interface NoteMark {
    val color: Int

    data class Fill(
        val area: FloatRect,
        override val color: Int,
    ) : NoteMark

    data class Line(
        val from: Pt,
        val to: Pt,
        val width: Float,
        override val color: Int,
    ) : NoteMark

    data class Dot(
        val at: Pt,
        val radius: Float,
        override val color: Int,
    ) : NoteMark

    /** [at]은 글자 기준선의 왼쪽 끝. [centered]면 가운데 */
    data class Label(
        val text: String,
        val at: Pt,
        val size: Float,
        override val color: Int,
        val centered: Boolean = false,
    ) : NoteMark
}

/** 노트 쪽의 모양. PDF 쪽과 고르는 창의 작은 그림이 함께 씀. 뒤에 있는 것이 위에 그려지고, 맨 앞은 종이임 */
class NoteSheet(
    val size: PageSize,
    val marks: List<NoteMark>,
)

fun NotePage.draw(): NoteSheet {
    val sketch = Sketch(with(style.size) { if (style.wide) PageSize(long, short) else PageSize(short, long) })
    // 바탕을 칠하지 않은 쪽은 투명해, 흰 종이를 깔지 않는 앱에서 검게 보일 수 있음
    sketch.fill(sketch.size.height, if (style.kind == NoteKind.LEGAL) LEGAL_PAPER else WHITE)
    title?.let(sketch::title)
    when (style.kind) {
        NoteKind.BLANK -> Unit
        NoteKind.LINED -> sketch.lined()
        NoteKind.GRID -> sketch.grid()
        NoteKind.DOTS -> sketch.dots()
        NoteKind.LEGAL -> sketch.legal()
        NoteKind.MONTH -> sketch.month(date, style.mondayFirst)
        NoteKind.WEEK -> sketch.week(firstOfWeek(date, style.mondayFirst))
    }
    return NoteSheet(sketch.size, sketch.marks)
}

private class Sketch(
    val size: PageSize,
) {
    val marks = mutableListOf<NoteMark>()
    val wide = size.width > size.height

    /** 플래너에서 제목 아래의 자리 */
    val body = FloatRect(MARGIN, BODY_TOP, size.width - MARGIN, size.height - MARGIN)

    /** 쪽 위끝부터 [bottom]까지 채움 */
    fun fill(
        bottom: Float,
        color: Int,
    ) {
        marks += NoteMark.Fill(FloatRect(0f, 0f, size.width, bottom), color)
    }

    fun across(
        y: Float,
        left: Float,
        right: Float,
        color: Int,
        width: Float = THIN,
    ) {
        marks += NoteMark.Line(Pt(left, y), Pt(right, y), width, color)
    }

    fun down(
        x: Float,
        top: Float,
        bottom: Float,
        color: Int,
        width: Float = THIN,
    ) {
        marks += NoteMark.Line(Pt(x, top), Pt(x, bottom), width, color)
    }

    fun label(
        text: String,
        x: Float,
        y: Float,
        size: Float,
        color: Int,
        centered: Boolean = false,
    ) {
        marks += NoteMark.Label(text, Pt(x, y), size, color, centered)
    }

    /** [area]를 [LINE_GAP]에 가까운 간격으로 똑같이 나누는 쓰기 줄. 위끝과 아래끝은 조금 더 진하게 그음 */
    fun writingLines(area: FloatRect) {
        val count = (area.height / LINE_GAP).roundToInt()
        for (i in 1 until count) across(area.top + area.height * i / count, area.left, area.right, WRITING)
        across(area.top, area.left, area.right, FRAME)
        across(area.bottom, area.left, area.right, FRAME)
    }
}

/** [from]부터 [to]까지 [gap]마다의 자리. 남는 길이는 앞뒤로 똑같이 나눔 */
internal fun evenly(
    from: Float,
    to: Float,
    gap: Float,
): List<Float> {
    val count = ((to - from) / gap).toInt()
    val first = from + (to - from - count * gap) / 2
    return List(count + 1) { first + it * gap }
}

private fun Sketch.lined() {
    for (y in evenly(LINED_TOP, size.height - MARGIN, LINE_GAP)) across(y, MARGIN, size.width - MARGIN, RULE)
}

private fun Sketch.grid() {
    val xs = evenly(EDGE, size.width - EDGE, CELL)
    val ys = evenly(EDGE, size.height - EDGE, CELL)
    for (y in ys) across(y, xs.first(), xs.last(), GRID)
    for (x in xs) down(x, ys.first(), ys.last(), GRID)
}

private fun Sketch.dots() {
    val xs = evenly(EDGE, size.width - EDGE, CELL)
    for (y in evenly(EDGE, size.height - EDGE, CELL)) {
        for (x in xs) marks += NoteMark.Dot(Pt(x, y), DOT_RADIUS, DOT)
    }
}

private fun Sketch.legal() {
    fill(LEGAL_BAND, LEGAL_TOP)
    across(LEGAL_BAND, 0f, size.width, LEGAL_EDGE, width = 1f)
    for (y in evenly(LEGAL_BAND + LINE_GAP, size.height - EDGE, LINE_GAP)) across(y, 0f, size.width, LEGAL_RULE)
    for (x in listOf(LEGAL_MARGIN, LEGAL_MARGIN + 3f)) down(x, LEGAL_BAND, size.height, LEGAL_RED, width = 0.8f)
}

private fun Sketch.month(
    date: LocalDate,
    mondayFirst: Boolean,
) {
    // 메모는 가로형이면 오른쪽, 세로형이면 아래
    val table = if (wide) body.copy(right = body.right - MEMO_WIDTH - EDGE) else body.copy(bottom = body.bottom - MEMO_HEIGHT - EDGE)
    val memo = if (wide) body.copy(left = body.right - MEMO_WIDTH) else body.copy(top = body.bottom - MEMO_HEIGHT)
    val weeks = weeksOfMonth(date, mondayFirst)
    val top = table.top + WEEKDAY_HEIGHT
    val cellWidth = table.width / DAYS_IN_WEEK
    val cellHeight = (table.bottom - top) / weeks.size
    weeks.first().forEachIndexed { i, day ->
        label(day.weekday, table.left + cellWidth * (i + 0.5f), top - 6f, 10.5f, day.color(), centered = true)
    }
    weeks.forEachIndexed { row, week ->
        week.forEachIndexed { i, day ->
            val inMonth = YearMonth.from(day) == YearMonth.from(date)
            label("${day.dayOfMonth}", table.left + cellWidth * i + 5f, top + cellHeight * row + 14f, 11f, day.color(faint = !inMonth))
        }
    }
    for (row in 0..weeks.size) across(top + cellHeight * row, table.left, table.right, FRAME)
    for (i in 0..DAYS_IN_WEEK) down(table.left + cellWidth * i, top, table.bottom, FRAME)

    label(MEMO, memo.left, memo.top + 14f, 10.5f, TEXT)
    writingLines(memo.copy(top = memo.top + WEEKDAY_HEIGHT))
}

/** 이레와 메모의 여덟 칸을 2열로. 왼쪽 열을 위에서 아래로 먼저 채움 */
private fun Sketch.week(first: LocalDate) {
    val width = (body.width - COLUMN_GAP) / 2
    val height = (body.height - ROW_GAP * (WEEK_ROWS - 1)) / WEEK_ROWS
    (weekFrom(first) + null).forEachIndexed { i, day ->
        val left = body.left + (width + COLUMN_GAP) * (i / WEEK_ROWS)
        val top = body.top + (height + ROW_GAP) * (i % WEEK_ROWS)
        weekCell(day, FloatRect(left, top, left + width, top + height))
    }
}

/** 날짜 아래에 쓰기 줄을 둔 칸. 마지막 줄이 칸의 바닥. [day]가 null이면 메모 */
private fun Sketch.weekCell(
    day: LocalDate?,
    cell: FloatRect,
) {
    val baseline = cell.top + 17f
    if (day == null) {
        label(MEMO, cell.left, baseline, 12f, TEXT)
    } else {
        val date = "${day.monthValue}/${day.dayOfMonth}"
        label(date, cell.left, baseline, DATE_SIZE, day.color())
        label("${day.weekday}요일", cell.left + date.length * DATE_STEP, baseline, 10.5f, day.color())
    }
    writingLines(cell.copy(top = cell.top + DAY_HEAD))
}

private fun Sketch.title(text: String) = label(text, MARGIN, MARGIN + 20f, 22f, TITLE)

private val LocalDate.weekday get() = WEEKDAYS[dayOfWeek.value - 1].toString()

private fun LocalDate.color(faint: Boolean = false): Int =
    when (dayOfWeek) {
        DayOfWeek.SATURDAY -> if (faint) 0xC3D2E8 else 0x4F7CC0
        DayOfWeek.SUNDAY -> if (faint) 0xEFC6C6 else 0xCF5F62
        else -> if (faint) 0xC3CACF else TEXT
    }

private const val MM = 72f / 25.4f
private const val LINE_GAP = 8 * MM
private const val CELL = 5 * MM
private const val DOT_RADIUS = 0.75f
private const val THIN = 0.5f

/** 칸이 쪽 끝에 붙지 않게 두는 가장 좁은 여백 */
private const val EDGE = 5 * MM
private const val MARGIN = 12 * MM
private const val LINED_TOP = 25 * MM

private const val LEGAL_BAND = 20 * MM
private const val LEGAL_MARGIN = 28 * MM

private const val BODY_TOP = MARGIN + 38f
private const val MEMO_WIDTH = 130f
private const val MEMO_HEIGHT = 112f
private const val WEEKDAY_HEIGHT = 20f

/** 주간의 한 열에 두는 칸 */
private const val WEEK_ROWS = 4
private const val COLUMN_GAP = 8 * MM

/** [DAY_HEAD]와 함께, 남는 높이가 [LINE_GAP]에 가깝게 나뉘도록 고른 값. 16:9 가로형만 9mm로 조금 넓음 */
private const val ROW_GAP = 10f

/** 주간 칸에서 날짜 자리의 높이 */
private const val DAY_HEAD = 24f
private const val DATE_SIZE = 17f

/** 날짜의 글자마다 요일을 미는 길이. 나눔고딕 숫자의 너비(0.61em)보다 조금 넓음 */
private const val DATE_STEP = DATE_SIZE * 0.65f

private const val WHITE = 0xFFFFFF
private const val RULE = 0xB3C3D1
private const val GRID = 0xC9D4DC
private const val DOT = 0x87949E
private const val FRAME = 0xB5C0C8
private const val WRITING = 0xD3DCE2
private const val TITLE = 0x46525B
private const val TEXT = 0x5F6B74
private const val LEGAL_PAPER = 0xFFF9D6
private const val LEGAL_TOP = 0xF7E9A8
private const val LEGAL_EDGE = 0xD0B45E
private const val LEGAL_RULE = 0xA9C6E2
private const val LEGAL_RED = 0xE58F8F

private const val MEMO = "메모"

/** 월요일부터 */
private const val WEEKDAYS = "월화수목금토일"
