package kr.hossam.lecturestudio.android.core.model.lesson

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kr.hossam.lecturestudio.android.core.model.lesson.LessonFields.INK
import kr.hossam.lecturestudio.android.core.model.lesson.LessonFields.QUIZ
import kr.hossam.lecturestudio.android.core.model.lesson.LessonFields.SCENE
import kr.hossam.lecturestudio.android.core.model.lesson.LessonFields.STEP
import kr.hossam.lecturestudio.android.core.model.lesson.LessonFields.TARGET
import kr.hossam.lecturestudio.android.core.model.lesson.LessonFields.VIDEO

// 강의 파일(docs/LESSON.md)의 lesson.json이 말하는 것과 거기서 잘못된 것(PC판 desktop/src/lesson/lesson.ts를 옮김)

/** 잘못된 것 하나와 그것이 있는 장면(id나 차례) */
data class Fault(
    val scene: String?,
    val message: String,
) {
    override fun toString() = if (scene != null) "[$scene] $message" else message
}

data class Caption(
    val startMs: Double,
    val endMs: Double,
    val text: String,
)

/** 영상의 크기와 초당 장 수. [background]는 0xRRGGBB */
data class LessonVideo(
    val width: Int,
    val height: Int,
    val fps: Int,
    val background: Int,
)

/** 장면이 문서에서 보이는 곳. 같으면 화면도 같음 */
data class LessonView(
    /** 1부터. 잘못 적었으면 0이고 이미 오류로 알림. 쪽이 없는 문서도 0 */
    val page: Int,
    /** 그 슬라이드의 몇 번째 클릭까지 보일지 */
    val click: Int = 0,
    /** 스크롤해 보일 대상. null이면 문서의 맨 위 */
    internal val show: JsonObject? = null,
)

/** 멈춤 문제. [answer]는 정답인 보기의 번호(1부터) */
data class Quiz(
    val question: String,
    val choices: List<String>,
    val answer: Int,
    val explain: String,
    /** 영상에서 답을 생각할 시간 */
    val thinkMs: Double,
    /** 영상에서 정답과 설명을 보이는 시간 */
    val answerMs: Double,
)

class LessonScene internal constructor(
    val id: String,
    val view: LessonView,
    /** 스크롤해 보일 대상을 이 장면에 적었는지. 아니면 앞 장면의 것임 */
    val saysShow: Boolean,
    val audio: String?,
    val durationMs: Double,
    val text: String,
    val captions: List<Caption>?,
    val steps: List<Step>,
    val keepMarks: Boolean,
    val leadMs: Double,
    val tailMs: Double,
    /** 이 장면에서 시작하는 챕터의 제목 */
    val chapter: String?,
    /** 있으면 문서 대신 문제를 보임 */
    val quiz: Quiz?,
    /** 음성을 만든 뒤에 대본을 고쳤는지 */
    val needsVoice: Boolean,
) {
    val page get() = view.page
}

class Lesson internal constructor(
    val title: String,
    val document: String,
    val video: LessonVideo,
    val scenes: List<LessonScene>,
)

/** [lesson]이 null이면 볼 장면이 없음 */
class LessonRead(
    val lesson: Lesson?,
    val errors: List<Fault>,
    val warnings: List<Fault>,
)

/** lesson.json의 글을 읽음. [kindOf]는 문서의 이름으로 그 형식을 알려 줌. JSON이 아니면 던짐 */
fun parseLesson(
    text: String,
    kindOf: (String) -> LessonKind = { LessonKind.PAGES },
): LessonRead = readLesson(jsonOf(text, LessonFiles.LESSON), kindOf)

internal fun readLesson(
    value: JsonElement,
    kindOf: (String) -> LessonKind,
): LessonRead = LessonReader(kindOf).read(value)

/** [file]에 든 [text]의 값. JSON이 아니면 던짐 */
internal fun jsonOf(
    text: String,
    file: String,
): JsonElement =
    try {
        Json.parseToJsonElement(text.removePrefix("\uFEFF")).also {
            requireStrict(it)
            requireEscaped(text)
        }
    } catch (e: SerializationException) {
        throw LessonException("${file}을 읽지 못했습니다: ${e.message?.lineSequence()?.first()}")
    }

