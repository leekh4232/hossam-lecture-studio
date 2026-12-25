package kr.hossam.lecturestudio.android.feature.document.side

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kr.hossam.lecturestudio.android.core.model.FloatRect
import kr.hossam.lecturestudio.android.engine.api.AnnotKind
import kr.hossam.lecturestudio.android.engine.api.MarkKind
import kr.hossam.lecturestudio.android.engine.api.OpenDocument
import kr.hossam.lecturestudio.android.engine.api.PageAnnot
import kr.hossam.lecturestudio.android.feature.document.select.end
import kr.hossam.lecturestudio.android.feature.document.select.start

/** 주석 목록 한 줄. [excerpt]는 메모나 글 상자의 글, 글자 표시는 칠한 글 */
internal class NoteRow(
    val page: Int,
    val ref: Int,
    val kind: AnnotKind,
    val mark: MarkKind?,
    /** 판서의 획 수 */
    val strokes: Int,
    /** 형광펜으로 그은 판서 */
    val isMarker: Boolean,
    val area: FloatRect,
    val excerpt: String,
)

/** 옆 칸 주석 목록(S9). 한 쪽씩 읽고, 다시 부르면 바뀐 쪽만 다시 읽음. 메인 스레드에서만 씀 */
@Stable
internal class NoteList(
    private val document: OpenDocument,
) {
    private class Loaded(
        val version: Int,
        val rows: List<NoteRow>,
    )

    private val pages = mutableStateMapOf<Int, Loaded>()

    /** 읽고 있는 쪽. 다 읽었으면 null */
    var reading by mutableStateOf<Int?>(0)
        private set

    /** 쪽 차례로 */
    val rows get() = pages.entries.sortedBy { it.key }.flatMap { it.value.rows }

    /** [versions]는 쪽마다 내용이 바뀐 횟수 */
    suspend fun load(versions: List<Int>) {
        pages.keys.removeAll { it >= versions.size }
        versions.forEachIndexed { page, version ->
            if (pages[page]?.version == version) return@forEachIndexed
            reading = page
            pages[page] = Loaded(version, document.annotator.annots(page).map { rowOf(page, it) })
        }
        reading = null
    }

    // 판서의 점까지 모든 쪽 것을 들고 있지 않게 보일 것만 남김
    private suspend fun rowOf(
        page: Int,
        annot: PageAnnot,
    ) = NoteRow(
        page,
        annot.ref,
        annot.kind,
        annot.mark,
        strokes = annot.lines.size,
        isMarker = annot.style.opacity < 1f,
        area = annot.rect,
        excerpt = excerptOf(page, annot),
    )

    private suspend fun excerptOf(
        page: Int,
        annot: PageAnnot,
    ): String {
        val text =
            if (annot.kind == AnnotKind.MARK && annot.text.isBlank() && annot.areas.isNotEmpty()) {
                val from = annot.areas.first().start
                val to = annot.areas.last().end
                document.textSelector
                    .select(page, from, to, words = false)
                    ?.text
                    .orEmpty()
            } else {
                annot.text
            }
        return text.take(EXCERPT_LENGTH).replace(SPACES, " ").trim()
    }

    private companion object {
        /** 한 줄에 보일 만큼만 남김 */
        const val EXCERPT_LENGTH = 100
        val SPACES = Regex("\\s+")
    }
}
