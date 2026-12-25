package kr.hossam.lecturestudio.android.core.model.lesson

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// 장면 편집에서 사람이 놓은 자리를 판서의 대상으로 적음(docs/LESSON.md 「두 판의 저장 결과가 같도록 정한 것」)

private val PLACES = listOf("text", "nth", "picture", "area")

/**
 * [boxes](글이면 줄마다 하나)를 가리키는 대상. [snaps]이면 그 안의 글을 먼저 찾음. 앞의 대상 [before]의 모르는 필드는 남김.
 * 흐르는 문서에서 글도 그림도 없는 곳이면 null
 */
suspend fun PlaceFinder.targetAt(
    boxes: List<Box>,
    snaps: Boolean,
    before: JsonObject? = null,
): JsonObject? {
    val target = (if (snaps) textAt(boxes) else null) ?: areaAt(around(boxes), inPicture = flows || before?.contains("picture") == true)
    return target?.let { JsonObject(before.orEmpty().filterKeys { name -> name !in PLACES } + it) }
}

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

private suspend fun PlaceFinder.areaAt(
    box: Box,
    inPicture: Boolean,
): JsonObject? {
    if (inPicture) {
        val pictures = pictures().map { around(it.boxes) }
        val at = pictures.indexOfLast { box.middle in it }
        if (at >= 0) return JsonObject(mapOf("picture" to JsonPrimitive(at + 1), "area" to areaOf(box, pictures[at])))
    }
    val area: JsonArray = areaOf(box, whole)
    return if (flows) null else JsonObject(mapOf("area" to area))
}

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
