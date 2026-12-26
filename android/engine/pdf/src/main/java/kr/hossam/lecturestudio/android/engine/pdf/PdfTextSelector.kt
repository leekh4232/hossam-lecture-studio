package kr.hossam.lecturestudio.android.engine.pdf

import com.artifex.mupdf.fitz.Document
import com.artifex.mupdf.fitz.Point
import com.artifex.mupdf.fitz.StructuredText
import kotlinx.coroutines.withContext
import kr.hossam.lecturestudio.android.core.model.FloatRect
import kr.hossam.lecturestudio.android.core.model.Pt
import kr.hossam.lecturestudio.android.engine.api.Access
import kr.hossam.lecturestudio.android.engine.api.Permission
import kr.hossam.lecturestudio.android.engine.api.SelectedText
import kr.hossam.lecturestudio.android.engine.api.TextSelector
import java.text.Normalizer

/** 엔진 스레드에서 만들고 [close]도 거기서 부름. 끄는 동안 같은 쪽을 거듭 물으므로 마지막 쪽의 글을 담아 둠 */
internal class PdfTextSelector(
    private val document: Document,
    private val access: () -> Access,
    private val isClosed: () -> Boolean,
) : TextSelector {
    override val canCopy get() = access().allows(Permission.COPY)

    private class Kept(
        val page: Int,
        val text: StructuredText,
    )

    private var kept: Kept? = null

    override suspend fun select(
        page: Int,
        from: Pt,
        to: Pt,
        words: Boolean,
    ): SelectedText? =
        withContext(engineDispatcher) {
            if (isClosed()) return@withContext null
            try {
                val text = textOf(page)
                var a = from.toPoint()
                var b = to.toPoint()
                if (words) {
                    // 넓힌 글의 시작 변이 왼쪽 두 점, 끝 변이 오른쪽 두 점으로 옴
                    val ends = text.snapSelection(a, b, StructuredText.SELECT_WORDS) ?: return@withContext null
                    a = Point((ends.ul_x + ends.ll_x) / 2, (ends.ul_y + ends.ll_y) / 2)
                    b = Point((ends.ur_x + ends.lr_x) / 2, (ends.ur_y + ends.lr_y) / 2)
                }
                val areas = text.highlight(a, b).orEmpty().map { it.toRect().toFloatRect() }
                if (areas.isEmpty()) null else SelectedText(page, areas, text.copy(a, b).orEmpty())
            } catch (_: RuntimeException) {
                null
            }
        }

    // StructuredText.search는 MuPDF 1.28.5에서 앱을 끔(네이티브가 toArray의 인자를 빠뜨림, 1.28.7에서 고침). Page.search는 괜찮음
    // 자모로 풀린 한글은 풀어 쓴 꼴로만 찾아지므로 두 꼴로 찾음. 풀어 찾으면 「하」가 「한」의 앞부분에도 맞음
    override suspend fun find(
        page: Int,
        query: String,
    ): List<List<FloatRect>> =
        withContext(engineDispatcher) {
            if (isClosed()) return@withContext emptyList()
            try {
                val forms = FORMS.map { Normalizer.normalize(query, it) }.distinct()
                document
                    .loadPage(page)
                    .fitzUse { sheet -> forms.map { sheet.search(it, StructuredText.SEARCH_IGNORE_CASE).orEmpty().asList() } }
                    .map { hits -> hits.map { hit -> hit.map { it.toRect().toFloatRect() } } }
                    .reduce(::inOrder)
            } catch (_: RuntimeException) {
                emptyList()
            }
        }

    private fun textOf(page: Int): StructuredText {
        kept?.let { if (it.page == page) return it.text }
        close()
        val text = document.loadPage(page).fitzUse { it.toStructuredText() }
        kept = Kept(page, text)
        return text
    }

    /** 한 꼴로만 찾아졌으면 MuPDF의 글 차례를 그대로 두고, 섞여 있으면 위에서 아래로 맞춤. 악센트 글자는 두 꼴로 같은 자리가 찾아짐 */
    private fun inOrder(
        some: List<List<FloatRect>>,
        others: List<List<FloatRect>>,
    ): List<List<FloatRect>> {
        val more = others - some.toSet()
        return when {
            more.isEmpty() -> some
            some.isEmpty() -> more
            else -> (some + more).sortedWith(compareBy({ it.first().top }, { it.first().left }))
        }
    }

    fun close() {
        kept?.text?.destroy()
        kept = null
    }
}

private val FORMS = listOf(Normalizer.Form.NFC, Normalizer.Form.NFD)
