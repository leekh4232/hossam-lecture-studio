package kr.hossam.lecturestudio.android.core.model.classroom

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kr.hossam.lecturestudio.android.core.model.lesson.InkPoint
import kr.hossam.lecturestudio.android.core.model.lesson.InkStroke
import kr.hossam.lecturestudio.android.core.model.lesson.LessonFiles

// 들은 것에서 강의를 만듦(PC판 desktop/src/class/score.ts를 옮김)

/** 장면의 음성: 수업 녹음의 [from]ms부터 [to]ms까지 */
data class ClassCut(
    val file: String,
    val from: Long,
    val to: Long,
)

/** 수업의 lesson.json과, 장면의 음성이 녹음의 어디인지 */
class ClassLesson internal constructor(
    val cuts: List<ClassCut>,
    private val head: ClassHead,
    private val scenes: List<Visit>,
    private val strokes: List<Stroke>,
) {
    /** lesson.json을 [out]에 씀. 같은 쪽을 다시 볼 때마다 획이 되풀이되어 아주 길 수 있으므로 획 하나씩 씀 */
    fun writeTo(out: Appendable) {
        val said =
            buildJsonObject {
                put("format", LessonFiles.FORMAT)
                put("version", 1)
                put("title", head.title)
                put("document", head.document)
            }
        out.append(said.open()).append(",\"scenes\":[")
        scenes.forEachIndexed { i, scene ->
            out.append(if (i == 0) "\n" else ",\n").append(jsonOf(scene, i).open())
            val steps = stepsOf(scene, strokes)
            steps.forEachIndexed { n, step ->
                out.append(if (n == 0) ",\"steps\":[\n" else ",\n").append(jsonOf(step, scene).toString())
            }
            out.append(if (steps.isEmpty()) "}" else "]}")
        }
        out.append("\n]}\n")
    }

    /** 뒤에 필드를 이어 쓰게 닫지 않은 글 */
    private fun JsonObject.open() = toString().dropLast(1)
}

/** 이보다 짧게 머문 쪽은 장면이 되지 않음(ms) */
private const val SHORTEST = 500

internal data class Visit(
    val from: Long,
    val to: Long,
    val page: Int,
    val click: Int,
) {
    fun isWhere(other: Visit) = page == other.page && click == other.click
}

internal class Stroke(
    val from: Long,
    val to: Long,
    val gone: Long?,
    val note: ClassNote.Written,
    val points: List<InkPoint>,
)

/** [total]ms인 수업의 강의. 보인 쪽이 없으면 null */
fun classLessonOf(
    head: ClassHead,
    notes: List<ClassNote>,
    total: Long,
): ClassLesson? {
    val visits = visitsOf(notes, total)
    if (visits.isEmpty()) return null
    val strokes = strokesOf(notes, visits, total)
    val scenes = scenesOf(visits)
    val cuts = scenes.mapIndexed { i, scene -> ClassCut(voiceOf(i), scene.from, scene.to) }
    return ClassLesson(cuts, head, scenes, strokes)
}

private fun nameOf(i: Int) = "s${(i + 1).toString().padStart(3, '0')}"

private fun voiceOf(i: Int) = "audio/${nameOf(i)}.wav"

/** 차례로 보인 쪽들. 바뀌었을 때만 넣음 */
private fun visitsOf(
    notes: List<ClassNote>,
    total: Long,
): List<Visit> {
    val visits = mutableListOf<Visit>()
    for (place in notes.filterIsInstance<ClassNote.Place>().sortedBy { it.t }) {
        val from = if (visits.isEmpty()) 0 else minOf(Math.round(place.t), total)
        val visit = Visit(from, total, place.page, place.click)
        val last = visits.lastOrNull()
        if (last?.isWhere(visit) == true) continue
        if (last != null) visits[visits.lastIndex] = last.copy(to = from)
        visits += visit
    }
    return visits
}

/** [visits]의 장면들. 스친 쪽의 소리는 다음 장면 앞에, 마지막이면 앞 장면 뒤에 붙음 */
private fun scenesOf(visits: List<Visit>): List<Visit> {
    val scenes = mutableListOf<Visit>()
    var from = 0L
    for (visit in visits) {
        if (visit.to - visit.from < SHORTEST) continue
        val last = scenes.lastOrNull()
        // 다른 쪽을 스치고 돌아왔음
        if (last?.isWhere(visit) == true) scenes[scenes.lastIndex] = last.copy(to = visit.to) else scenes += visit.copy(from = from)
        from = visit.to
    }
    if (scenes.isEmpty()) return listOf(visits.last().copy(from = 0))
    scenes[scenes.lastIndex] = scenes.last().copy(to = visits.last().to)
    return scenes
}

private fun strokesOf(
    notes: List<ClassNote>,
    visits: List<Visit>,
    total: Long,
): List<Stroke> {
    val gone = notes.filterIsInstance<ClassNote.Gone>().flatMap { note -> note.inks.map { it to Math.round(note.t) } }.toMap()
    return notes.filterIsInstance<ClassNote.Written>().sortedBy { it.t }.mapNotNull { note ->
        val from = Math.round(note.t)
        // 긋는 동안 쪽이 바뀌면 거기서 끝남
        val until = visits.find { it.to > from }?.to ?: total
        val kept = note.points.filter { from + it.ms <= until }
        if (kept.none { it.isInPage }) return@mapNotNull null
        Stroke(from, from + kept.last().ms.toLong(), gone[note.ink], note, kept)
    }
}

/** [scene] 동안 그 쪽에 있던 획 */
private fun stepsOf(
    scene: Visit,
    strokes: List<Stroke>,
) = strokes.filter { it.note.page == scene.page && it.from < scene.to && (it.gone == null || it.gone > scene.from) }

/** 획을 뺀 장면 */
private fun jsonOf(
    scene: Visit,
    i: Int,
) = buildJsonObject {
    put("id", nameOf(i))
    put("page", scene.page)
    if (scene.click > 0) put("click", scene.click)
    put("audio", voiceOf(i))
    put("lead_ms", 0)
    put("tail_ms", 0)
}

private fun jsonOf(
    stroke: Stroke,
    scene: Visit,
): JsonObject {
    // 장면이 시작할 때 이미 있던 획인지
    val isThere = stroke.from < scene.from
    val start = if (isThere) 0 else stroke.from - scene.from
    val duration = if (isThere) 0 else stroke.to - stroke.from
    return buildJsonObject {
        put("do", "ink")
        put("pen", penOf(stroke.note.isMarker))
        put("color", stroke.note.color)
        put("width", numberOf(minOf(stroke.note.width, InkStroke.WIDEST)))
        put("start_ms", start)
        put("duration_ms", duration)
        if (stroke.gone != null && stroke.gone < scene.to) put("end_ms", maxOf(stroke.gone - scene.from, start + duration, start + 1))
        put("points", jsonOf(if (isThere) stroke.points.map { it.copy(ms = 0.0) } else stroke.points))
    }
}