private val FLAGS = setOf("true", "false")
private val NUMBER = Regex("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?")

/** kotlinx는 글 안에 그대로 든 줄바꿈과 탭도 받으므로 가려냄. [text]는 그것을 빼면 올바른 JSON임 */
private fun requireEscaped(text: String) {
    var isInside = false
    var at = 0
    while (at < text.length) {
        val letter = text[at]
        when {
            letter == '"' -> isInside = !isInside
            // 뒤의 글자가 따옴표여도 글이 끝나지 않음
            letter == '\\' -> at++
            isInside && letter < ' ' -> throw SerializationException("글 안의 줄바꿈과 탭은 \\n과 \\t로 적어야 합니다")
        }
        at++
    }
}

/** kotlinx는 따옴표 없는 글자도 값으로 받으므로 JSON에 없는 것을 가려냄 */
private fun requireStrict(value: JsonElement) {
    when (value) {
        is JsonObject -> value.values.forEach(::requireStrict)
        is JsonArray -> value.forEach(::requireStrict)
        is JsonPrimitive -> {
            val right = value.isString || value == JsonNull || value.content in FLAGS || value.content.matches(NUMBER)
            if (!right) throw SerializationException("JSON에 없는 값 ${value.content}")
        }
    }
}

private class LessonReader(
    private val kindOf: (String) -> LessonKind,
) {
    private var kind = LessonKind.PAGES
    private val errors = mutableListOf<Fault>()
    private val warnings = mutableListOf<Fault>()
    private var scene: String? = null

    /** 앞 장면이 보인 대상. 적지 않은 장면이 이어받음 */
    private var show: JsonObject? = null

    private fun wrong(message: String) {
        errors += Fault(scene, message)
    }

    private fun warn(message: String) {
        warnings += Fault(scene, message)
    }

    private fun known(
        fields: JsonObject,
        names: Set<String>,
        where: String = "",
    ) = fields.keys.filter { it !in names }.forEach { warn("${where}모르는 필드 「$it」은 쓰지 않습니다") }

    /** [name] 필드가 [right]이면 [of]로 읽고, 없거나 잘못됐으면 [none]. 잘못된 것은 알림 */
    private fun <T> take(
        fields: JsonObject,
        name: String,
        none: T,
        should: String,
        right: (JsonElement) -> Boolean,
        of: (JsonElement) -> T,
    ): T {
        val said = fields[name] ?: return none
        if (right(said)) return of(said)
        wrong("${name}은(는) ${should}여야 합니다")
        return none
    }

    private fun list(
        fields: JsonObject,
        name: String,
    ): List<JsonElement>? = take(fields, name, null, "목록이", { it is JsonArray }) { it as JsonArray }

    private fun time(
        fields: JsonObject,
        name: String,
        none: Double,
    ) = take(fields, name, none, "0 이상의 수(밀리초)", { it.isTime() }) { it.numberOrNull()!! }

    private fun done(lesson: Lesson?) = LessonRead(lesson, errors, warnings)

    fun read(value: JsonElement): LessonRead {
        if (value !is JsonObject) {
            wrong("lesson.json이 { }로 된 자료가 아닙니다")
            return done(null)
        }
        known(value, TOP)
        if (value["format"]?.text() != LessonFiles.FORMAT) wrong("format이 \"${LessonFiles.FORMAT}\"가 아닙니다")
        val version = value["version"]
        if (version?.numberOrNull() != 1.0) wrong("이 앱은 version 1만 엽니다. 파일의 version: ${version?.toJs() ?: "없음"}")
        val title = value["title"].filledText()
        val document = value["document"].filledText()
        if (title == null) wrong("title(강의 제목)이 없습니다")
        if (document == null) wrong("document(보여 줄 문서)가 없습니다")
        if (document != null) kind = kindOf(document)
        val video = videoOf(value["video"])
        val scenes = value["scenes"] as? JsonArray
        if (scenes.isNullOrEmpty()) {
            wrong(NO_SCENES)
            return done(null)
        }
        val ids = mutableSetOf<String>()
        return done(Lesson(title.orEmpty(), document.orEmpty(), video, scenes.mapIndexed { i, it -> sceneOf(i, it, ids) }))
    }

    private fun videoOf(said: JsonElement?): LessonVideo {
        if (said != null && said !is JsonObject) wrong("video는 { }로 적어야 합니다")
        val size = said as? JsonObject ?: JsonObject(emptyMap())
        known(size, VIDEO, "video의 ")
        val side = { name: String, none: Int ->
            val right = { it: JsonElement -> it.isCount() && it.numberOrNull()!!.let { v -> v % 2 == 0.0 && v in 128.0..4096.0 } }
            take(size, name, none, "128에서 4096 사이의 짝수", right) { it.numberOrNull()!!.toInt() }
        }
        return LessonVideo(
            width = side("width", 1920),
            height = side("height", 1080),
            fps =
                take(size, "fps", 30, "1에서 60 사이의 정수", { it.isCount() && it.numberOrNull()!! <= 60 }) { it.numberOrNull()!!.toInt() },
            background = take(size, "background", 0xFFFFFF, "\"#ffffff\"처럼 적은 색이", { it.isColor() }) { it.text()!!.drop(1).toInt(16) },
        )
    }

    private fun sceneOf(
        index: Int,
        each: JsonElement,
        ids: MutableSet<String>,
    ): LessonScene {
        scene = "${index + 1}번째 장면"
        if (each !is JsonObject) wrong("장면은 { }로 적어야 합니다")
        val fields = each as? JsonObject ?: JsonObject(emptyMap())
        val id = fields["id"].filledText()
        if (id == null) {
            wrong("id가 없습니다")
        } else {
            scene = id
            if (!ids.add(id)) wrong("같은 id의 장면이 또 있습니다")
        }
        known(fields, SCENE)
        val page = fields["page"].takeIf { "page" in kind.places }
        if ("page" in kind.places && page?.isCount() != true) wrong("page(쪽 번호)를 1 이상의 정수로 적어야 합니다")
        val asks = "quiz" in fields
        if (asks) for (name in NOT_IN_QUIZ) if (name in fields) warn("멈춤 문제 장면에서는 ${name}를 쓰지 않습니다")
        for (name in PLACES) {
            val told = asks && name in NOT_IN_QUIZ
            if (name in fields && name !in kind.places && !told) warn("${name}은(는) ${kind.said} 강의에서 쓰지 않습니다")
        }
        if (kind == LessonKind.FLOW && !asks) readShow(fields)
        val shown = show
        val audio = fields["audio"].filledText()
        if ("audio" in fields && audio == null) wrong("audio는 음성 파일의 경로여야 합니다")
        if ("audio" !in fields && "duration_ms" !in fields && !asks) wrong("audio나 duration_ms 가운데 하나가 있어야 합니다")
        if ("audio" in fields && "duration_ms" in fields) warn("audio가 있어 duration_ms는 쓰지 않습니다")
        val said = if (asks) null else list(fields, "steps")
        val steps = said.orEmpty().mapIndexedNotNull { n, it -> stepOf("${n + 1}번째 판서", it, page) }
        val captions = list(fields, "captions")?.mapIndexedNotNull { n, it -> captionOf("${n + 1}번째 자막", it) }
        val chapter = chapterOf(fields)
        val needsVoice = saysOther(fields["audio_text"], fields["text"]?.text().orEmpty(), audio)
        val quiz = fields["quiz"]?.let(::quizOf)
        val click = if (kind == LessonKind.SLIDES) clickOf(fields) else 0
        // 잘못된 것을 PC판과 같은 차례로 알리려고 이 차례로 읽음
        return LessonScene(
            id = scene!!,
            view = LessonView(if (page?.isCount() == true) page.numberOrNull()!!.toInt() else 0, click, shown),
            saysShow = !asks && shown != null && "show" in fields,
            audio = audio,
            durationMs = time(fields, "duration_ms", 0.0),
            text = take(fields, "text", "", "글자", { it.text() != null }) { it.text()!! },
            captions = captions,
            steps = steps,
            keepMarks =
                !asks &&
                    take(fields, "keep_marks", false, "true나 false", { it.isFlag() }) { (it as JsonPrimitive).booleanOrNull!! },
            leadMs = time(fields, "lead_ms", 300.0),
            tailMs = time(fields, "tail_ms", 600.0),
            chapter = chapter,
            quiz = quiz,
            needsVoice = needsVoice,
        )
    }

    /** 음성을 만든 뒤에 대본을 고쳤는지 봄. [said]는 음성을 만들 때의 대본 */
    private fun saysOther(
        said: JsonElement?,
        text: String,
        audio: String?,
    ): Boolean {
        if (said == null) return false
        val before = said.text()
        if (before == null) wrong("audio_text는 글자여야 합니다")
        val differs = before != null && audio != null && before.jsTrim() != text.jsTrim()
        if (differs) warn("대본이 음성과 다릅니다. 음성을 다시 만들고 audio_text를 새 대본으로 고치세요")
        return differs
    }

    private fun chapterOf(fields: JsonObject): String? {
        val said = fields["chapter"] ?: return null
        val title = said.filledText()?.inOneLine()
        if (title == null) wrong("chapter는 챕터의 제목이어야 합니다")
        return title
    }

    /** 잘못된 것은 알리고 처음 값으로 둠. 읽을 수 없으면 null */
    private fun quizOf(said: JsonElement): Quiz? {
        if (said !is JsonObject) wrong("quiz는 { }로 적어야 합니다")
        val fields = said as? JsonObject ?: return null
        known(fields, QUIZ, "quiz의 ")
        val question = fields["question"].filledText()
        if (question == null) wrong("quiz의 question(문제)이 없습니다")
        val choices = (fields["choices"] as? JsonArray)?.map { it.filledText() }?.takeIf { it.size in 2..MOST_CHOICES && null !in it }
        if (choices == null) wrong("quiz의 choices(보기)는 비지 않은 글 2~5개여야 합니다")
        val most = choices?.size ?: MOST_CHOICES
        val answer = fields["answer"]?.takeIf { it.isCount() && it.numberOrNull()!! <= most }
        if (answer == null) wrong("quiz의 answer는 1에서 보기의 수 사이의 정수여야 합니다")
        val explain = fields["explain"]
        if (explain != null && explain.text() == null) wrong("quiz의 explain은 글자여야 합니다")
        val time = { name: String, none: Double ->
            val ms = fields[name]?.takeIf { it != JsonNull }
            if (ms == null || ms.numberOrNull()?.let { it in 1000.0..120_000.0 } == true) {
                ms?.numberOrNull() ?: none
            } else {
                wrong("quiz의 ${name}는 1000에서 120000 사이의 수(밀리초)여야 합니다")
                none
            }
        }
        return Quiz(
            question = question.orEmpty().jsTrim(),
            choices = choices.orEmpty().map { it!!.jsTrim() },
            answer = answer?.numberOrNull()?.toInt() ?: 1,
            explain = explain?.text().orEmpty().jsTrim(),
            thinkMs = time("think_ms", THINK),
            answerMs = time("answer_ms", ANSWER),
        )
    }

    private fun clickOf(fields: JsonObject) =
        take(fields, "click", 0, "0 이상의 정수", { it.isCount() || it.numberOrNull() == 0.0 }) { it.numberOrNull()!!.toInt() }

    private fun readShow(fields: JsonObject) {
        show = take(fields, "show", show, "{ }로 적은 대상이", { it is JsonObject }) { it as JsonObject }
        (fields["show"] as? JsonObject)?.let { known(it, TARGET, "show의 ") }
    }

    private fun stepOf(
        where: String,
        step: JsonElement,
        page: JsonElement?,
    ): Step? {
        if (step !is JsonObject) {
            wrong("$where: { }로 적어야 합니다")
            return null
        }
        known(step, STEP, "${where}의 ")
        val isInk = step["do"]?.text() == Shape.INK.said
        val unused = if (isInk) AIMS.map { it to "ink에서는 ${it}을 쓰지 않습니다" } else INK.map { (name, told) -> name to "$told ink에서만 씁니다" }
        for ((name, why) in unused) if (name in step) warn("$where: $why")
        for (name in if (isInk) emptyList() else AIMS) {
            val aim = step[name] ?: continue
            if (aim !is JsonObject) {
                wrong("$where: ${name}은 { }로 적어야 합니다")
                return null
            }
            known(aim, TARGET, "$where ${name}의 ")
        }
        val own = step["page"]
        if (own != null && "page" !in kind.places) {
            warn("${where}의 page는 ${kind.said} 강의에서 쓰지 않습니다")
        } else if (own != null && !own.isSame(page)) {
            wrong("$where: 장면의 쪽(${page.plain()})과 다른 쪽(${own.plain()})에는 그리지 않습니다")
        }
        if (isInk && kind == LessonKind.FLOW) {
            wrong("$where: ink는 쪽이 있는 문서(PDF, Slidev)에서만 씁니다")
            return null
        }
        return try {
            Step.of(step)
        } catch (e: LessonException) {
            wrong("$where: ${e.message}")
            null
        }
    }

    private fun captionOf(
        where: String,
        caption: JsonElement,
    ): Caption? {
        val fields = caption as? JsonObject
        val start = fields?.get("start_ms")?.takeIf { it.isTime() }?.numberOrNull()
        val end = fields?.get("end_ms")?.takeIf { it.isTime() }?.numberOrNull()
        val text = fields?.get("text").filledText()
        if (start == null || end == null || end <= start || text == null) {
            wrong("$where: start_ms, 그보다 늦은 end_ms, text가 모두 있어야 합니다")
            return null
        }
        known(fields, CAPTION, "${where}의 ")
        return Caption(start, end, text)
    }

    private companion object {
        val TOP = setOf("format", "version", "title", "document", "video", "scenes")
        val NOT_IN_QUIZ = listOf("steps", "show", "keep_marks")
        const val MOST_CHOICES = 5
        const val THINK = 10_000.0
        const val ANSWER = 5000.0
        val PLACES = listOf("page", "click", "show")
        val AIMS = listOf("target", "from")
        val CAPTION = setOf("start_ms", "end_ms", "text")
    }
}

