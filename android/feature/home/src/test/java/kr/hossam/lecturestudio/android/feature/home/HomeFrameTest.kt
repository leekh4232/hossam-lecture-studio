package kr.hossam.lecturestudio.android.feature.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kr.hossam.lecturestudio.android.core.model.Look
import kr.hossam.lecturestudio.android.core.ui.HossamTheme
import kr.hossam.lecturestudio.android.core.ui.R
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 글자 크기 2배, 폭 500dp의 창 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w500dp-h900dp")
class HomeFrameTest {
    @get:Rule
    val compose = createComposeRule()

    private val names = listOf("파일 열기", "새 노트", "최근", "북마크", "설정")

    private fun show(look: Look) =
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 2f)) {
                HossamTheme(look) {
                    val menu =
                        listOf(R.string.action_open_file, R.string.note_new, R.string.home_tab_recent, R.string.home_tab_bookmarks)
                            .plus(R.string.action_settings)
                            .map { MenuKey(R.drawable.ic_open, it) {} }
                    HomeFrame(menu, enabled = true, Modifier.size(500.dp, 900.dp)) { below ->
                        Box(Modifier.fillMaxSize().padding(bottom = below).testTag("content"))
                    }
                }
            }
        }

    private fun name(text: String) = compose.onNodeWithText(text, useUnmergedTree = true).getUnclippedBoundsInRoot()

    private fun namesStayApart() {
        for ((left, right) in names.map(::name).zipWithNext()) {
            assertTrue("$left $right", right.left - left.right >= 4.dp)
        }
    }

    @Test
    fun stageNamesStayApart() {
        show(Look.STAGE)
        namesStayApart()
    }

    @Test
    fun caseNamesStayApartAndContentEndsAboveTheTray() {
        show(Look.CASE)
        namesStayApart()
        val content = compose.onNodeWithTag("content").getUnclippedBoundsInRoot()
        assertTrue(names.all { name(it).top > content.bottom })
    }
}
