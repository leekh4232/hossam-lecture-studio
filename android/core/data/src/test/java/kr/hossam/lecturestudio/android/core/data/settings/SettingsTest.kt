package kr.hossam.lecturestudio.android.core.data.settings

import android.view.KeyEvent
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import kr.hossam.lecturestudio.android.core.model.BarEdge
import kr.hossam.lecturestudio.android.core.model.BarPlace
import kr.hossam.lecturestudio.android.core.model.BodyWidth
import kr.hossam.lecturestudio.android.core.model.InkTool
import kr.hossam.lecturestudio.android.core.model.InkTools
import kr.hossam.lecturestudio.android.core.model.Look
import kr.hossam.lecturestudio.android.core.model.NoteKind
import kr.hossam.lecturestudio.android.core.model.NoteSize
import kr.hossam.lecturestudio.android.core.model.NoteStyle
import kr.hossam.lecturestudio.android.core.model.PageLayout
import kr.hossam.lecturestudio.android.core.model.PenKind
import kr.hossam.lecturestudio.android.core.model.ReadTheme
import kr.hossam.lecturestudio.android.core.model.ToolPresets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsTest {
    @Test
    fun emptyFileGivesFirstValues() {
        val empty = mutablePreferencesOf()
        assertEquals(Settings(), empty.toSettings())
        assertEquals(InkTools(), empty.toTools())
    }

    @Test
    fun pageLayoutOf010IsKeptOnlyWhenChosen() {
        // 0.1.0은 고른 적이 있을 때만 적었음
        assertEquals(PageLayout.SINGLE, mutablePreferencesOf().toSettings().layout)
        for (chosen in listOf(PageLayout.CONTINUOUS, PageLayout.SINGLE, PageLayout.TWO)) {
            assertEquals(chosen, mutablePreferencesOf(stringPreferencesKey("layout") to chosen.name).toSettings().layout)
        }
    }

    @Test
    fun valuesOfStage9AreKept() {
        val old =
            mutablePreferencesOf(
                stringPreferencesKey("readTheme") to "SEPIA",
                booleanPreferencesKey("fingerDraws") to true,
                stringPreferencesKey("tools.current") to "MARKER",
                intPreferencesKey("tools.pen.color") to 3,
            )
        assertEquals(Settings(readTheme = ReadTheme.SEPIA, fingerDraws = true), old.toSettings())
        assertEquals(InkTool.MARKER, old.toTools().tool)
        assertEquals(3, old.toTools().pen.color)
    }

    /** 펜 종류가 없던 때의 펜 값은 볼펜의 것으로 남음 */
    @Test
    fun oldPenBecomesBallpoint() {
        val tools = mutablePreferencesOf(intPreferencesKey("tools.pen.color") to 3).toTools()
        assertEquals(PenKind.BALL, tools.penKind)
        assertEquals(3, tools.pen.color)
        assertEquals(PenKind.PENCIL.first, tools.pens[PenKind.PENCIL])
    }

    @Test
    fun penKindsComeBack() {
        val tools = InkTools(penKind = PenKind.PENCIL).withWidth(InkTool.PEN, 4f).copy(penKind = PenKind.CRAYON)
        val file = mutablePreferencesOf()
        file.put(tools)
        assertEquals(tools, file.toTools())
    }

    @Test
    fun changedValuesComeBack() {
        val changed =
            Settings(
                layout = PageLayout.TWO,
                sideButton = false,
                rememberTools = false,
                fadeSeconds = 7,
                presets = ToolPresets(penColors = listOf(0x000001, 0xABCDEF), eraserWidths = listOf(1f, 2f, 3f, 4f)),
                drafts = false,
                bodyWidth = BodyWidth.WIDE,
                textScale = 1.35f,
                tabs = false,
                maxTabs = 9,
                look = Look.CASE,
                bars = Look.entries.associateWith { BarPlace(BarEdge.FLOAT, x = 0.1f * it.ordinal, y = 0.9f) },
                recordMic = false,
                recordDevice = false,
                recordAsked = true,
                updateCheck = false,
                updateCheckedAt = 1_766_500_000_000,
                note = NoteStyle(NoteKind.WEEK, wide = true, mondayFirst = true, NoteSize.SCREEN),
                shortcuts = Shortcuts().with(ShortcutAction.PEN, emptyList()).with(ShortcutAction.TEXT, listOf(KeyEvent.KEYCODE_P)),
            )
        val file = mutablePreferencesOf()
        file.put(Settings(), changed)
        assertEquals(changed, file.toSettings())
    }

    @Test
    fun onlyChangedValuesAreWritten() {
        val file = mutablePreferencesOf()
        file.put(Settings(), Settings(fadeSeconds = 5))
        assertEquals(listOf("fadeSeconds"), file.asMap().keys.map { it.name })
    }

    @Test
    fun savedColorOutsideTheListIsDropped() {
        val file = mutablePreferencesOf(stringPreferencesKey("colors.pen") to "FF0000", intPreferencesKey("tools.pen.color") to 3)
        assertEquals(0, file.toTools().pen.color)
        assertEquals(0, file.toTools().textColor)
    }

    @Test
    fun forgettingToolsKeepsSettings() {
        val file = mutablePreferencesOf(booleanPreferencesKey("fingerDraws") to true)
        file.put(Settings(), Settings(look = Look.STAGE))
        file.put(InkTools(tool = InkTool.ERASER))
        file.forgetTools()
        assertEquals(InkTools(), file.toTools())
        assertTrue(file.toSettings().fingerDraws)
        assertEquals(Look.STAGE, file.toSettings().look)
    }

    @Test
    fun toolbarPlaceOfOldVersionsStaysOnlyInLineLook() {
        val file =
            mutablePreferencesOf(
                stringPreferencesKey("toolbar.edge") to "FLOAT",
                floatPreferencesKey("toolbar.x") to 0.2f,
                floatPreferencesKey("toolbar.y") to 0.8f,
            )
        val bars = file.toSettings().bars
        assertEquals(BarPlace(BarEdge.FLOAT, 0.2f, 0.8f), bars[Look.LINE])
        assertEquals(BarEdge.BOTTOM, bars.getValue(Look.STAGE).edge)
        assertEquals(BarEdge.BOTTOM, bars.getValue(Look.CASE).edge)
    }

    @Test
    fun toolbarStartsWhereEachLookPutsIt() {
        val first = mutablePreferencesOf().toSettings()
        assertEquals(Look.entries.associateWith { it.firstBar }, first.bars)
        // 한 모양에서 옮겨도 다른 모양의 자리는 그대로임
        val file = mutablePreferencesOf()
        val moved = first.copy(bars = first.bars + (Look.CASE to BarPlace(BarEdge.LEFT)))
        file.put(first, moved)
        assertEquals(moved, file.toSettings())
    }

    @Test
    fun tabsStartOnUnlessTurnedOff() {
        assertTrue(mutablePreferencesOf().toSettings().tabs)
        assertFalse(mutablePreferencesOf(booleanPreferencesKey("tabs") to false).toSettings().tabs)
    }

    @Test
    fun firstKeyGivenToAnotherActionIsNotUsedTwice() {
        // 펜의 키를 저장한 적이 없는데 P를 지우개에 준 파일
        val file = mutablePreferencesOf(stringPreferencesKey("shortcuts.eraser") to "${KeyEvent.KEYCODE_P}")
        val shortcuts = file.toSettings().shortcuts
        assertEquals(ShortcutAction.ERASER, shortcuts.actionOf(KeyEvent.KEYCODE_P))
        assertEquals(emptyList<Int>(), shortcuts.of(ShortcutAction.PEN))
    }

    @Test
    fun everyFirstKeyHasANameAndOneAction() {
        val first = ShortcutAction.entries.flatMap { it.first.toList() }
        assertEquals(first.size, first.toSet().size)
        assertTrue(first.all { shortcutName(it) != null })
        assertEquals("P", shortcutName(KeyEvent.KEYCODE_P))
        assertEquals("0", shortcutName(KeyEvent.KEYCODE_0))
        assertNull(shortcutName(KeyEvent.KEYCODE_DEL))
        assertEquals(9, ShortcutAction.COLOR_10.color)
    }
}
