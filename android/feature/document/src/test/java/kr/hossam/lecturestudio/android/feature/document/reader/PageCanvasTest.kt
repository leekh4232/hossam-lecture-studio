package kr.hossam.lecturestudio.android.feature.document.reader

import android.graphics.Bitmap
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow
import kr.hossam.lecturestudio.android.core.model.IntRect
import kr.hossam.lecturestudio.android.core.model.PageSize
import kr.hossam.lecturestudio.android.core.model.lesson.PlaceFinder
import kr.hossam.lecturestudio.android.engine.api.Access
import kr.hossam.lecturestudio.android.engine.api.Annotator
import kr.hossam.lecturestudio.android.engine.api.OpenDocument
import kr.hossam.lecturestudio.android.engine.api.OutlineItem
import kr.hossam.lecturestudio.android.engine.api.PageLink
import kr.hossam.lecturestudio.android.engine.api.PageRenderer
import kr.hossam.lecturestudio.android.engine.api.TextSelector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PageCanvasTest {
    @get:Rule
    val compose = createComposeRule()

    /** 빈 쪽 하나 */
    private val document =
        object : OpenDocument, PageRenderer {
            override val pageCount = 1
            override val sizesKnown = MutableStateFlow(1)
            override val repaired = false
            override val access = Access()
            override val annotator: Annotator get() = error("unused")
            override val textSelector: TextSelector get() = error("unused")

            override fun pageSize(index: Int) = PageSize(400f, 600f)

            override fun renderer() = this

            override fun finder(page: Int): PlaceFinder = error("unused")

            override suspend fun outline() = emptyList<OutlineItem>()

            override suspend fun links(page: Int) = emptyList<PageLink>()

            override suspend fun render(
                page: Int,
                scale: Float,
                clip: IntRect,
                target: Bitmap,
                annots: Boolean,
                keep: Boolean,
            ) = null

            override fun trim(keep: IntRange) = Unit

            override fun close() = Unit
        }

    @Test
    fun thePageStaysUnderThePenUntilTheStrokeEnds() {
        val state = PageCanvasState()
        var height by mutableStateOf(300.dp)
        var isDrawing by mutableStateOf(true)
        state.holdsLayout = { isDrawing }
        isDrawing = false
        compose.setContent { PageCanvas(document, Modifier.size(300.dp, height), state) }
        compose.waitForIdle()
        val before = state.view
        isDrawing = true
        // 글 칸이 닫히며 자판이 내려가 화면이 커짐
        height = 500.dp
        compose.waitForIdle()
        assertEquals(before, state.view)
        isDrawing = false
        compose.waitForIdle()
        assertNotEquals(before, state.view)
    }
}
