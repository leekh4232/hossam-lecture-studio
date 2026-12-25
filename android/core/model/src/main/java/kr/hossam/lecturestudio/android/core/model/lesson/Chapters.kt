package kr.hossam.lecturestudio.android.core.model.lesson

import kotlin.math.floor

// 유튜브 설명란에 붙일 챕터 목록(docs/LESSON.md 「챕터」)

data class Chapter(
    val startMs: Double,
    val title: String,
    /** 이 챕터가 시작하는 장면의 id. 강의의 제목을 넣은 것이면 첫 장면 */
    val scene: String,
)

/** 장면들의 챕터. 첫 장면에 없으면 강의의 제목 [title]이 처음을 맡고, 하나도 없으면 비었음 */
fun chaptersOf(
    title: String,
    times: LessonTimes,
): List<Chapter> {
    val said = times.scenes.mapNotNull { timed -> timed.scene.chapter?.let { Chapter(timed.start, it, timed.scene.id) } }
    val first = times.scenes.firstOrNull()?.scene
    return if (said.isEmpty() || first?.chapter != null) said else listOf(Chapter(0.0, title.inOneLine(), first!!.id)) + said
}

/** 유튜브가 챕터로 쓰지 않을 까닭 */
fun chapterWarnings(
    chapters: List<Chapter>,
    total: Double,
): List<Fault> {
    if (chapters.isEmpty()) return emptyList()
    val few = Fault(null, "챕터가 ${chapters.size}개입니다. 유튜브는 3개 이상이어야 챕터로 씁니다").takeIf { chapters.size < LEAST_CHAPTERS }
    val ends = chapters.drop(1).map { it.startMs } + total
    val short =
        chapters.zip(ends).filter { (it, end) -> end - it.startMs < LEAST_MS }.map { (it, _) ->
            Fault(it.scene, "챕터 「${it.title}」이 10초보다 짧습니다. 유튜브가 챕터로 쓰지 않습니다")
        }
    return listOfNotNull(few) + short
}

/** 영상과 함께 저장하는 글. [total]은 영상의 길이(ms) */
fun chapterText(
    chapters: List<Chapter>,
    total: Double,
): String = chapters.joinToString("") { "${clockOf(it.startMs, total >= HOUR)} ${it.title}\n" }

private fun clockOf(
    ms: Double,
    hours: Boolean,
): String {
    val seconds = floor(ms / 1000).toLong()
    val two = { n: Long -> n.toString().padStart(2, '0') }
    val rest = "${two(seconds / 60 % 60)}:${two(seconds % 60)}"
    return if (hours) "${seconds / 3600}:$rest" else rest
}

private const val LEAST_CHAPTERS = 3
private const val LEAST_MS = 10_000.0
private const val HOUR = 3_600_000.0
