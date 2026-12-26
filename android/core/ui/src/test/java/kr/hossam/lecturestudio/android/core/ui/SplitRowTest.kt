package kr.hossam.lecturestudio.android.core.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SplitRowTest {
    @get:Rule
    val compose = createComposeRule()

    private fun show(width: Dp) =
        compose.setContent {
            Box(Modifier.width(width)) {
                SplitRow(
                    start = { Box(Modifier.size(120.dp, 40.dp).testTag("start")) },
                    end = { Box(Modifier.size(140.dp, 40.dp).testTag("end")) },
                )
            }
        }

    private fun bounds(tag: String) = compose.onNodeWithTag(tag).getUnclippedBoundsInRoot()

    @Test
    fun bothEndsShareTheLineWhenTheyFit() {
        show(300.dp)
        assertEquals(bounds("start").top, bounds("end").top)
        assertEquals(300.dp, bounds("end").right)
    }

    @Test
    fun endGoesUnderTheStartWhenNarrow() {
        show(200.dp)
        assertEquals(bounds("start").bottom, bounds("end").top)
        assertEquals(140.dp, bounds("end").right - bounds("end").left)
    }
}
