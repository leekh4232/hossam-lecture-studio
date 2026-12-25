package kr.hossam.lecturestudio.android.core.model.lesson

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// 장면 편집에서 사람이 놓은 자리를 판서의 대상으로 적음(docs/LESSON.md 「두 판의 저장 결과가 같도록 정한 것」)

private val PLACES = listOf("text", "nth", "picture", "area")

/**
 * [boxes](글이면 줄마다 하나)에 놓은 판서의 대상. 앞의 대상 [before]가 `area`나 그림이 아니면 그 안의 글을 먼저 찾음.
 * [free]면 글을 찾지 않고 놓은 자리를 그대로 적음. [before]의 모르는 필드는 남김. 흐르는 문서에서 글도 그림도 없는 곳이면 null
 */
suspend fun PlaceFinder.targetAt(
    boxes: List<Box>,
    before: JsonObject? = null,
    free: Boolean = false,
): JsonObject? {
    val pictured = before != null && "picture" in before
    val text = if (free || pictured || before != null && "area" in before) null else textAt(boxes)
    val target = text ?: pictureAt(around(boxes), pictured, whole = pictured && !free && "area" !in before!!) ?: areaAt(around(boxes))
    return target?.let { JsonObject(before.orEmpty().filterKeys { name -> name !in PLACES } + it) }
}

/** `area`나 그림을 가리키던 판서의 [boxes] 안에 있는 글. 없으면 null */
suspend fun PlaceFinder.textTargetAt(
    boxes: List<Box>,
    before: JsonObject,
): JsonObject? = textAt(boxes)?.let { JsonObject(before.filterKeys { name -> name !in PLACES } + it) }

/** 가운데가 [boxes] 안에 든 첫 낱말부터 마지막 낱말까지. 크기가 없는 상자는 그 자리에 있는 낱말 */
private suspend fun PlaceFinder.textAt(boxes: List<Box>): JsonObject? {
    val words = words()
    val isIn = { word: Glyph ->
        boxes.any { if (it.width > 0 && it.height > 0) word.box.middle in it else it.middle in word.box }
    }
    val first = words.indexOfFirst(isIn)
    if (first < 0) return null
    val text = words.subList(first, words.indexOfLast(isIn) + 1).joinToString(" ") { it.text }
    val places = texts(text)
    // 쪽이 보이는 글과 찾는 글이 다르면(붙여 쓴 글자 따위) 글로 적지 않음
    val at = places.indexOfFirst { place -> place.boxes.any { words[first].box.middle in it } }
    return when {
        at < 0 -> null
        places.size == 1 -> JsonObject(mapOf("text" to JsonPrimitive(text)))
        else -> JsonObject(mapOf("text" to JsonPrimitive(text), "nth" to JsonPrimitive(at + 1)))
    }
}

/** [box]의 가운데가 든 그림. 그림을 가리키던 판서([pictured])가 아니면 흐르는 문서에서만 봄. [whole]이면 그림 전체 */
private suspend fun PlaceFinder.pictureAt(
    box: Box,
    pictured: Boolean,
    whole: Boolean,
): JsonObject? {
    if (!pictured && !flows) return null
    val pictures = pictures().map { around(it.boxes) }
    val at = pictures.indexOfFirst { box.middle in it }
    if (at < 0) return null
    val picture = mapOf("picture" to JsonPrimitive(at + 1))
    return JsonObject(if (whole) picture else picture + ("area" to areaOf(box, pictures[at])))
}

private fun PlaceFinder.areaAt(box: Box) = if (flows) null else JsonObject(mapOf("area" to areaOf(box, whole)))

private operator fun Box.contains(spot: Spot) = spot.x in left..right && spot.y in top..bottom

/** 줄마다의 글자를 빈칸에서 끊은 낱말 */
fun wordsOf(lines: List<List<Glyph>>): List<Glyph> =
    lines.flatMap { line ->
        val words = mutableListOf<MutableList<Glyph>>()
        var fresh = true
        for (glyph in line) {
            if (glyph.text.all(Char::isJsSpace)) {
                fresh = true
                continue
            }
            if (fresh) words += mutableListOf<Glyph>()
            fresh = false
            words.last() += glyph
        }
        words.map { word -> Glyph(word.joinToString("") { it.text }, around(word.map { it.box })) }
    }

/** 화면 스크립트(words.js)가 돌려준 낱말. 문서의 스크립트가 꾸몄을 수 있으므로 모양을 다시 봄 */
fun wordsIn(said: String): List<Glyph> = placesIn(said).mapNotNull { place -> place.boxes.firstOrNull()?.let { Glyph(place.around, it) } }
