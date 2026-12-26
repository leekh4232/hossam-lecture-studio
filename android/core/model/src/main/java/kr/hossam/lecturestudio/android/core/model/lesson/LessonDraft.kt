package kr.hossam.lecturestudio.android.core.model.lesson

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.floor

// 장면 편집(docs/LESSON.md 「장면 편집」)이 lesson.json을 고치는 법. 고친 필드만 바꾸고 모르는 필드와 적힌 차례, 손대지 않은 수는 그대로 둠

/** 고치고 있는 강의 파일의 내용. 바꾸지 않고 고친 사본을 돌려주므로 되돌리기는 앞의 것을 쓰면 됨 */
class LessonDraft private constructor(
    private val root: JsonObject,
) {
    /** 저장할 글: 들여쓰기 2칸, 끝에 LF */
    val text by lazy { buildString { write(root, "") }.plus("\n") }

    private val scenes get() = root["scenes"] as JsonArray

    fun scene(at: Int) = scenes[at] as JsonObject

    /** 장면의 수 */
    val size get() = scenes.size

    /** 이름이 없거나 그 차례에 장면이 없으면 null */
    fun idOf(at: Int): JsonElement? = (scenes.getOrNull(at) as? JsonObject)?.get("id")

    /** [at]번째에 있던 [id] 장면이 지금 있는 차례. 없어졌으면 null */
    fun placeOf(
        id: JsonElement?,
        at: Int,
    ): Int? = at.takeIf { it < size && idOf(it) == id } ?: scenes.indices.find { idOf(it) == id }

    fun stepCount(at: Int) = steps(at).size

    private fun steps(at: Int) = (scene(at)["steps"] as? JsonArray).orEmpty()

    fun step(
        scene: Int,
        step: Int,
    ) = steps(scene)[step] as JsonObject

    private fun withScenes(next: List<JsonElement>) = LessonDraft(root.with("scenes", JsonArray(next)))

    private fun withScene(
        at: Int,
        change: (JsonObject) -> JsonObject,
    ) = withScenes(scenes.replaced(at, change(scene(at))))

    /** [name]을 [value]로. null이면 필드를 지움 */
    fun setField(
        scene: Int,
        name: String,
        value: JsonElement?,
    ) = withScene(scene) { it.with(name, value) }

    /** 음성이 있으면 고치기 전의 대본을 남겨, 음성을 다시 만들어야 하는 장면임을 알림 */
    fun setText(
        scene: Int,
        text: String,
    ): LessonDraft {
        val fields = scene(scene)
        val before = fields["text"]
        if (text == before?.text().orEmpty()) return this
        val next = fields.with("text", JsonPrimitive(text))
        val keeps = "audio" in fields && "audio_text" !in fields
        return withScene(scene) { if (keeps) next.with("audio_text", before ?: JsonPrimitive("")) else next }
    }

    fun setStep(
        scene: Int,
        step: Int,
        fields: JsonObject,
    ) = withScene(scene) { it.with("steps", JsonArray(steps(scene).replaced(step, fields))) }

    fun addStep(
        scene: Int,
        fields: JsonObject,
    ) = withScene(scene) { it.with("steps", JsonArray(steps(scene) + fields)) }

    /**
     * 판서를 지움. 그 판서를 지우던 `erase`의 `ids`에서도 이름을 빼고, 남는 이름이 없는 `erase`는 함께 지움.
     * 같은 이름을 따로 쓸 수 있으므로 판서가 이어지는 장면까지만 보고, 그 안에 같은 이름이 또 있으면 빼지 않음
     */
    fun removeStep(
        scene: Int,
        step: Int,
    ): LessonDraft {
        val id = step(scene, step)["id"]?.text()
        val removed = withScene(scene) { it.with("steps", JsonArray(steps(scene).filterIndexed { i, _ -> i != step })) }
        if (id == null) return removed
        val carried = (scene + 1 until scenes.size).takeWhile { scene(it)["keep_marks"] == JsonPrimitive(true) }
        val reach = listOf(scene) + carried
        if (reach.any { at -> removed.steps(at).any { (it as? JsonObject)?.get("id")?.text() == id } }) return removed
        return reach.fold(removed) { draft, at -> draft.withoutErasing(at, id) }
    }

    private fun withoutErasing(
        scene: Int,
        id: String,
    ): LessonDraft {
        val steps =
            steps(scene).mapNotNull { step ->
                val ids =
                    ((step as? JsonObject)?.get("ids") as? JsonArray)?.takeIf { all -> all.any { it.text() == id } }
                        ?: return@mapNotNull step
                val left = ids.filter { it.text() != id }
                if (left.isEmpty()) null else step.with("ids", JsonArray(left))
            }
        return if (steps == steps(scene)) this else withScene(scene) { it.with("steps", JsonArray(steps)) }
    }

    /** 마지막 남은 장면은 지우지 못함. [flows]는 흐르는 문서인지 */
    fun removeScene(
        at: Int,
        flows: Boolean,
    ): LessonDraft {
        check(scenes.size > 1) { "the last scene stays" }
        return withOrder(flows) { it.removeAt(at) }
    }

    fun moveScene(
        from: Int,
        to: Int,
        flows: Boolean,
    ) = withOrder(flows) { it.add(to, it.removeAt(from)) }

    /** 장면의 차례를 바꿈. 흐르는 문서에서 앞 장면의 자리를 이어받던 장면은 그 자리를 적어 그대로 보이게 함 */
    private fun withOrder(
        flows: Boolean,
        change: (MutableList<JsonElement>) -> Unit,
    ): LessonDraft {
        val all = (if (flows) withShows() else scenes).toMutableList()
        change(all)
        return withScenes(if (flows) withoutRepeatedShows(all) else all)
    }

    /** 장면마다 보이는 자리를 모두 적은 것. 앞 장면의 자리를 이어받던 장면은 [INHERITED]로 표시해 둠 */
    private fun withShows(): List<JsonElement> {
        var last: JsonElement? = null
        return scenes.map {
            val scene = it as JsonObject
            if ("quiz" in scene) return@map scene
            val own = scene["show"]
            last = own ?: last
            if (own != null || last == null) scene else scene.with("show", last).with(INHERITED, last)
        }
    }

    /** 이어받아도 같은 자리가 보이는 장면에서는 적어 둔 자리를 도로 지움 */
    private fun withoutRepeatedShows(scenes: List<JsonElement>): List<JsonElement> {
        var last: JsonElement? = null
        return scenes.map {
            val scene = it as JsonObject
            val same = INHERITED in scene && scene["show"] == last
            if ("quiz" !in scene) last = scene["show"] ?: last
            scene.with(INHERITED, null).let { clean -> if (same) clean.with("show", null) else clean }
        }
    }

    override fun equals(other: Any?) = other is LessonDraft && text == other.text

    override fun hashCode() = text.hashCode()

    companion object {
        /** 이어받은 자리를 적어 둔 장면의 표시. 돌려주기 전에 지움 */
        private const val INHERITED = " inherited"

        /** 검사에서 장면을 읽은 [text] */
        fun of(text: String) = LessonDraft(Json.parseToJsonElement(text.removePrefix("\uFEFF")) as JsonObject)
    }
}

