package kr.hossam.lecturestudio.android.feature.document.ink

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kr.hossam.lecturestudio.android.core.data.settings.ShortcutAction
import kr.hossam.lecturestudio.android.core.model.InkTool
import kr.hossam.lecturestudio.android.core.ui.LocalLook
import kr.hossam.lecturestudio.android.core.ui.Pill
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.feature.document.look.Palette
import kr.hossam.lecturestudio.android.feature.document.look.ToolKit
import kr.hossam.lecturestudio.android.feature.document.look.palette

/** 저장하지 않는 판서의 도구. PDF의 도구에서 문서를 바꾸는 것을 빼고, 있으면 지워지는 펜을 더함 */
@Composable
internal fun looseToolKit(ink: LooseInk): ToolKit {
    val look = LocalLook.current
    // 「보기」에서 색이나 굵기를 고르면 마지막에 쓰던 도구를 쥠
    val withTool = { act: () -> Unit ->
        if (!ink.markup) ink.showMarkup(true)
        act()
    }
    return ToolKit(
        pens = PRESENT_TOOLS,
        inserts = emptyList(),
        pictures = null,
        held = ink.held.takeIf { ink.markup },
        fading = ink.fading.takeIf { ink.hasFading },
        locked = false,
        tools = ink.tools,
        palette = if (ink.fading) ink.fadingPalette() else ink.tools.palette(ink.held),
        canUndo = ink.canUndo,
        canRedo = ink.canRedo,
        drawing = { ink.drawing },
        strip = if (ink.hasOptions) ({ ToolOptions(ink) }) else null,
        onView = { ink.showMarkup(false) },
        onTool = { if (ink.markup) ink.pressTool(it) else ink.pickTool(it) },
        onFading = {
            ink.showMarkup(true)
            ink.pickFading()
        },
        onColor = { color -> withTool { ink.pickColor(color) } },
        onWidth = { width -> withTool { ink.pickWidth(width) } },
        onUndo = ink::undo,
        onRedo = ink::redo,
        place = ink.options.bars.getValue(look),
        onPlace = { ink.moveBar(look, it) },
    )
}

private fun LooseInk.fadingPalette() = tools.presets.fading.let { Palette(it.colors, fadingPen.color, it.widths, fadingPen.width) }

private val LooseInk.isErasing get() = !fading && held == InkTool.ERASER
private val LooseInk.hasOptions get() = markup && (isErasing || moreOptions)

/** 막대에 딸린 띠: 지우개는 방식을 늘 보이고, 고른 도구를 한 번 더 누르면 투명도와 손가락 그리기를 더함 */
@Composable
private fun ToolOptions(ink: LooseInk) {
    val tools = ink.tools
    Bar(spacing = 6.dp) {
        if (ink.isErasing) {
            EraseWays(tools, ink::change)
            TextButton(onClick = ink::clear, enabled = ink.canUndo) { Text(stringResource(R.string.web_clear)) }
        }
        if (!ink.moreOptions) return@Bar
        Opacities(tools, ink.held, ink::change)
        Pill(R.string.ink_finger_draws, ink.options.fingerDraws, ink::toggleFingerDraws)
    }
}

/** 블루투스 자판의 단축키 가운데 판서의 것. PDF의 것(`InkSession.onKey`)에서 주석에 쓰는 것을 뺌. 받아 쓴 키면 참 */
internal fun LooseInk.onKey(event: KeyEvent): Boolean {
    if (event.type != KeyEventType.KeyDown || event.isAltPressed || event.nativeKeyEvent.repeatCount > 0) return false
    if (event.isCtrlPressed || event.isMetaPressed) {
        when {
            event.key == Key.Z && event.isShiftPressed -> redo()
            event.key == Key.Z -> undo()
            event.key == Key.Y -> redo()
            else -> return false
        }
        return true
    }
    if (event.isShiftPressed) return false
    when (val action = options.shortcuts.actionOf(event.nativeKeyEvent.keyCode)) {
        ShortcutAction.PEN -> pickTool(InkTool.PEN)
        ShortcutAction.MARKER -> pickTool(InkTool.MARKER)
        ShortcutAction.ERASER -> pickTool(InkTool.ERASER)
        ShortcutAction.CLEAR -> clear()
        ShortcutAction.VIEW -> if (markup) showMarkup(false) else return false
        else -> return action != null && markup && pickColor(action.color)
    }
    return true
}

/** 쪽을 넘기는 키면 다음이 참, 앞이 거짓. 그 밖의 키면 null */
internal fun LooseInk.turnOf(event: KeyEvent): Boolean? {
    val plain = !event.isAltPressed && !event.isCtrlPressed && !event.isMetaPressed && !event.isShiftPressed
    if (event.type != KeyEventType.KeyDown || !plain || event.nativeKeyEvent.repeatCount > 0) return null
    return when (options.shortcuts.actionOf(event.nativeKeyEvent.keyCode)) {
        ShortcutAction.NEXT -> true
        ShortcutAction.PREVIOUS -> false
        else -> null
    }
}
