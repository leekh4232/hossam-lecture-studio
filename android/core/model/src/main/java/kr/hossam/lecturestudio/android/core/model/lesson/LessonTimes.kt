package kr.hossam.lecturestudio.android.core.model.lesson

import kotlin.math.ceil
import kotlin.math.floor

// 장면과 판서, 자막이 나오는 때(PC판 desktop/src/lesson/lesson.ts를 옮김). 재생과 영상 만들기가 같은 셈을 씀. 단위는 모두 ms

/** 강의의 판서 하나. [begin]부터 [end]까지 보임. 자리([boxes])는 [place]가 찾아 넣음 */
class LessonMark internal constructor(
    val step: Step,
    /** 장면 안에서 몇 번째 동작인지(0부터) */
    val at: Int,
    val shape: Shape,
    val seed: Double,
    val begin: Double,
    val duration: Double,
) {
    /** 지우지 않으면 끝이 없음 */
    var end = Double.POSITIVE_INFINITY
        internal set

    var boxes: List<Box> = emptyList()
        private set
    var from: Box? = null
        private set

    /** [t]에 얼마나 그려졌는지(0~1). 그때 없으면 null */
    fun drawnAt(t: Double): Double? =
        when {
            t < begin || t >= end -> null
            duration > 0 -> minOf(1.0, (t - begin) / duration)
            else -> 1.0
        }

    /** [t]에 그려진 선. 그때 없으면 비었음 */
    fun linesAt(
        t: Double,
        unit: Double,
    ): List<PenLine> {
        val drawn = drawnAt(t) ?: return emptyList()
        // 자리를 찾지 못한 판서
        if (boxes.isEmpty()) return emptyList()
        val ink = step.ink ?: return linesAt(shape, boxes, from, unit, seed, drawn)
        return listOfNotNull(ink.lineAt(boxes[0], unit, duration * drawn))
    }

    /** 다 그린 판서를 [boxes]와 [from]에 옮긴 선. 장면 편집에서 끄는 동안의 모습 */
    fun linesIn(
        boxes: List<Box>,
        from: Box?,
        unit: Double,
    ): List<PenLine> = step.ink?.let { listOfNotNull(it.lineAt(boxes[0], unit, duration)) } ?: linesOf(shape, boxes, from, unit, seed)

    /** 판서가 놓인 네모. 자리를 찾지 못했으면 null */
    val frame: Box? get() = if (boxes.isEmpty()) null else frameIn(boxes)

    /** 판서를 [boxes]에 옮겼을 때의 네모. 획이면 점을 모두 두른 것 */
    fun frameIn(boxes: List<Box>): Box =
        if (step.ink == null) around(boxes) else around(linesIn(boxes, null, 1.0).flatMap { it.points }.map { Box(it.x, it.y, it.x, it.y) })

    /** 가리키는 자리를 찾아 둠. 찾지 못하면 던짐. [outside]는 화면 밖에 있을 때의 까닭이고, null이면 밖이어도 됨 */
    suspend fun place(
        finder: PlaceFinder,
        outside: String?,
    ) {
        if (step.ink != null) {
            boxes = listOf(finder.whole)
            return
        }
        val found = finder.find(step.target!!)
        if (outside != null && found.none { it.overlaps(finder.whole) }) throw LessonException(outside)
        from = if (shape == Shape.ARROW) step.from?.let { around(finder.find(it)) } else null
        boxes = found
    }

    /** 앞 장면의 [mark]가 있던 자리에 둠 */
    fun stay(mark: LessonMark) {
        boxes = mark.boxes
        from = mark.from
    }

    /** 다음 장면이 이어받을 사본. 장면마다 보이는 자리가 다를 수 있음 */
    internal fun copy() = LessonMark(step, at, shape, seed, begin, duration)
}

/** 때를 정한 장면. [start]에 시작하고 음성은 [voice]에 시작함. [marks]는 이어받은 것부터 */
class TimedScene(
    val scene: LessonScene,
    val start: Double,
    val length: Double,
    val voice: Double,
    val voiceMs: Double,
    val marks: List<LessonMark>,
) {
    val end get() = start + length

    /** 멈춤 문제의 답을 기다리기 시작하는 때 */
    val asked get() = voice + voiceMs

    /** 멈춤 문제의 정답을 보이기 시작하는 때 */
    val answered get() = asked + (scene.quiz?.thinkMs ?: 0.0)

    /** 동작마다 시작하는 때. 음성이 시작한 뒤로 */
    val begins get() = movesOf(scene.steps).map { it.begin }

    /** 앞 장면에서 이어받지 않은 판서 */
    val ownMarks get() = marks.filter { it.step in scene.steps }
}

class LessonTimes(
    val scenes: List<TimedScene>,
    val warnings: List<Fault>,
) {
    val total = scenes.sumOf { it.length }

    /** [t]에 보이는 장면의 차례 */
    fun sceneAt(t: Double): Int = scenes.indexOfLast { it.start <= t }.coerceAtLeast(0)

    /** 전체의 시각으로 옮긴 자막. 자막을 적지 않은 장면은 대본을 음성이 나오는 동안 보임 */
    val captions: List<Caption> =
        scenes.flatMap { timed ->
            val text = timed.scene.text
            val said = timed.scene.captions ?: if (text.jsTrim().isEmpty()) emptyList() else listOf(Caption(0.0, timed.voiceMs, text))
            said
                .map {
                    val end = minOf(timed.voice + it.endMs, timed.end)
                    Caption(timed.voice + it.startMs, end, it.text.jsTrim())
                }.filter { it.endMs > it.startMs }
        }

    /** [t]에 답을 기다리는 멈춤 문제의 장면 */
    fun askedAt(t: Double): TimedScene? = scenes[sceneAt(t)].takeIf { it.scene.quiz != null && t >= it.asked && t < it.answered }

    /** [t] 뒤에 처음으로 답을 기다리는 때. 없으면 끝 */
    fun nextStop(t: Double): Double = scenes.firstOrNull { it.scene.quiz != null && it.asked > t }?.asked ?: total
}