internal const val NO_SCENES = "scenes(장면 목록)가 없거나 비었습니다"

/** 앱이 아는 필드 */
internal object LessonFields {
    val VIDEO = setOf("width", "height", "fps", "background")
    val SCENE =
        setOf("id", "page", "click", "show", "audio", "duration_ms") +
            setOf("text", "captions", "steps", "keep_marks", "lead_ms", "tail_ms", "chapter", "quiz", "audio_text")
    val QUIZ = setOf("question", "choices", "answer", "explain", "think_ms", "answer_ms")

    /** 손으로 쓴 판서만 쓰는 필드와, 알릴 때 부르는 말 */
    val INK = mapOf("pen" to "pen은", "width" to "width는", "points" to "points는", "end_ms" to "end_ms는")
    val STEP = setOf("do", "id", "page", "target", "from", "start_ms", "duration_ms", "color", "ids") + INK.keys
    val TARGET = setOf("text", "nth", "picture", "area")
}

/** 빈칸만이 아닌 글 */
internal fun JsonElement?.filledText(): String? = this?.text()?.takeIf { it.jsTrim().isNotEmpty() }

/** 앞뒤 빈칸을 빼고, 줄바꿈과 이어진 빈칸을 빈칸 하나로 바꾼 글 */
internal fun String.inOneLine() =
    map {
        if (it.isJsSpace()) ' ' else it
    }.joinToString("").split(' ').filter { it.isNotEmpty() }.joinToString(" ")

private fun JsonElement.isFlag() = this is JsonPrimitive && !isString && booleanOrNull != null

private fun JsonElement.isSame(other: JsonElement?): Boolean {
    val number = numberOrNull()
    return if (number != null) number == other?.numberOrNull() else this is JsonPrimitive && this == other
}

private fun JsonElement?.plain(): String = if (this == null) "없음" else text() ?: toJs()
