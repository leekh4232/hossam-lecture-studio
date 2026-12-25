package kr.hossam.lecturestudio.android.core.model

import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

/** 만들 수 있는 노트. 이름은 설정과 임시 보관 기록에 남으므로 바꾸지 않음 */
enum class NoteKind {
    BLANK,
    LINED,
    GRID,
    DOTS,
    LEGAL,
    MONTH,
    WEEK,
    ;

    /** 날짜를 골라야 하는지 */
    val isPlanner get() = this == MONTH || this == WEEK
}

/** 노트 쪽의 크기(pt). 이름은 설정과 임시 보관 기록에 남으므로 바꾸지 않음 */
enum class NoteSize(
    internal val short: Float,
    internal val long: Float,
) {
    A4(595f, 842f),

    /** 16:9. 가로형은 1pt가 4K 영상에서 4점, 1080p에서 2점 */
    SCREEN(540f, 960f),
}

/** 노트를 고르는 창에서 날짜 말고 고르는 것. 다음에도 그대로 둠 */
@Serializable
data class NoteStyle(
    val kind: NoteKind = NoteKind.BLANK,
    /** 가로형 */
    val wide: Boolean = false,
    /** 플래너의 주가 월요일에 시작함. 거짓이면 일요일 */
    val mondayFirst: Boolean = false,
    val size: NoteSize = NoteSize.A4,
)

/** 노트 쪽 하나. [day]는 고른 날짜(1970-01-01부터 센 날)이고 플래너에서만 씀 */
@Serializable
data class NotePage(
    val style: NoteStyle,
    val day: Long,
) {
    val date: LocalDate get() = LocalDate.ofEpochDay(day)

    /** 플래너 쪽의 제목. 다른 노트는 null */
    val title: String?
        get() =
            when (style.kind) {
                NoteKind.MONTH -> monthTitle(date)
                NoteKind.WEEK -> weekTitle(firstOfWeek(date, style.mondayFirst))
                else -> null
            }

    /** 파일 이름에 붙일 날짜: 월간은 그 달, 주간은 주의 첫날, 다른 노트는 [today] */
    fun fileStamp(today: LocalDate): String =
        when (style.kind) {
            NoteKind.MONTH -> YearMonth.from(date).toString()
            NoteKind.WEEK -> firstOfWeek(date, style.mondayFirst).toString()
            else -> today.toString()
        }
}

/** [date]가 든 주의 첫날 */
internal fun firstOfWeek(
    date: LocalDate,
    mondayFirst: Boolean,
): LocalDate = date.with(TemporalAdjusters.previousOrSame(if (mondayFirst) DayOfWeek.MONDAY else DayOfWeek.SUNDAY))

/** [date]가 든 달을 보일 4~6주. 앞뒤 달의 날짜로 이레를 채움 */
internal fun weeksOfMonth(
    date: LocalDate,
    mondayFirst: Boolean,
): List<List<LocalDate>> {
    val last = date.with(TemporalAdjusters.lastDayOfMonth())
    return generateSequence(firstOfWeek(date.withDayOfMonth(1), mondayFirst)) { it.plusWeeks(1) }
        .takeWhile { it <= last }
        .map(::weekFrom)
        .toList()
}

internal fun weekFrom(first: LocalDate): List<LocalDate> = List(DAYS_IN_WEEK) { first.plusDays(it.toLong()) }

internal fun monthTitle(date: LocalDate): String = "${date.year}년 ${date.monthValue}월"

/** 끝 날짜에는 첫날과 달라진 것만 적음: 「2026년 12월 20일 ~ 26일」 */
internal fun weekTitle(first: LocalDate): String {
    val last = weekFrom(first).last()
    val end =
        when {
            last.year != first.year -> "${monthTitle(last)} ${last.dayOfMonth}일"
            last.month != first.month -> "${last.monthValue}월 ${last.dayOfMonth}일"
            else -> "${last.dayOfMonth}일"
        }
    return "${monthTitle(first)} ${first.dayOfMonth}일 ~ $end"
}

internal const val DAYS_IN_WEEK = 7