/** [total]ms짜리 영상의 장 수. i번째 장은 i / [fps]초의 화면 */
fun framesOf(
    total: Double,
    fps: Int,
): Int = ceil(total * fps / 1000 - 1e-6).toInt()

/** 장면마다 음성의 길이가 [voices](ms)일 때의 때. [guessed]면 어림한 길이이므로 음성보다 늦은 것을 알리지 않음 */
fun timesOf(
    scenes: List<LessonScene>,
    voices: List<Double>,
    guessed: Boolean = false,
): LessonTimes {
    val warnings = mutableListOf<Fault>()
    val times = mutableListOf<TimedScene>()
    var start = 0.0
    scenes.forEachIndexed { i, scene ->
        val warn = { message: String -> warnings += Fault(scene.id, message) }
        val timed = timeOf(scene, start, voices[i], guessed, times.lastOrNull(), warn)
        times += timed
        start += timed.length
    }
    return LessonTimes(times, warnings)
}

/** 때를 정한 동작 하나. [begin]은 음성이 시작한 뒤로 */
private class Move(
    val step: Step,
    val at: Int,
    val begin: Double,
) {
    val end get() = begin + step.duration
}

/** 때를 적지 않은 동작은 앞 동작이 끝나고 잠깐 뒤에 옴 */
private fun movesOf(steps: List<Step>): List<Move> {
    var next = 0.0
    return steps.mapIndexed { at, step -> Move(step, at, step.startMs ?: next).also { next = it.end + Step.PAUSE } }
}

private fun timeOf(
    scene: LessonScene,
    start: Double,
    voiceMs: Double,
    guessed: Boolean,
    before: TimedScene?,
    warn: (String) -> Unit,
): TimedScene {
    val voice = start + scene.leadMs
    val isLate = { ms: Double -> !guessed && voiceMs > 0 && ms >= voiceMs }
    val length = floor(voiceMs + 0.5).toLong()
    val moves = movesOf(scene.steps)
    for (move in moves) if (isLate(move.begin)) warn("${move.at + 1}번째 판서가 음성(${length}ms)보다 늦게 시작합니다")
    scene.captions?.forEachIndexed { n, it ->
        if (isLate(it.startMs)) warn("${n + 1}번째 자막이 음성(${length}ms)보다 늦게 시작합니다")
    }
    val kept = before?.takeIf { scene.keepMarks }
    if (kept?.scene?.quiz != null) {
        warn("앞 장면이 멈춤 문제라 keep_marks를 쓰지 않습니다")
    } else if (kept != null && kept.scene.page != scene.page) {
        warn("앞 장면과 쪽이 달라 keep_marks를 쓰지 않습니다")
    }
    // 장면이 끝나는 바로 그 순간에 지운 것은 남지 않음. 따로 더한 두 시각은 끝자리가 다를 수 있음
    val stays = kept?.marks?.filter { it.end > start + 1e-6 && kept.scene.page == scene.page }.orEmpty()
    val marks = stays.mapTo(mutableListOf()) { it.copy() }
    // 이미 있는 획은 음성보다 먼저 보이므로, 뒤에 적었어도 0에 지우는 동작보다 앞섬
    val startOf = { move: Move -> if (move.step.isThere) start else voice + move.begin }
    for (move in moves.sortedBy(startOf)) {
        val begin = startOf(move)
        val shape = move.step.shape
        if (shape == null) {
            erase(marks, move, begin, warn)
        } else {
            marks +=
                LessonMark(move.step, move.at, shape, move.step.seed(scene.page), begin, move.step.duration).also { mark ->
                    move.step.ink
                        ?.endMs
                        ?.let { mark.end = voice + it }
                }
        }
    }
    val last = moves.fold(voiceMs) { most, it -> maxOf(most, it.end) } + (scene.quiz?.run { thinkMs + answerMs } ?: 0.0)
    return TimedScene(scene, start, scene.leadMs + last + scene.tailMs, voice, voiceMs, marks)
}

private fun erase(
    marks: List<LessonMark>,
    move: Move,
    begin: Double,
    warn: (String) -> Unit,
) {
    val ids = move.step.ids
    val erased = marks.filter { it.end > begin && (ids == null || ids.any { id -> id.text() == it.step.id.orEmpty() }) }
    for (id in ids.orEmpty()) {
        if (erased.none { it.step.id != null && it.step.id == id.text() }) {
            warn("${move.at + 1}번째 판서: 지울 판서 「${id.text() ?: id.toJs()}」이(가) 그때 없습니다")
        }
    }
    for (mark in erased) mark.end = begin
}

private val EMPTY_LINES = Regex("\n\\s*\n")

/** 자막을 SRT 파일의 글로 */
fun srtOf(captions: List<Caption>): String =
    captions
        .mapIndexed { i, it ->
            // 빈 줄이 있으면 거기서 자막이 끝난 것으로 읽힘
            "${i + 1}\n${srtTime(it.startMs)} --> ${srtTime(it.endMs)}\n${it.text.replace(EMPTY_LINES, "\n")}\n"
        }.joinToString("\n")

private fun srtTime(at: Double): String {
    val ms = floor(at + 0.5).toLong()
    val two = { n: Long -> n.toString().padStart(2, '0') }
    return "${two(ms / 3_600_000)}:${two(ms / 60_000 % 60)}:${two(ms / 1000 % 60)},${(ms % 1000).toString().padStart(3, '0')}"
}
