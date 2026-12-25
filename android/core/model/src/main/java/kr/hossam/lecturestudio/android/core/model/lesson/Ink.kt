package kr.hossam.lecturestudio.android.core.model.lesson

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

// 손으로 쓴 판서: 펜으로 쓴 획 하나를 쓴 속도 그대로 그림(docs/LESSON.md 「손으로 쓴 판서」)

/** 획의 점. 자리는 쪽의 크기를 1로 본 것이고 [ms]는 획이 시작한 뒤의 시각 */
data class InkPoint(
    val x: Double,
    val y: Double,
    val ms: Double,
) {
    val isInPage get() = x in 0.0..1.0 && y in 0.0..1.0
}

class InkStroke(
    val isMarker: Boolean,
    /** 100%로 볼 때의 화면 점 */
    val width: Double,
    val points: List<InkPoint>,
    /** 지운 때. 음성이 시작한 뒤로 */
    val endMs: Double?,
) {
    /** 시작한 지 [ms]가 지났을 때 [whole]인 쪽에 그려진 선. 점 사이는 시각의 비율만큼 이음. 아직 없으면 null */
    fun lineAt(
        whole: Box,
        unit: Double,
        ms: Double,
    ): PenLine? {
        val passed = points.takeWhile { it.ms <= ms }
        val last = passed.lastOrNull() ?: return null
        val next = points.getOrNull(passed.size)
        val spots = passed.mapTo(mutableListOf()) { Spot(whole.left + whole.width * it.x, whole.top + whole.height * it.y) }
        if (next != null && ms > last.ms) {
            val part = (ms - last.ms) / (next.ms - last.ms)
            val x = last.x + (next.x - last.x) * part
            val y = last.y + (next.y - last.y) * part
            spots += Spot(whole.left + whole.width * x, whole.top + whole.height * y)
        }
        return PenLine(spots, width * unit)
    }

    internal companion object {
        const val PEN = "pen"
        const val MARKER = "highlighter"
        const val WIDEST = 100.0
        private val PENS = listOf(PEN, MARKER)

        /** 시각과 색을 이미 본 동작 [fields]의 획. 잘못됐으면 까닭을 던짐 */
        fun of(fields: JsonObject): InkStroke {
            val pen = fields["pen"]?.text()
            if (pen !in PENS) throw LessonException("pen은 pen이나 highlighter여야 합니다")
            val width = fields["width"]?.numberOrNull()
            if (width == null || !(width > 0 && width <= WIDEST)) throw LessonException("width는 0보다 크고 100 이하인 수여야 합니다")
            val start = fields["start_ms"]!!.numberOrNull()!!
            val duration = fields["duration_ms"]!!.numberOrNull()!!
            val end = fields["end_ms"]?.let { it.numberOrNull() ?: Double.NaN }
            if (end != null && !(end.isFinite() && end > start && end >= start + duration)) {
                throw LessonException("end_ms는 start_ms보다 크고 start_ms + duration_ms보다 작지 않아야 합니다")
            }
            val points =
                (fields["points"] as? JsonArray)?.map(::pointOf)?.takeIf { it.isNotEmpty() && null !in it }?.filterNotNull()
                    ?: throw LessonException("points는 [가로, 세로, 밀리초]를 하나 이상 적은 목록이어야 합니다")
            val times = points.map { it.ms }
            if (times.first() < 0 || times.last() > duration || times.zipWithNext().any { (a, b) -> b < a }) {
                throw LessonException("points의 시각은 0 이상이고 줄지 않으며 duration_ms를 넘지 않아야 합니다")
            }
            if (points.none { it.isInPage }) throw LessonException("points가 모두 쪽 밖에 있습니다")
            return InkStroke(pen == MARKER, width, points, end)
        }

        private fun pointOf(said: JsonElement): InkPoint? {
            val numbers = (said as? JsonArray)?.map { it.numberOrNull()?.takeIf(Double::isFinite) ?: return null }
            if (numbers?.size != 3) return null
            return InkPoint(numbers[0], numbers[1], numbers[2])
        }
    }
}
