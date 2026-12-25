package kr.hossam.lecturestudio.android.feature.document.ink

import android.view.MotionEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import kr.hossam.lecturestudio.android.core.model.FloatRect
import kr.hossam.lecturestudio.android.core.model.InkTool
import kr.hossam.lecturestudio.android.engine.api.AnnotKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InkInputTest {
    private fun tool(
        toolType: Int,
        buttons: Int = 0,
        fingerDraws: Boolean = false,
        sideButton: Boolean = true,
        picked: InkTool = InkTool.PEN,
    ) = inkToolFor(toolType, buttons, picked, fingerDraws, sideButton)

    @Test
    fun fingerDrawsOnlyWhenTurnedOn() {
        assertNull(tool(MotionEvent.TOOL_TYPE_FINGER))
        assertEquals(InkTool.PEN, tool(MotionEvent.TOOL_TYPE_FINGER, fingerDraws = true))
    }

    @Test
    fun stylusDrawsAndItsButtonOrTailErases() {
        assertEquals(InkTool.PEN, tool(MotionEvent.TOOL_TYPE_STYLUS))
        assertEquals(InkTool.ERASER, tool(MotionEvent.TOOL_TYPE_STYLUS, MotionEvent.BUTTON_STYLUS_PRIMARY))
        assertEquals(InkTool.ERASER, tool(MotionEvent.TOOL_TYPE_ERASER))
    }

    @Test
    fun sideButtonDrawsWhenTurnedOff() {
        assertEquals(InkTool.PEN, tool(MotionEvent.TOOL_TYPE_STYLUS, MotionEvent.BUTTON_STYLUS_PRIMARY, sideButton = false))
        assertEquals(InkTool.ERASER, tool(MotionEvent.TOOL_TYPE_ERASER, sideButton = false))
    }

    @Test
    fun toolsThatOnlyTapLeaveDragsToPages() {
        for (picked in listOf(InkTool.TEXT, InkTool.NOTE)) {
            assertNull(tool(MotionEvent.TOOL_TYPE_STYLUS, picked = picked))
            assertNull(tool(MotionEvent.TOOL_TYPE_FINGER, fingerDraws = true, picked = picked))
            assertEquals(InkTool.ERASER, tool(MotionEvent.TOOL_TYPE_ERASER, picked = picked))
        }
    }

    @Test
    fun gripTellsHandlesApart() {
        val box = Rect(100f, 100f, 300f, 200f)

        fun grip(at: Offset) = gripAt(at, box, reach = 20f, turnGap = 30f, kind = AnnotKind.INK)
        assertEquals(Grip.Turn, grip(Offset(200f, 72f)))
        assertEquals(Grip.Corner(right = true, bottom = true), grip(Offset(305f, 195f)))
        assertEquals(Grip.Inside, grip(Offset(200f, 150f)))
    }

    @Test
    fun turnSnapsTo15DegreesFromTop() {
        assertEquals(0f, turnDegrees(Offset(1f, -100f)), 0f)
        assertEquals(90f, turnDegrees(Offset(100f, 2f)), 0f)
        assertEquals(-45f, turnDegrees(Offset(-100f, -100f)), 0f)
    }

    @Test
    fun stretchKeepsOppositeCornerAndNeverFlips() {
        val rect = FloatRect(10f, 10f, 50f, 50f)
        assertEquals(FloatRect(10f, 10f, 60f, 45f), stretch(rect, Grip.Corner(right = true, bottom = true), Offset(10f, -5f)))
        assertEquals(FloatRect(46f, 0f, 50f, 50f), stretch(rect, Grip.Corner(right = false, bottom = false), Offset(90f, -10f)))
    }

    @Test
    fun pictureKeepsItsRatio() {
        val rect = FloatRect(10f, 10f, 50f, 30f)
        assertEquals(FloatRect(10f, 10f, 90f, 50f), scaled(rect, Grip.Corner(right = true, bottom = true), Offset(40f, 0f)))
        assertEquals(FloatRect(-30f, -10f, 50f, 30f), scaled(rect, Grip.Corner(right = false, bottom = false), Offset(0f, -20f)))
    }

    @Test
    fun pastedInkStaysOnPage() {
        assertEquals(40f, shiftInto(center = 60f, start = 10f, end = 30f, size = 100f), 0f)
        assertEquals(70f, shiftInto(center = 99f, start = 10f, end = 30f, size = 100f), 0f)
        assertEquals(-20f, shiftInto(center = 5f, start = 0f, end = 140f, size = 100f), 0f)
    }
}
