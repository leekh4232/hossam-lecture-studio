package kr.hossam.lecturestudio.android.core.model.lesson

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// 판서 동작 하나: 무엇을 말할 수 있고, 얼마나 걸리고, 어디를 가리키는지(PC판 desktop/src/ink/steps.ts를 옮김)

/** 강의 파일이 잘못됨. [message]를 그대로 보여 줌 */
class LessonException(
    override val message: String,
) : Exception(message)

/** 판서 동작 하나. [shape]가 null이면 지우기 */
class Step internal constructor(
    val shape: Shape?,
    val id: String?,
    /** 파일에 적힌 그대로. 흔들림의 [seedOf]가 적힌 차례까지 봄 */
    internal val target: JsonObject?,
    internal val from: JsonObject?,
    val startMs: Double?,
    private val durationMs: Double?,
    private val said: String?,
    /** 지울 판서의 id. null이면 모두 */
    internal val ids: List<JsonElement>?,
    /** 손으로 쓴 획. [shape]가 [Shape.INK]일 때만 있음 */
    val ink: InkStroke? = null,
) {
    /** 음성보다 먼저, 장면이 시작할 때부터 있는 획인지 */
    internal val isThere get() = ink != null && startMs == 0.0 && durationMs == 0.0

    /** 0xRRGGBB */
    val color: Int get() = said?.drop(1)?.toInt(16) ?: if (shape == Shape.HIGHLIGHT) YELLOW else RED

    /** 그리는 데 걸리는 시간(ms). 적지 않은 형광펜과 밑줄은 글자 수에 맞춤 */
    val duration: Double
        get() {
            if (ink != null) return durationMs!!
            val takes = TAKES[shape ?: return 0.0]!!
            val letters = (target?.get("text") as? JsonPrimitive)?.takeIf { it.isString }?.content?.length ?: 0
            val along = (shape == Shape.HIGHLIGHT || shape == Shape.UNDERLINE) && letters > 0
            return durationMs ?: if (along) (letters * LETTER).coerceIn(400.0, 2500.0) else takes
        }

    /** 같은 동작이면 늘 같은 흔들림 */
    fun seed(page: Int): Double = seedOf("[\"${shape?.said ?: ERASE}\",$page,${target?.toJs() ?: "null"},${from?.toJs() ?: "null"}]")

    internal companion object {
        const val ERASE = "erase"

        /** 때를 적지 않은 두 동작 사이에 쉬는 시간(ms) */
        const val PAUSE = 300.0
        private const val LETTER = 45.0
        private const val YELLOW = 0xFFF200
        private const val RED = 0xFF3B30
        private val TAKES =
            mapOf(Shape.HIGHLIGHT to 800.0, Shape.UNDERLINE to 800.0, Shape.CIRCLE to 900.0, Shape.BOX to 1000.0, Shape.ARROW to 700.0)

        /** 동작의 필드를 읽음. 잘못됐으면 까닭을 던짐 */
        fun of(fields: JsonObject): Step {
            val act = (fields["do"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            val shape = Shape.entries.find { it.said == act }
            if (shape == null && act != ERASE) wrong("do는 ${Shape.entries.joinToString { it.said }}, erase 중 하나여야 합니다")
            for (name in listOf("start_ms", "duration_ms")) {
                if (fields[name]?.isTime() == false || (shape == Shape.INK && name !in fields)) wrong("${name}는 0 이상의 수(밀리초)여야 합니다")
            }
            if (fields["color"]?.isColor() == false || (shape == Shape.INK && "color" !in fields)) wrong("color는 \"#ff3b30\"처럼 적어야 합니다")
            if (fields["id"]?.let { it.text().isNullOrEmpty() } == true) wrong("id는 글자여야 합니다")
            if (fields["ids"]?.let { it !is JsonArray } == true) wrong("ids는 id의 목록이어야 합니다")
            val ink = if (shape == Shape.INK) InkStroke.of(fields) else null
            if (shape != null && ink == null && fields["target"] == null) wrong("target이 필요합니다")
            return Step(
                shape,
                fields["id"]?.text(),
                if (ink == null) fields["target"] as? JsonObject else null,
                if (ink == null) fields["from"] as? JsonObject else null,
                fields["start_ms"]?.numberOrNull(),
                fields["duration_ms"]?.numberOrNull(),
                fields["color"]?.text(),
                fields["ids"] as? JsonArray,
                ink,
            )
        }

        private fun wrong(message: String): Nothing = throw LessonException(message)
    }
}

/** 파일의 `do`에 적는 이름 */
val Shape.said get() = name.lowercase()

/** 글자로 적힌 값 */
internal fun JsonElement.text(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

internal fun JsonElement.isTime() = numberOrNull().let { it != null && it.isFinite() && it >= 0 }

internal fun JsonElement.isCount() = numberOrNull().isCount()

private fun Double?.isCount() = this != null && isFinite() && this >= 1 && this % 1 == 0.0

private val COLOR = Regex("#[0-9a-fA-F]{6}")

internal fun JsonElement.isColor() = text()?.matches(COLOR) == true

/** 쪽에 있는 글이나 그림 한 곳. [around]는 여럿일 때 가려 고르게 보여 주는 앞뒤 글 */
class FoundPlace(
    val around: String,
    val boxes: List<Box>,
)

/** 한 쪽에서 글과 그림을 찾는 곳 */
interface PlaceFinder {
    suspend fun texts(needle: String): List<FoundPlace>

    suspend fun pictures(): List<FoundPlace>

    /** 보이는 낱말을 읽는 차례로 모두. 장면 편집에서 놓은 자리의 글을 정할 때만 씀 */
    suspend fun words(): List<Glyph> = emptyList()

    /** 쪽이나 화면 전체 */
    val whole: Box

    /** 폭에 따라 글이 다시 흐르는 문서인지. 전체에 견준 자리(`area`만)로는 가리키지 못함 */
    val flows: Boolean get() = false
}

private const val MOST_LISTED = 10

/** 찾은 것 가운데 [nth]번째. 여럿인데 정하지 않았으면 짐작하지 않고 던짐 */
private fun pick(
    places: List<FoundPlace>,
    nth: JsonElement?,
    what: String,
    field: String,
): List<Box> {
    if (places.isEmpty()) {
        throw LessonException("$what: 찾지 못했습니다. 화면에 보이는 글 그대로인지(md 기호는 빼고), 쪽이 맞는지, 클릭해야 나타나는 부분인지 확인하세요")
    }
    val at = if (nth == null || nth == JsonNull) (if (places.size == 1) 1.0 else 0.0) else nth.numberOrNull()
    if (at.isCount() && at!! <= places.size) return places[at.toInt() - 1].boxes
    val listed = places.take(MOST_LISTED).mapIndexed { i, it -> "${i + 1}) ${it.around}" }.toMutableList()
    if (places.size > MOST_LISTED) listed += "… 모두 ${places.size}곳"
    throw LessonException("$what: ${places.size}곳에 있습니다. ${field}에 몇 번째인지 1부터 적으세요\n${listed.joinToString("\n")}")
}

/** [target]이 가리키는 자리. 찾지 못하면 까닭을 던짐 */
internal suspend fun PlaceFinder.find(target: JsonObject): List<Box> {
    val said = target["area"]
    val area = said?.let { areaOf(it) ?: throw LessonException("area는 [왼쪽, 위, 너비, 높이]를 0에서 1 사이 비율로 적어야 합니다") }
    val picture = target["picture"]
    target["text"]?.let {
        val text = it.text()
        if (text == null || text.jsTrim().isEmpty()) throw LessonException("text가 비었습니다")
        if (picture != null || area != null) throw LessonException("text는 picture나 area와 함께 쓰지 않습니다")
        return pick(texts(text), target["nth"], "글 「$text」", "nth")
    }
    val held = if (picture != null) pick(pictures(), picture, "그림", "picture") else listOf(whole)
    if (area == null) return if (picture != null) held else throw LessonException("target에 text, picture, area 가운데 하나가 필요합니다")
    if (picture == null && flows) {
        throw LessonException(
            "이 형식은 창 폭에 따라 글이 다시 흘러 area만으로는 자리가 맞지 않습니다. text로 가리키거나, 그림이면 picture와 area를 함께 적으세요",
        )
    }
    val box = held[0]
    val (x, y, w, h) = area
    val left = box.left + box.width * x
    val top = box.top + box.height * y
    return listOf(Box(left, top, left + box.width * w, top + box.height * h))
}

/** 전체에 견준 자리(왼쪽, 위, 너비, 높이). 반올림으로 조금 넘는 것은 봐줌 */
private fun areaOf(said: JsonElement): List<Double>? {
    val area = (said as? JsonArray)?.map { it.numberOrNull()?.takeIf(Double::isFinite) ?: return null } ?: return null
    if (area.size != 4) return null
    val (x, y, w, h) = area
    return area.takeIf { x >= 0 && y >= 0 && w > 0 && h > 0 && x + w <= 1.001 && y + h <= 1.001 }
}
