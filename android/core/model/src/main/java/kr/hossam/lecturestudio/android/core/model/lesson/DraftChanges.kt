package kr.hossam.lecturestudio.android.core.model.lesson

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

// 승인한 뒤에 초안에서 바뀐 것(docs/DRAFT.md 「승인」, PC판 desktop/src/draft/approval.ts를 옮김).
// 적은 모양이 아니라 뜻을 견주므로 필드의 차례, 모르는 필드, 부탁으로는 승인이 풀리지 않음

/** [whole]은 강의 전체에서 바뀐 것을 알리는 글, [scenes]는 바뀐 장면의 id */
class DraftChanges(
    val whole: List<String>,
    val scenes: Set<String>,
) {
    val none get() = whole.isEmpty() && scenes.isEmpty()
}

/** 승인한 초안의 글 [approved]와 지금 글 [now]의 다른 점. [sameFiles]는 문서와 옆 파일이 그대로인지 */
fun changesSince(
    approved: String,
    now: String,
    sameFiles: Boolean,
): DraftChanges {
    // 규칙이 더 느슨하던 앱에서 승인한 것도 읽음
    val was = Json.parseToJsonElement(approved.removePrefix("\uFEFF")).fields()
    val new = jsonOf(now, LessonFiles.DRAFT).fields()
    val before = scenesIn(was)
    val after = scenesIn(new)
    // 승인할 때는 id가 없거나 겹치는 장면이 있을 수 없음
    val ids = (new["scenes"] as? JsonArray).orEmpty().map { (it as? JsonObject)?.get("id").filledText() }
    val copied =
        ids
            .filterNotNull()
            .groupingBy { it }
            .eachCount()
            .filterValues { it > 1 }
            .keys
    val sameDocument = sameFiles && was["document"] == new["document"]
    val whole =
        listOfNotNull(
            "강의 제목이 바뀌었습니다".takeIf { was["title"] != new["title"] },
            "영상의 크기나 배경이 바뀌었습니다".takeIf { said(was["video"], LessonFields.VIDEO) != said(new["video"], LessonFields.VIDEO) },
            "문서나 그 옆의 파일이 바뀌었습니다".takeIf { !sameDocument },
            "id가 없는 장면이 있습니다".takeIf { null in ids },
        ) + (before.keys - after.keys).map { "장면 「$it」이(가) 없어졌습니다" } +
            copied.map { "id가 「$it」인 장면이 둘 이상입니다" }
    val changed = after.keys.filter { !sameDocument || before[it] != after[it] }
    // 사본이 있으면 어느 것이 있던 자리인지 모름
    return DraftChanges(whole, changed.toSet() + copied + movedOf(before.keys - copied, after.keys - copied))
}

private fun JsonElement?.fields() = this as? JsonObject ?: JsonObject(emptyMap())

private fun JsonElement?.objects() = (this as? JsonArray).orEmpty().filterIsInstance<JsonObject>()

/** [value]가 [names]의 필드로 말하는 것. [inner]의 필드는 그것으로 다시 씀 */
private fun said(
    value: JsonElement?,
    names: Set<String>,
    inner: Map<String, (JsonElement) -> String> = emptyMap(),
): String {
    if (value !is JsonObject) return value?.toJs().orEmpty()
    return names.filter { it in value }.joinToString(",", "{", "}") { name ->
        val each = value.getValue(name)
        "$name:${inner[name]?.invoke(each) ?: each.toJs()}"
    }
}

private fun each(
    value: JsonElement,
    of: (JsonElement) -> String,
) = if (value is JsonArray) value.joinToString(",", "[", "]", transform = of) else value.toJs()

/** 장면마다 말하는 것. 문장이 가리키는 근거의 내용까지 넣음 */
private fun scenesIn(draft: JsonObject): Map<String, String> {
    val sources = draft["sources"].objects()
    val aim = { value: JsonElement -> said(value, LessonFields.TARGET) }
    val cited = { id: JsonElement -> sources.find { it["id"] == id }?.let { said(it, SOURCE) } ?: id.toJs() }
    val sentence = { value: JsonElement ->
        val fields = value as? JsonObject ?: JsonObject(mapOf("say" to value))
        said(fields, SENTENCE, mapOf("sources" to { each(it, cited) }))
    }
    val step = { value: JsonElement -> said(value, LessonFields.STEP + "on", mapOf("target" to aim, "from" to aim)) }
    val inner =
        mapOf<String, (JsonElement) -> String>(
            "show" to aim,
            "quiz" to { said(it, LessonFields.QUIZ) },
            "steps" to { each(it, step) },
            "say" to { each(it, sentence) },
        )
    return draft["scenes"]
        .objects()
        .mapNotNull { scene -> scene["id"].filledText()?.let { it to said(scene, LessonFields.SCENE - VOICED + "say", inner) } }
        .toMap()
}

/** 두 차례에서 옮긴 것: 그것만 빼면 나머지의 차례가 같은 가장 적은 것 */
private fun movedOf(
    was: Set<String>,
    now: Set<String>,
): List<String> {
    val both = now.filter { it in was }
    val places = both.map { was.indexOf(it) }
    // 저마다에서 끝나는 가장 긴 오름차순의 길이와 그 앞의 것
    val lengths = mutableListOf<Int>()
    val before = mutableListOf<Int>()
    for (i in both.indices) {
        val best = (0 until i).filter { places[it] < places[i] }.maxByOrNull { lengths[it] }
        lengths += 1 + (best?.let { lengths[it] } ?: 0)
        before += best ?: -1
    }
    val longest = both.indices.maxByOrNull { lengths[it] } ?: -1
    val kept = generateSequence(longest) { before[it] }.takeWhile { it >= 0 }.toSet()
    return both.filterIndexed { i, _ -> i !in kept }
}