/** 있던 필드는 제자리에서 바꾸고 없던 것은 맨 뒤에 더함. [value]가 null이면 지움 */
fun JsonObject.with(
    name: String,
    value: JsonElement?,
) = JsonObject(LinkedHashMap(this).apply { if (value == null) remove(name) else put(name, value) })

private fun List<JsonElement>.replaced(
    at: Int,
    by: JsonElement,
) = mapIndexed { i, it -> if (i == at) by else it }

private fun StringBuilder.write(
    value: JsonElement,
    indent: String,
) {
    val deeper = "$indent  "
    when {
        value is JsonObject && value.isNotEmpty() ->
            value.entries.joinTo(this, ",\n", "{\n", "\n$indent}") { (name, each) ->
                "$deeper${JsonPrimitive(name)}: ${buildString { write(each, deeper) }}"
            }
        value is JsonArray && value.isNotEmpty() ->
            value.joinTo(this, ",\n", "[\n", "\n$indent]") { deeper + buildString { write(it, deeper) } }
        // 수는 적힌 글 그대로임
        else -> append(value)
    }
}

// ---------- 앱이 적는 값 ----------

/** 시각은 정수 ms로 적음 */
fun msOf(ms: Double) = JsonPrimitive(floor(ms + 0.5).toLong())

