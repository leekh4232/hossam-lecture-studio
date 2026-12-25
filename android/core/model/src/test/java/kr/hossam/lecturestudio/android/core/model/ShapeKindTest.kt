package kr.hossam.lecturestudio.android.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class ShapeKindTest {
    private val from = Pt(0f, 0f)
    private val to = Pt(40f, 20f)

    @Test
    fun closedShapesFillDraggedBox() {
        for (kind in listOf(ShapeKind.SQUARE, ShapeKind.CIRCLE)) {
            val box = InkMath.bounds(kind.outline(from, to).flatten())
            assertEquals(0f, box.left, 0.01f)
            assertEquals(0f, box.top, 0.01f)
            assertEquals(40f, box.right, 0.01f)
            assertEquals(20f, box.bottom, 0.01f)
        }
    }

    @Test
    fun arrowPointsAtEnd() {
        val (line, head) = ShapeKind.ARROW.outline(from, to)
        assertEquals(listOf(from, to), line)
        assertEquals(to, head[1])
    }
}
