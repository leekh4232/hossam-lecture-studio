package kr.hossam.lecturestudio.android.core.model.lesson

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.abs
import kotlin.math.floor

// 음성을 만들기 전의 강의인 초안(docs/DRAFT.md)과 거기서 잘못된 것(PC판 desktop/src/draft/draft.ts를 옮김).
// 음성의 길이를 글자로 어림한 lesson.json으로 바꿔, 강의와 같은 것은 강의의 검사와 셈을 그대로 씀

data class DraftSource(
    val id: String,
    val title: String,
    /** http나 https 주소. 없거나 잘못 적었으면 null */
    val url: String?,
    val read: String?,
)

/** 문장 하나. [from]과 [length]는 음성이 시작한 뒤로 언제부터 얼마 동안 읽을지(ms) */
data class DraftSentence(
    val say: String,
    val text: String,
    /** 근거의 id */
    val sources: List<String>,
    /** 확인이 필요한 까닭 */
    val unsure: String?,
    val from: Double,
    val length: Double,
)

class DraftScene(
    val id: String,
    val sentences: List<DraftSentence>,
    /** 답하지 않은 부탁 */
    val note: String?,
)

class LectureDraft(
    /** 보여 줄 문서. 적지 않았으면 null */
    val document: String?,
    val sources: List<DraftSource>,
    /** 파일에 적힌 장면과 차례가 같음 */
    val scenes: List<DraftScene>,
    /** 어림한 길이(ms) */
    val aboutMs: Double,
) {
    private val sentences get() = scenes.flatMap { it.sentences }

    /** 확인할 문장의 수 */
    val unsure get() = sentences.count { it.unsure != null }

    /** 근거 있는 문장의 수 */
    val cited get() = sentences.count { it.sources.isNotEmpty() }

    /** 답하지 않은 부탁의 수 */
    val notes get() = scenes.count { it.note != null }
}

/** [lesson]은 음성을 만들면 될 강의. 볼 장면이 없으면 null */
class DraftRead(
    val draft: LectureDraft,
    val lesson: Lesson?,
    val errors: List<Fault>,
    val warnings: List<Fault>,
)

/** 초안의 단계. [said]는 화면에 보이는 이름 */
enum class DraftStage(
    val said: String,
) {
    PLANNED("기획"),
    WRITING("대본 쓰는 중"),
    READABLE("확인할 수 있음"),
    APPROVED("승인됨"),
    VOICED("음성과 영상"),
    ;

    companion object {
        /** 파일과 승인 기록에서 읽음. 오류가 없어도 다 쓴 것인지는 알 수 없음 */
        fun of(
            draft: LectureDraft,
            errors: List<Fault>,
            approved: Boolean,
            voiced: Boolean,
        ): DraftStage =
            when {
                draft.scenes.isEmpty() -> PLANNED
                errors.isNotEmpty() || draft.scenes.any { it.note != null } -> WRITING
                !approved -> READABLE
                else -> if (voiced) VOICED else APPROVED
            }
    }
}

/** draft.json의 글을 읽음. [kindOf]는 문서의 이름으로 그 형식을 알려 줌. JSON이 아니면 던짐 */
fun parseDraft(
    text: String,
    kindOf: (String) -> LessonKind = { LessonKind.PAGES },
): DraftRead = DraftReader().read(jsonOf(text, LessonFiles.DRAFT), kindOf)

/** 문장 부호까지 센 글자 수. 공백은 뺌 */
internal fun lettersOf(text: String): Int = text.filterNot { it.isJsSpace() }.let { it.codePointCount(0, it.length) }

private fun spokenIn(text: String) = lettersOf(text) / PER_MINUTE * MINUTE

/** 화면에 보이는 길이: 「59초」, 「5분 3초」 */
fun minutesOf(ms: Double): String {
    val seconds = floor(ms / 1000 + 0.5).toLong()
    if (seconds < 60) return "${seconds}초"
    return "${seconds / 60}분" + if (seconds % 60 > 0) " ${seconds % 60}초" else ""
}

private class DraftReader {
    private val errors = mutableListOf<Fault>()
    private val warnings = mutableListOf<Fault>()
    private var scene: String? = null
    private val sources = mutableListOf<DraftSource>()
    private val scenes = mutableListOf<DraftScene>()

    private fun wrong(message: String) {
        errors += Fault(scene, message)
    }

    private fun warn(message: String) {
        warnings += Fault(scene, message)
    }

