package kr.hossam.lecturestudio.android.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class InkToolsTest {
    private val red = 0xFF6B6B
    private val first = InkTools().withColor(InkTool.PEN, 2)

    @Test
    fun pickedColorFollowsItsNewPlace() {
        val tools = first.withPresets(first.presets.copy(penColors = listOf(0x123456, red)))
        assertEquals(1, tools.pen.color)
        assertEquals(red, tools.style(InkTool.PEN)?.color)
    }

    @Test
    fun removedColorKeepsItsPlaceInsideTheList() {
        assertEquals(0, first.withPresets(first.presets.copy(penColors = listOf(0x123456))).pen.color)
        val changed = first.presets.penColors.map { if (it == red) 0x123456 else it }
        assertEquals(2, first.withPresets(first.presets.copy(penColors = changed)).pen.color)
    }

    @Test
    fun pickedWidthFollowsTheChangedPreset() {
        val tools = first.withPresets(first.presets.copy(penWidths = listOf(1f, 3f, 4f, 6f)))
        assertEquals(3f, tools.pen.width, 0f)
        assertEquals(12f, tools.marker.width, 0f)
    }

    @Test
    fun everyPenKindKeepsItsOwnChoice() {
        val pencil = first.copy(penKind = PenKind.PENCIL).withWidth(InkTool.PEN, 4f)
        assertEquals(InkStyle(PenKind.PENCIL.color!!, 4f, 1f, PenKind.PENCIL), pencil.style(InkTool.PEN))
        assertEquals(InkStyle(red, 2f, 1f), pencil.copy(penKind = PenKind.BALL).style(InkTool.PEN))
    }

    @Test
    fun pencilColorFollowsTheChangedList() {
        // 연필은 흑연 색이 맨 앞이라 자리가 하나씩 밀림
        val tools = first.copy(penKind = PenKind.PENCIL).withColor(InkTool.PEN, 3)
        assertEquals(red, tools.style(InkTool.PEN)?.color)
        assertEquals(2, tools.withPresets(tools.presets.copy(penColors = listOf(0x123456, red))).pen.color)
    }
}
