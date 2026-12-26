package kr.hossam.lecturestudio.android.feature.document

import android.graphics.Bitmap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kr.hossam.lecturestudio.android.core.model.AppError
import kr.hossam.lecturestudio.android.core.model.IntRect
import kr.hossam.lecturestudio.android.core.model.PageSize
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.core.ui.sizeText
import kr.hossam.lecturestudio.android.engine.api.Access
import kr.hossam.lecturestudio.android.engine.api.Annotator
import kr.hossam.lecturestudio.android.engine.api.OpenDocument
import kr.hossam.lecturestudio.android.engine.api.OpenResult
import kr.hossam.lecturestudio.android.engine.api.OutlineItem
import kr.hossam.lecturestudio.android.engine.api.PageLink
import kr.hossam.lecturestudio.android.engine.api.PageRenderer
import kr.hossam.lecturestudio.android.engine.api.TextSelector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OpenStatusTest {
    internal class FakeDocument(
        override val repaired: Boolean,
        private val notes: Set<Int> = emptySet(),
    ) : OpenDocument,
        PageRenderer {
        override val pageCount = 3
        override val sizesKnown: StateFlow<Int> = MutableStateFlow(3)
        override val access = Access()
        override val annotator: Annotator get() = error("not used")
        override val textSelector: TextSelector get() = error("not used")

        override fun finder(page: Int) = error("not used")

        override suspend fun outline() = emptyList<OutlineItem>()

        override suspend fun links(page: Int) = emptyList<PageLink>()

        override fun pageSize(index: Int) = PageSize(595f, 842f)

        override fun isNote(index: Int) = index in notes

        override fun renderer() = this

        override suspend fun render(
            page: Int,
            scale: Float,
            clip: IntRect,
            target: Bitmap,
            annots: Boolean,
            keep: Boolean,
        ): AppError? = null

        override fun trim(keep: IntRange) = Unit

        override fun close() = Unit
    }

    @Test
    fun openedDocumentIsShownAsIs() {
        assertNull(loadAfterOpen(OpenResult.Opened(FakeDocument(repaired = false))))
    }

    @Test
    fun repairedDocumentAsksFirst() {
        assertEquals(
            DocumentLoad.Failed(AppError.Broken, repairable = true),
            loadAfterOpen(OpenResult.Opened(FakeDocument(repaired = true))),
        )
    }

    @Test
    fun passwordFlowAsksThenMarksWrongPassword() {
        assertEquals(DocumentLoad.NeedsPassword(wrong = false), loadAfterOpen(OpenResult.NeedsPassword))
        assertEquals(DocumentLoad.NeedsPassword(wrong = true), loadAfterOpen(OpenResult.Failed(AppError.WrongPassword)))
    }

    @Test
    fun otherFailuresAreNotRepairable() {
        for (error in listOf(AppError.Lost, AppError.NotPdf, AppError.Broken, AppError.Engine("x"))) {
            assertEquals(DocumentLoad.Failed(error), loadAfterOpen(OpenResult.Failed(error)))
        }
    }

    @Test
    fun failureMessagePerError() {
        assertEquals(R.string.s25_lost, failureMessage(AppError.Lost, repairable = false))
        assertEquals(R.string.s25_not_pdf, failureMessage(AppError.NotPdf, repairable = false))
        assertEquals(R.string.s25_broken, failureMessage(AppError.Broken, repairable = false))
        assertEquals(R.string.s25_old_notebook, failureMessage(AppError.OldNotebook, repairable = false))
        assertEquals(R.string.s25_not_notebook, failureMessage(AppError.NotNotebook, repairable = false))
        assertEquals(R.string.s25_old_web_view, failureMessage(AppError.OldWebView, repairable = false))
        assertEquals(R.string.s25_old_text_web_view, failureMessage(AppError.OldTextWebView, repairable = false))
        assertEquals(R.string.s25_repairable, failureMessage(AppError.Broken, repairable = true))
        assertEquals(R.string.s25_engine, failureMessage(AppError.Engine(null), repairable = false))
    }

    @Test
    fun progressStepsByWholePercent() {
        assertEquals(0, progressPercent(0, 0))
        assertEquals(0, progressPercent(99, 10_000))
        assertEquals(1, progressPercent(100, 10_000))
        assertEquals(100, progressPercent(20_000, 10_000))
    }

    @Test
    fun sizeTextLikeTheMockup() {
        assertEquals("1.2GB", sizeText(1_288_490_189))
        assertEquals("340MB", sizeText(340L * 1024 * 1024 + 5))
        assertEquals("12KB", sizeText(12 * 1024))
        assertEquals("1KB", sizeText(10))
    }

    @Test
    fun largeFileThresholdIs50Megabytes() {
        assertEquals(50L * 1024 * 1024, LARGE_FILE_BYTES)
    }

    @Test
    fun pageChipCountsFromOne() {
        assertEquals("12 / 248", pageChipText(11, 248))
        assertEquals("1 / 1", pageChipText(0, 1))
    }

    @Test
    fun parsePageNumberKeepsRange() {
        assertEquals(0, parsePageNumber("1", 248))
        assertEquals(247, parsePageNumber(" 248 ", 248))
        assertNull(parsePageNumber("0", 248))
        assertNull(parsePageNumber("249", 248))
        assertNull(parsePageNumber("", 248))
        assertNull(parsePageNumber("99999999999", 248))
    }
}
