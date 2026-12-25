package kr.hossam.lecturestudio.android.core.model

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class GrainRasterTest {
    private val style = InkStyle(0, 1.5f, 1f, PenKind.PENCIL)

    private fun line(
        from: Float,
        to: Float,
        pressure: Float = 0.5f,
    ) = List(21) { Pt(from + (to - from) * it / 20, 50f, pressure) }

    private fun draw(
        points: List<Pt>,
        settleEach: Boolean = false,
    ): List<GrainMask> {
        val raster = GrainRaster(style, PenKind.PENCIL.look as PenLook.Grain)
        for (p in points) {
            raster.add(p)
            if (settleEach) raster.settle()
        }
        raster.finish()
        raster.settle()
        return raster.tiles.mapNotNull { it.crop() }
    }

    private fun GrainMask.at(
        x: Int,
        y: Int,
    ) = alpha[(y - top) * width + x - left].toInt() and 0xFF

    private fun List<GrainMask>.ink() = sumOf { mask -> mask.alpha.sumOf { it.toInt() and 0xFF } }

    /** 화면은 그릴 때마다, PDF는 한 번에 옮김 */
    @Test
    fun screenAndFileAreTheSame() {
        val file = draw(line(10f, 40f)).single()
        val screen = draw(line(10f, 40f), settleEach = true).single()
        assertEquals(file.left to file.top, screen.left to screen.top)
        assertArrayEquals(file.alpha, screen.alpha)
    }

    /** 다른 곳에서 긋기 시작한 획도 같은 자리에는 같은 결이 나옴 */
    @Test
    fun grainStaysOnThePage() {
        val one = draw(line(10f, 40f)).single()
        val other = draw(line(12.3f, 40f)).single()
        val cells = (80..140).flatMap { x -> (197..203).map { y -> abs(one.at(x, y) - other.at(x, y)) } }
        assertTrue(cells.average() < 12)
    }

    @Test
    fun pressingHarderLeavesMoreInk() {
        assertTrue(draw(line(10f, 40f, pressure = 0.9f)).ink() > draw(line(10f, 40f, pressure = 0.2f)).ink() * 3 / 2)
    }

    /** 보통 힘으로 쓴 가는 글씨가 점선처럼 끊기지 않음 */
    @Test
    fun ordinaryLineIsUnbroken() {
        val mask = draw(line(10f, 40f)).single()
        assertTrue((44..156).all { x -> (197..202).maxOf { mask.at(x, it) } > 64 })
    }

    @Test
    fun dotIsVisible() {
        assertTrue(draw(listOf(Pt(10f, 10f))).ink() > 0)
    }
}
