package kr.hossam.lecturestudio.android.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StagePlanTest {
    private fun plan(
        width: Int,
        height: Int,
        ratio: Float,
    ) = stagePlan(width, height, ratio, above = 128, beside = 128, status = 48)

    @Test
    fun screenNoteKeepsItsWidthUnderTheBar() {
        val plan = plan(2960, 1848, 960f / 540)
        assertEquals(2960, plan.page.width)
        assertEquals(1665, plan.page.height)
        assertEquals(IntRect(0, 0, 2960, 128), plan.bar)
    }

    @Test
    fun tallPageStandsBesideTheBar() {
        val plan = plan(2960, 1848, 595f / 842)
        assertTrue(plan.upright)
        assertEquals(48, plan.page.top)
        assertEquals(1800, plan.page.height)
        assertEquals(1272, plan.page.width)
        assertEquals(IntRect(2832, 0, 2960, 1848), plan.bar)
    }

    @Test
    fun pageNeverMeetsTheBar() {
        for ((width, height) in listOf(2960 to 1848, 1848 to 2960, 1280 to 800, 900 to 1848)) {
            for (ratio in listOf(0.4f, 0.7f, 1f, 4f / 3, 1.6f, 16f / 9, 2.5f)) {
                val (page, bar, upright) = plan(width, height, ratio)
                assertTrue(page.left >= 0 && page.top >= 0 && page.right <= width && page.bottom <= height)
                assertTrue("$width $height $ratio", if (upright) page.right <= bar.left && page.top >= 48 else page.top >= bar.bottom)
                assertEquals(ratio, page.width.toFloat() / page.height, 0.01f)
            }
        }
    }
}