    private fun known(
        fields: JsonObject,
        names: Set<String>,
        where: String,
    ) = fields.keys.filter { it !in names }.forEach { warn("$where 모르는 필드 「$it」은 쓰지 않습니다") }

    fun read(
        value: JsonElement,
        kindOf: (String) -> LessonKind,
    ): DraftRead {
        if (value !is JsonObject) {
            wrong("draft.json이 { }로 된 자료가 아닙니다")
            return DraftRead(LectureDraft(null, sources, scenes, 0.0), null, errors, warnings)
        }
        if (value["format"]?.text() != FORMAT) wrong("format이 \"$FORMAT\"가 아닙니다")
        val minutes = minutesIn(value["about"] as? JsonObject ?: JsonObject(emptyMap()))
        readSources(value["sources"])
        val said = value["scenes"]
        val voiced = (said as? JsonArray).orEmpty().mapIndexed(::sceneOf)
        // 장면마다 모아 알릴 차례. 강의 전체의 것이 맨 앞
        val order = listOf(null) + scenes.map { it.id }
        scene = null

        val isEmpty = (said as? JsonArray)?.isEmpty() == true
        val lecture =
            (value - setOf("about", "sources", "format", "scenes")).toMutableMap().apply {
                put("format", JsonPrimitive(LessonFiles.FORMAT))
                if (said != null) put("scenes", JsonArray(voiced))
                // 아직 쓰지 않은 초안은 문서가 없어도 됨
                if (isEmpty) putIfAbsent("document", JsonPrimitive("-"))
            }
        val found = readLesson(JsonObject(lecture), kindOf)
        errors += found.errors.filterNot { isEmpty && it.message == NO_SCENES }
        warnings += found.warnings
        val about = found.lesson?.let(::aboutOf) ?: 0.0
        val wanted = (minutes ?: 0.0) * MINUTE
        if (found.lesson != null && wanted > 0 && abs(about - wanted) > wanted * OFF) {
            warn("어림한 길이(약 ${minutesOf(about)})가 바라는 길이(${minutesOf(wanted)})와 30% 넘게 다릅니다")
        }
        val place = { fault: Fault -> order.indexOf(fault.scene) }
        return DraftRead(
            LectureDraft(value["document"].filledText(), sources, scenes, about),
            found.lesson,
            errors.sortedBy(place),
            warnings.sortedBy(place),
        )
    }

    /** 바라는 길이(분). 없거나 잘못 적었으면 null */
    private fun minutesIn(about: JsonObject): Double? {
        if (about["topic"].filledText() == null) wrong("about.topic(주제)이 없습니다")
        known(about, ABOUT, "about의")
        for (name in listOf("audience", "request")) if (about[name]?.let { it.text() == null } == true) wrong("about의 ${name}는 글자여야 합니다")
        if (about["goals"]?.let { it.texts() == null } == true) wrong("about의 goals는 비지 않은 글의 목록이어야 합니다")
        val said = about["minutes"] ?: return null
        val minutes = said.numberOrNull()?.takeIf { it > 0 && it <= MOST_MINUTES }
        if (minutes == null) wrong("about의 minutes는 0보다 크고 $MOST_MINUTES 이하인 수여야 합니다")
        return minutes
    }

    private fun readSources(said: JsonElement?) {
        if (said != null && said !is JsonArray) wrong("sources는 목록이어야 합니다")
        (said as? JsonArray).orEmpty().forEachIndexed { i, each ->
            val where = "${i + 1}번째 근거"
            if (each !is JsonObject) return@forEachIndexed wrong("$where: { }로 적어야 합니다")
            known(each, SOURCE, "${where}의")
            val id = each["id"].filledText()
            if (id == null) {
                wrong("$where: id가 없습니다")
            } else if (sources.any { it.id == id }) {
                wrong("$where: 같은 id 「$id」의 근거가 또 있습니다")
            }
            val title = each["title"].filledText()
            if (title == null) wrong("$where: title(자료의 제목)이 없습니다")
            val url = each["url"]?.text()?.takeIf(::isWebAddress)
            if ("url" in each && url == null) wrong("$where: url은 http나 https로 시작하는 주소여야 합니다")
            val read = each["read"].filledText()
            if ("read" in each && read == null) wrong("$where: read는 \"2026-12-26\"처럼 적은 날이어야 합니다")
            if (id != null) sources += DraftSource(id, title.orEmpty(), url, read)
        }
    }

