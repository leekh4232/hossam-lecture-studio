package kr.hossam.lecturestudio.android.feature.explorer

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kr.hossam.lecturestudio.android.core.data.files.StorageEntry
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w800dp-h900dp")
class EntriesTest {
    @get:Rule
    val compose = createComposeRule()

    private val name = "2026년 2학기 회로이론 강의노트 3주차.pdf"

    private fun show(width: Dp) =
        compose.setContent {
            Box(Modifier.width(width)) { Entries(File("/a"), listOf(StorageEntry(File("/a/$name"), false, 2048, 0))) {} }
        }

    private fun bounds(text: String) = compose.onNodeWithText(text, substring = true, useUnmergedTree = true).getUnclippedBoundsInRoot()

    /** 좁은 창에서는 고친 때와 크기를 이름 아래로 내려 이름이 보이게 함 */
    @Test
    fun narrowRowKeepsTheName() {
        show(360.dp)
        val name = bounds(name)
        assertTrue("$name", name.right - name.left > 200.dp)
        assertTrue(bounds("/70").top >= name.bottom)
    }

    @Test
    fun wideRowIsOneLine() {
        show(800.dp)
        assertTrue(bounds("/70").left >= bounds(name).right)
    }
}
