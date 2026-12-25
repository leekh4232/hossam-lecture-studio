package kr.hossam.lecturestudio.android.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NibOutlineTest {
    private val nib = PenKind.FOUNTAIN.look as PenLook.Nib

    /** 촉이 기운 쪽(오른쪽 위)으로 그으면 가늘고, 그와 엇갈려 그으면 굵음 */
    @Test
    fun widthFollowsTheDirection() {
        val thin = nib.outline(listOf(Pt(0f, 100f), Pt(100f, 0f)), 4f).flatten()
        val thick = nib.outline(listOf(Pt(0f, 0f), Pt(100f, 100f)), 4f).flatten()
        val thinWidth = thin.maxOf { it.x + it.y } - thin.minOf { it.x + it.y }
        val thickWidth = thick.maxOf { it.x - it.y } - thick.minOf { it.x - it.y }
        assertTrue(thickWidth > thinWidth * 2)
    }

    /** 도는 쪽이 섞이면 겹친 곳에 구멍이 남 */
    @Test
    fun everyShapeTurnsTheSameWay() {
        val zigzag = listOf(Pt(0f, 0f), Pt(30f, 5f), Pt(5f, 20f), Pt(40f, 30f), Pt(40f, 0f))
        for (shape in nib.outline(zigzag, 4f)) {
            val area =
                shape.indices.sumOf { i ->
                    val a = shape[i]
                    val b = shape[(i + 1) % shape.size]
                    (a.x * b.y - b.x * a.y).toDouble()
                }
            assertTrue(area > 0)
        }
    }

    @Test
    fun dotIsOneFootprint() {
        assertEquals(1, nib.outline(listOf(Pt(1f, 1f), Pt(1f, 1f)), 4f).size)
    }
}