    /** 장면을 읽어 두고, 음성을 만들면 될 강의의 장면을 돌려줌 */
    private fun sceneOf(
        index: Int,
        each: JsonElement,
    ): JsonElement {
        val fields = each as? JsonObject
        val id = fields?.get("id").filledText() ?: "${index + 1}번째 장면"
        scene = id
        if (fields == null) {
            // 자리를 지켜야 다른 장면을 파일에서 찾을 수 있음
            scenes += DraftScene(id, emptyList(), null)
            return each
        }
        if ("duration_ms" in fields) warn("모르는 필드 「duration_ms」은 쓰지 않습니다")
        for (name in VOICED) if (name in fields) wrong("${name}은(는) 초안에 쓰지 않습니다. 대본은 say에 적으세요")
        val said = fields["note"]
        if (said != null && said.text() == null) wrong("note는 글자여야 합니다")
        val note = said.filledText()?.jsTrim()
        if (note != null) warn("답하지 않은 부탁이 있습니다: $note")
        val sentences = sentencesOf(fields["say"])
        scenes += DraftScene(id, sentences, note)
        val next = (fields - setOf("say", "note", "duration_ms") - VOICED).toMutableMap()
        val steps = fields["steps"] as? JsonArray
        // 멈춤 문제에서 쓰지 않는 판서는 강의의 검사가 알림
        if (steps != null && "quiz" !in fields) next["steps"] = JsonArray(steps.mapIndexed { n, it -> stepOf(it, n, sentences) })
        next["text"] = JsonPrimitive(sentences.joinToString(" ") { it.text })
        next["duration_ms"] = msOf(sentences.fold(0.0) { sum, it -> sum + it.length })
        return JsonObject(next)
    }

    private fun sentencesOf(say: JsonElement?): List<DraftSentence> {
        val all = (say as? JsonArray).orEmpty()
        if (all.isEmpty()) wrong("say(대본의 문장 목록)가 없거나 비었습니다")
        var from = 0.0
        return all.mapIndexed { n, each -> sentenceOf("${n + 1}번째 문장", each, from).also { from += it.length } }
    }

    private fun sentenceOf(
        where: String,
        each: JsonElement,
        from: Double,
    ): DraftSentence {
        val fields = each as? JsonObject ?: JsonObject(mapOf("say" to each))
        known(fields, SENTENCE, "${where}의")
        val said = fields["say"].filledText()?.jsTrim().orEmpty()
        if (said.isEmpty()) wrong("$where: say(읽을 말)가 없습니다")
        val text = fields["text"].filledText()?.jsTrim()
        if ("text" in fields && text == null) wrong("$where: text는 비지 않은 글이어야 합니다")
        val cited = fields["sources"]?.texts()
        if ("sources" in fields && cited == null) wrong("$where: sources는 근거 id의 목록이어야 합니다")
        val unsure = fields["unsure"].filledText()?.jsTrim()
        if ("unsure" in fields && unsure == null) wrong("$where: unsure는 자신 없는 까닭을 적은 글이어야 합니다")
        for (id in cited.orEmpty()) if (sources.none { it.id == id }) wrong("$where: 근거 「$id」이(가) sources에 없습니다")
        if (unsure != null) warn("${where}은 확인이 필요합니다: $unsure")
        val letters = lettersOf(said)
        if (letters > MOST_LETTERS) warn("${where}이 ${letters}자입니다. ${MOST_LETTERS}자 안쪽으로 나누세요")
        val unread = UNREAD.findAll(said).joinToString { it.value }
        if (unread.isNotEmpty()) warn("${where}의 읽을 말에 숫자나 영어가 있습니다: $unread. 소리 나는 대로 한글로 적으세요")
        return DraftSentence(said, text ?: said, cited.orEmpty(), unsure, from, spokenIn(said))
    }

    /** 시작할 말([on])의 때를 적은 판서. 잘못된 것도 번호로 알리므로 자리를 지킴 */
    private fun stepOf(
        step: JsonElement,
        n: Int,
        sentences: List<DraftSentence>,
    ): JsonElement {
        if (step !is JsonObject) return step
        val where = "${n + 1}번째 판서"
        if (step["do"]?.text() == Shape.INK.said) {
            wrong("$where: ink는 시각이 있어야 하므로 초안에서는 쓰지 못합니다")
            return JsonObject(mapOf("do" to JsonPrimitive(Step.ERASE)))
        }
        for (name in TIMED) if (name in step) wrong("$where: ${name}는 음성이 없는 초안에서는 쓰지 않습니다. 시작할 말을 on에 적으세요")
        val drawn = JsonObject(step - TIMED - "on")
        val on = step["on"] ?: return drawn
        val words = on.filledText()?.jsTrim()
        if (words == null) {
            wrong("$where: on은 판서를 시작할 말이어야 합니다")
            return drawn
        }
        return try {
            drawn.with("start_ms", msOf(saidAt(sentences, words)))
        } catch (e: LessonException) {
            wrong("$where: ${e.message}")
            drawn
        }
    }

