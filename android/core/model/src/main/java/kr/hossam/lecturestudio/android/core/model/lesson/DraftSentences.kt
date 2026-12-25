package kr.hossam.lecturestudio.android.core.model.lesson

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// 대본 확인 화면(docs/DRAFT.md 「고침과 부탁」)이 draft.json의 문장을 고치는 법

private fun LessonDraft.say(scene: Int) = (scene(scene)["say"] as? JsonArray).orEmpty()

private fun LessonDraft.withSay(
    scene: Int,
    change: (MutableList<JsonElement>) -> Unit,
) = setField(scene, "say", JsonArray(say(scene).toMutableList().apply(change)))

/** 읽을 말만 적은 문장은 그대로 글 하나로 적음 */
private fun LessonDraft.setSentence(
    scene: Int,
    at: Int,
    change: (JsonObject) -> JsonObject,
): LessonDraft {
    val was = say(scene)[at]
    val next = change(was as? JsonObject ?: JsonObject(mapOf("say" to was)))
    return withSay(scene) { it[at] = if (was is JsonObject || "text" in next) next else next.getValue("say") }
}

fun LessonDraft.setSay(
    scene: Int,
    at: Int,
    say: String,
) = setSentence(scene, at) { it.with("say", JsonPrimitive(say)) }

/** 자막과 화면에 보일 글. 비우면 읽을 말과 같음 */
fun LessonDraft.setShown(
    scene: Int,
    at: Int,
    text: String,
) = setSentence(scene, at) { it.with("text", text.jsTrim().takeIf(String::isNotEmpty)?.let(::JsonPrimitive)) }

/** 확인이 필요하다는 표시를 없앰 */
fun LessonDraft.confirmSentence(
    scene: Int,
    at: Int,
) = setSentence(scene, at) { it.with("unsure", null) }

fun LessonDraft.addSentence(
    scene: Int,
    at: Int,
    say: String,
) = withSay(scene) { it.add(at, JsonPrimitive(say)) }

fun LessonDraft.removeSentence(
    scene: Int,
    at: Int,
) = withSay(scene) { it.removeAt(at) }

/** AI에게 남기는 부탁. 비우면 지움 */
fun LessonDraft.setNote(
    scene: Int,
    note: String,
) = setField(scene, "note", note.jsTrim().takeIf(String::isNotEmpty)?.let(::JsonPrimitive))
