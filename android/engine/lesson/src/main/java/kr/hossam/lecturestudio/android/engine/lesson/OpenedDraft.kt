package kr.hossam.lecturestudio.android.engine.lesson

import kr.hossam.lecturestudio.android.core.model.lesson.Fault
import kr.hossam.lecturestudio.android.core.model.lesson.LectureDraft
import kr.hossam.lecturestudio.android.core.model.lesson.Lesson
import kr.hossam.lecturestudio.android.core.model.lesson.LessonException
import kr.hossam.lecturestudio.android.core.model.lesson.LessonFiles
import kr.hossam.lecturestudio.android.core.model.lesson.LessonKind
import kr.hossam.lecturestudio.android.core.model.lesson.LessonMark
import kr.hossam.lecturestudio.android.core.model.lesson.LessonRead
import kr.hossam.lecturestudio.android.core.model.lesson.open
import kr.hossam.lecturestudio.android.core.model.lesson.overlapsOf
import kr.hossam.lecturestudio.android.core.model.lesson.parseDraft

/** 연 초안(docs/DRAFT.md). 문서와 판서는 음성을 만들면 될 강의로 바꿔 검사하고 보임(PC판 desktop/src/draft/load.ts를 옮김) */
class OpenedDraft internal constructor(
    source: LessonSource,
) : OpenedLesson(source) {
    override val file = LessonFiles.DRAFT
    override val guessed = true

    /** draft.json을 읽지 못했으면 null */
    var draft: LectureDraft? = null
        private set

    /** 앱이 보여 주지 않는 문서면 그 까닭 */
    val refusal: String? get() =
        draft?.document?.let { name -> if (runCatching { source.isSource(name) }.getOrDefault(false)) unsupported(name) else null }

    override suspend fun revised(text: String): OpenedDraft = OpenedDraft(source).also { it.revise(text) }

    override fun read(
        text: String,
        kindOf: (String) -> LessonKind,
    ): LessonRead {
        val read = parseDraft(text, kindOf)
        draft = read.draft
        val missing = if (read.lesson == null) missing(read.draft.document) else null
        return LessonRead(read.lesson, read.errors + listOfNotNull(missing), read.warnings)
    }

    /** 장면이 없으면 문서를 보이지 않으므로 읽을 수 있는지만 봄 */
    private fun missing(document: String?): Fault? {
        if (document == null) return null
        return try {
            source.kindOf(document)
            source.files!!.open(document).close()
            null
        } catch (e: LessonException) {
            Fault(null, "document: ${e.message}")
        }
    }

    override suspend fun check(lesson: Lesson) {
        super.check(lesson)
        warn(overlapsOf(times))
    }

    /** [scene]번째 장면에서 [sentence]번째 문장을 읽을 때 시작하는 판서 */
    fun marksOf(
        scene: Int,
        sentence: Int,
    ): List<LessonMark> {
        val timed = times.scenes.getOrNull(scene) ?: return emptyList()
        val said =
            draft
                ?.scenes
                ?.getOrNull(scene)
                ?.sentences
                ?.getOrNull(sentence) ?: return emptyList()
        // 판서의 때는 정수 ms이고 문장의 때는 아닐 수 있음
        val from = timed.voice + said.from - 1
        return timed.ownMarks.filter { it.begin >= from && it.begin < from + said.length }
    }

    /** 장면 [id]나 강의 전체(null)의 문제 */
    fun faultsOf(id: String?): Pair<List<String>, List<String>> {
        val of = { faults: List<Fault> -> faults.filter { it.scene == id }.map { it.message } }
        return of(errors) to of(warnings)
    }
}