/** 쪽에 견준 자리와 굵기는 소수 넷째 자리까지 적음 */
fun decimalOf(part: Double): JsonPrimitive {
    val rounded = floor(part * PLACES + 0.5) / PLACES
    return if (rounded % 1 == 0.0) JsonPrimitive(rounded.toLong()) else JsonPrimitive(jsNumber(rounded).toBigDecimal())
}

private const val PLACES = 10_000

/** [whole] 안의 [box]를 비율로 적은 자리. 밖으로 나간 만큼 안으로 옮김 */
fun areaOf(
    box: Box,
    whole: Box,
): JsonArray {
    val (left, width) = partOf(box.left - whole.left, box.width, whole.width)
    val (top, height) = partOf(box.top - whole.top, box.height, whole.height)
    return JsonArray(listOf(left, top, width, height).map(::decimalOf))
}

/** [whole] 가운데 [from]에서 시작하는 [size]의 자리와 크기를 0~1로 */
private fun partOf(
    from: Double,
    size: Double,
    whole: Double,
): Pair<Double, Double> {
    val part = (size / whole).coerceIn(LEAST_PART, 1.0)
    return (from / whole).coerceIn(0.0, 1 - part) to part
}

private const val LEAST_PART = 0.001

/** 획 [step]을 쪽에 견주어 [dx], [dy]만큼 옮김. 획이 쪽 안에 남는 만큼만 옮김 */
fun movedInk(
    step: JsonObject,
    dx: Double,
    dy: Double,
): JsonObject {
    val points = (step["points"] as JsonArray).map { it as JsonArray }
    val shift = { by: Double, at: Int ->
        val all = points.map { it[at].numberOrNull()!! }
        // 이미 쪽 밖에 있는 획은 더 나가지만 않게 함
        by.coerceIn(minOf(0.0, -all.min()), maxOf(0.0, 1 - all.max()))
    }
    val x = shift(dx, 0)
    val y = shift(dy, 1)
    val moved =
        points.map { point ->
            JsonArray(listOf(decimalOf(point[0].numberOrNull()!! + x), decimalOf(point[1].numberOrNull()!! + y)) + point.drop(2))
        }
    return step.with("points", JsonArray(moved))
}

/** 판서 [step]의 시작과 길이를 바꿈. 획이면 점의 시각을 길이에 맞추고, 지운 때가 획보다 앞서지 않게 함 */
fun timed(
    step: JsonObject,
    startMs: Double?,
    durationMs: Double?,
): JsonObject {
    var next = step
    if (startMs != null) next = next.with("start_ms", msOf(startMs))
    val before = step["duration_ms"]?.numberOrNull()
    if (durationMs != null) next = next.with("duration_ms", msOf(durationMs))
    if (step["do"]?.text() != Shape.INK.said) return next
    val duration = next["duration_ms"]!!.numberOrNull()!!
    if (durationMs != null && before != null && before > 0) {
        val points =
            (step["points"] as JsonArray).map { it as JsonArray }.map { point ->
                val ms = minOf(duration, floor(point[2].numberOrNull()!! * duration / before + 0.5))
                JsonArray(point.take(2) + msOf(ms))
            }
        next = next.with("points", JsonArray(points))
    }
    val end = next["end_ms"]?.numberOrNull() ?: return next
    // 길이가 0이어도 시작하자마자 사라질 수는 없음
    val least = next["start_ms"]!!.numberOrNull()!! + maxOf(1.0, duration)
    return if (end < least) next.with("end_ms", msOf(least)) else next
}
