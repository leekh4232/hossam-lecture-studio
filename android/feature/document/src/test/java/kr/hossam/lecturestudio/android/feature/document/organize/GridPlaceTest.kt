package kr.hossam.lecturestudio.android.feature.document.organize

import kr.hossam.lecturestudio.android.core.model.FloatRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GridPlaceTest {
    // 100×100 칸을 20 간격으로 세 칸씩 두 줄. 둘째 줄은 두 칸
    private val cells =
        (0..4).map {
            val left = it % 3 * 120f
            val top = it / 3 * 120f
            GridCell(it + 10, FloatRect(left, top, left + 100, top + 100))
        }

    @Test
    fun edgesOfAPageCountAsGap() {
        assertEquals(11, cells.pageAt(170f, 50f, edge = 12f))
        assertNull(cells.pageAt(125f, 50f, edge = 12f))
        assertNull(cells.pageAt(110f, 50f, edge = 12f))
    }

    @Test
    fun nearestGapInTheRow() {
        assertEquals(GridGap(10, beside = 10), cells.gapAt(5f, 50f))
        assertEquals(GridGap(11, beside = 11), cells.gapAt(110f, 50f))
        // 줄 끝은 다음 줄 처음과 같은 자리지만 그 줄에 표시함
        assertEquals(GridGap(13, beside = 12), cells.gapAt(400f, 50f))
        assertEquals(GridGap(13, beside = 13), cells.gapAt(5f, 150f))
    }

    @Test
    fun belowEverythingIsAfterTheLastPage() {
        assertEquals(GridGap(15, beside = 14), cells.gapAt(5f, 500f))
        assertNull(emptyList<GridCell>().gapAt(5f, 5f))
    }

    @Test
    fun scrollsFasterNearTheEdge() {
        assertEquals(0f, edgeScroll(500f, height = 1000f, band = 100f, fastest = 10f))
        assertEquals(-5f, edgeScroll(50f, height = 1000f, band = 100f, fastest = 10f))
        assertEquals(10f, edgeScroll(1200f, height = 1000f, band = 100f, fastest = 10f))
    }
}
