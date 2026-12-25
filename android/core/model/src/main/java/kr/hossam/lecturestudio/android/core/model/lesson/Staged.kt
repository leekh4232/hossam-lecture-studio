package kr.hossam.lecturestudio.android.core.model.lesson

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

// PDF가 아닌 문서의 화면 스크립트(stage.js)와 주고받는 말(PC판 desktop/src/lesson/stage.ts를 옮김)

/** 웹 화면에 시킬 일: [view]를 보이고 [seek]의 글과 그림이 어디 있는지 답함 */
class StageJob internal constructor(
    val view: LessonView,
    internal val seek: Set<JsonObject>,
) {
    /** [view]의 글 [needle]이나, null이면 그림을 찾는 일 */
    constructor(view: LessonView, needle: String?) : this(view, setOf(needle?.let(::textOf) ?: PICTURES))

    fun toJson(slides: Boolean): String =
        buildJsonObject {
            put("slides", slides)
            put("page", view.page)
            put("click", view.click)
            put("show", view.show ?: JsonNull)
            putJsonArray("seek") { seek.forEach(::add) }
        }.toString()

    /** 화면이 돌려준 답. 문서의 스크립트가 꾸몄을 수 있으므로 모양을 다시 봄. 보이지 못했으면 까닭을 던짐 */
    fun read(said: String): StagedView {
        val answer = answerOf(said)
        answer?.get("error")?.text()?.let { throw LessonException(it) }
        val box = answer?.get("box")?.box()?.takeIf { it.width >= 1 && it.height >= 1 }
        val unit = answer?.get("unit")?.numberOrNull()?.takeIf { it.isFinite() && it > 0 }
        val places = (answer?.get("places") as? JsonArray)?.map(::placesOf)
        if (box == null || unit == null || places?.size != seek.size) throw LessonException("화면의 답을 읽지 못했습니다")
        return StagedView(
            view,
            box,
            unit,
            (answer["shown"] as? JsonArray)?.let(::placesOf),
            seek.zip(places).toMap(),
            lostOf(answer["lost"]),
        )
    }
}

private fun answerOf(said: String): JsonObject? =
    try {
        Json.parseToJsonElement(said) as? JsonObject
    } catch (_: SerializationException) {
        null
    }

/** 앞의 답 뒤로 문서가 부르다 막힌 인터넷 주소. 화면을 보이지 못한 답에도 있음 */
fun blockedIn(said: String): List<String> = (answerOf(said)?.get("blocked") as? JsonArray).orEmpty().mapNotNull { it.text() }

/** 문서가 [name]으로 부르지만 읽지 못한 그림 */
data class LostPicture(
    val name: String,
    /** 지금 화면에 보이는 자리인지 */
    val seen: Boolean,
)

private fun lostOf(told: JsonElement?): List<LostPicture> =
    (told as? JsonArray).orEmpty().mapNotNull {
        val picture = it as? JsonObject
        LostPicture(picture?.get("name")?.text() ?: return@mapNotNull null, picture["seen"] == JsonPrimitive(true))
    }

/** 장면들이 보이는 곳마다 할 일 하나. 이어받은 판서도 그 장면에서 다시 찾음 */
fun jobsOf(scenes: List<TimedScene>): List<StageJob> =
    scenes
        .groupBy({ it.scene.view }, { it.marks })
        .map { (view, marks) ->
            val targets = marks.flatten().flatMap { listOfNotNull(it.step.target, it.step.from) }
            StageJob(view, targets.mapNotNullTo(LinkedHashSet(), ::soughtOf))
        }

private val PICTURES = JsonObject(emptyMap())

private fun textOf(needle: String) = JsonObject(mapOf("text" to JsonPrimitive(needle)))

/** 대상을 찾는 말. 화면의 한 부분만 가리키면 null */
private fun soughtOf(target: JsonObject): JsonObject? = target["text"]?.text()?.let(::textOf) ?: PICTURES.takeIf { "picture" in target }

/** 다 그린 화면. 자리는 문서의 왼쪽 위에서 잰 CSS px */
class StagedView internal constructor(
    private val view: LessonView,
    /** 웹 화면에서 문서(슬라이드나 화면 전체)가 차지한 자리(CSS px) */
    val box: Box,
    /** 문서 자신의 1px이 화면에서 차지하는 CSS px */
    val unit: Double,
    private val shown: List<FoundPlace>?,
    private val places: Map<JsonObject, List<FoundPlace>>,
    val lost: List<LostPicture>,
) : PlaceFinder {
    override val whole = Box(0.0, 0.0, box.width, box.height)
    override val flows get() = view.page == 0

    override suspend fun texts(needle: String) = places[textOf(needle)].orEmpty()

    override suspend fun pictures() = places[PICTURES].orEmpty()

    /** [job]이 묻는 것을 이미 모두 아는지 */
    fun answers(job: StageJob) = places.keys.containsAll(job.seek)

    /** 같은 화면에 따로 물은 [more]의 답까지 아는 것 */
    operator fun plus(more: StagedView) = StagedView(view, box, unit, shown, places + more.places, lost)

    /** 스크롤해 보일 대상을 찾지 못했으면 까닭을 던짐 */
    suspend fun requireShown() {
        val found = shown ?: return
        val finder =
            object : PlaceFinder by this {
                override suspend fun texts(needle: String) = found

                override suspend fun pictures() = found
            }
        try {
            finder.find(view.show ?: return)
        } catch (e: LessonException) {
            throw LessonException("show: ${e.message}")
        }
    }
}

/** 화면이 따로 답한 자리들 */
internal fun placesIn(said: String): List<FoundPlace> = answerOf(said)?.get("places")?.let(::placesOf).orEmpty()

private fun placesOf(told: JsonElement): List<FoundPlace> =
    (told as? JsonArray).orEmpty().mapNotNull {
        val place = it as? JsonObject
        val rects = (place?.get("rects") as? JsonArray)?.map { rect -> rect.numbers() ?: return@mapNotNull null }
        FoundPlace(place?.get("around")?.text().orEmpty(), rects?.map { (x0, y0, x1, y1) -> Box(x0, y0, x1, y1) } ?: return@mapNotNull null)
    }

/** 왼쪽, 위, 너비, 높이로 적힌 상자 */
private fun JsonElement.box(): Box? = numbers()?.let { (x, y, w, h) -> Box(x, y, x + w, y + h) }

private fun JsonElement.numbers(): List<Double>? =
    (this as? JsonArray)?.mapNotNull { it.numberOrNull()?.takeIf(Double::isFinite) }?.takeIf { it.size == 4 }