    private companion object {
        const val FORMAT = "hossam-lecture-draft"
        val ABOUT = setOf("topic", "audience", "minutes", "goals", "request")
    }
}

internal val SOURCE = setOf("id", "title", "url", "read")
internal val SENTENCE = setOf("say", "text", "sources", "unsure")

/** 음성을 만든 뒤에만 장면에 있는 것 */
internal val VOICED = listOf("audio", "text", "captions", "audio_text")
private val TIMED = listOf("start_ms", "end_ms")
private val UNREAD = Regex("[0-9]+|[A-Za-z]+")

/** 목소리가 1분에 읽는 글자 */
private const val PER_MINUTE = 370.0
private const val MINUTE = 60_000.0
private const val MOST_LETTERS = 60
private const val MOST_MINUTES = 180

/** 바라는 길이와 이만큼까지는 달라도 됨 */
private const val OFF = 0.3

/** 비지 않은 글만 든 목록. 아니면 null */
private fun JsonElement.texts(): List<String>? = (this as? JsonArray)?.map { it.filledText() ?: return null }

/** [words]를 읽기 시작하는 때(음성이 시작한 뒤로 ms). 보일 글에서 먼저 찾고, 하나로 정해지지 않으면 까닭을 던짐 */
private fun saidAt(
    sentences: List<DraftSentence>,
    words: String,
): Double {
    val places = placesOf(sentences, words) { it.text }.ifEmpty { placesOf(sentences, words) { it.say } }
    if (places.isEmpty()) throw LessonException("on의 말 「$words」이(가) 대본의 한 문장 안에 없습니다")
    if (places.size > 1) throw LessonException("on의 말 「$words」이(가) 대본에 ${places.size}번 나옵니다. 한 번만 나오는 말로 적으세요")
    return places[0]
}

private fun placesOf(
    sentences: List<DraftSentence>,
    words: String,
    textOf: (DraftSentence) -> String,
): List<Double> =
    sentences.flatMap { sentence ->
        val all = textOf(sentence)
        generateSequence(all.indexOf(words)) { all.indexOf(words, it + 1) }
            .takeWhile { it >= 0 }
            .map { sentence.from + sentence.length * lettersOf(all.take(it)) / lettersOf(all) }
            .toList()
    }

/** 판서가 음성보다 길어지는 것은 세지 않은 길이 */
private fun aboutOf(lesson: Lesson): Double =
    lesson.scenes.fold(0.0) { sum, it -> sum + (it.leadMs + it.durationMs + (it.quiz?.run { thinkMs + answerMs } ?: 0.0) + it.tailMs) }

/** 함께 보이는 두 판서의 대상이 작은 쪽 넓이의 절반 넘게 겹치는 곳. 화살표는 대상을 가리키기만 하므로 뺌 */
fun overlapsOf(times: LessonTimes): List<Fault> =
    times.scenes.flatMap { timed ->
        val own = timed.ownMarks
        val marks = timed.marks.filter { it.shape != Shape.ARROW && it.boxes.isNotEmpty() }
        val nameOf = { mark: LessonMark -> if (mark in own) "${mark.at + 1}번째 판서" else "앞 장면에서 남긴 판서" }
        marks.flatMapIndexed { i, mark ->
            marks
                .drop(i + 1)
                // 앞 장면에서 남긴 둘은 그 장면에서 알렸음
                .filter { other -> (mark in own || other in own) && mark.begin < other.end && other.begin < mark.end && mark.covers(other) }
                .map { Fault(timed.scene.id, "${nameOf(mark)}와 ${nameOf(it)}의 대상이 겹칩니다") }
        }
    }

private fun LessonMark.covers(other: LessonMark): Boolean {
    val shared =
        boxes.flatMap { a ->
            other.boxes.map { b -> Box(maxOf(a.left, b.left), maxOf(a.top, b.top), minOf(a.right, b.right), minOf(a.bottom, b.bottom)) }
        }
    return areaOf(shared) > minOf(areaOf(boxes), areaOf(other.boxes)) / 2
}

private fun areaOf(boxes: List<Box>) = boxes.sumOf { maxOf(0.0, it.width) * maxOf(0.0, it.height) }
