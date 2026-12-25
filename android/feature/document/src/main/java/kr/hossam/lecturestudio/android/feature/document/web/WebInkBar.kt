package kr.hossam.lecturestudio.android.feature.document.web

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
import kr.hossam.lecturestudio.android.feature.document.ink.Bar
import kr.hossam.lecturestudio.android.feature.document.ink.EraseWays
import kr.hossam.lecturestudio.android.feature.document.ink.Opacities
import kr.hossam.lecturestudio.android.feature.document.ink.PRESENT_TOOLS
import kr.hossam.lecturestudio.android.feature.document.ink.PenChoices
import kr.hossam.lecturestudio.android.feature.document.ink.Separator
import kr.hossam.lecturestudio.android.feature.document.look.FadingKey
import kr.hossam.lecturestudio.android.feature.document.look.Palette
import kr.hossam.lecturestudio.android.feature.document.look.StepKeys
import kr.hossam.lecturestudio.android.feature.document.look.ToolKeys
import kr.hossam.lecturestudio.android.feature.document.look.ToolKit
import kr.hossam.lecturestudio.android.feature.document.look.palette

/** PDF의 도구에서 문서를 바꾸는 것을 빼고 지워지는 펜을 더함 */
@Composable
internal fun webToolKit(viewModel: WebDocumentViewModel): ToolKit {
    val ink = viewModel.ink
    val page = viewModel.page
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
        fading = ink.fading,
        locked = false,
        tools = ink.tools,
        palette = if (ink.fading) ink.fadingPalette() else ink.tools.palette(ink.held),
        canUndo = page.canUndo,
        canRedo = page.canRedo,
        drawing = { ink.drawing },
        strip = if (ink.hasOptions) ({ ToolOptions(viewModel) }) else null,
        onView = { ink.showMarkup(false) },
        onTool = { if (ink.markup) ink.pressTool(it) else ink.pickTool(it) },
        onFading = {
            ink.showMarkup(true)
            ink.pickFading()
        },
        onColor = { color -> withTool { ink.pickColor(color) } },
        onWidth = { width -> withTool { ink.pickWidth(width) } },
        onUndo = page::undo,
        onRedo = page::redo,
        place = ink.options.bars.getValue(look),
        onPlace = { ink.moveBar(look, it) },
    )
}

private fun WebInk.fadingPalette() = tools.presets.fading.let { Palette(it.colors, fadingPen.color, it.widths, fadingPen.width) }

private val WebInk.isErasing get() = !fading && held == InkTool.ERASER
private val WebInk.hasOptions get() = markup && (isErasing || moreOptions)

/** 녹화하는 동안 문서 밖에 두는 막대. 녹화 단추는 밀리지 않는 맨 앞에 둠 */
@Composable
internal fun WebStageBar(
    viewModel: WebDocumentViewModel,
    record: @Composable () -> Unit,
) {
    val ink = viewModel.ink
    val kit = webToolKit(viewModel)
    Bar(lead = record) {
        TextButton(onClick = kit.onView, enabled = ink.markup) { Text(stringResource(R.string.ink_mode_view)) }
        ToolKeys(kit, kit.pens)
        FadingKey(kit)
        PenChoices(ink.tools, ink.held, ink.fadingPen.takeIf { ink.fading }, { ink.pickColor(it) }, ink::pickWidth)
        Separator()
        StepKeys(kit)
        viewModel.page.slide?.let { SlideButtons(it, viewModel.page::turn) }
    }
}

/** 막대에 딸린 띠: 지우개는 방식을 늘 보이고, 고른 도구를 한 번 더 누르면 투명도와 손가락 그리기를 더함 */
@Composable
private fun ToolOptions(viewModel: WebDocumentViewModel) {
    val ink = viewModel.ink
    val tools = ink.tools
    Bar(spacing = 6.dp) {
        if (ink.isErasing) {
            EraseWays(tools, ink::change)
            TextButton(onClick = viewModel.page::clearInk, enabled = viewModel.page.canUndo) { Text(stringResource(R.string.web_clear)) }
        }
        if (!ink.moreOptions) return@Bar
        Opacities(tools, ink.held, ink::change)
        Pill(R.string.ink_finger_draws, ink.options.fingerDraws, ink::toggleFingerDraws)
    }
}

/** 블루투스 자판의 단축키. PDF의 것(`InkSession.onKey`)에서 주석에 쓰는 것을 빼고, 쪽을 넘기는 키로는 한 화면씩 움직임(Slidev는 쪽을 넘김). 문서의 입력 칸에 쓰는 글은 받지 않음. 받아 쓴 키면 참 */
internal fun WebDocumentViewModel.onKey(event: KeyEvent): Boolean {
    if (page.typing) return false
    if (event.type != KeyEventType.KeyDown || event.isAltPressed || event.nativeKeyEvent.repeatCount > 0) return false
    if (event.isCtrlPressed || event.isMetaPressed) {
        when {
            event.key == Key.Z && event.isShiftPressed -> page.redo()
            event.key == Key.Z -> page.undo()
            event.key == Key.Y -> page.redo()
            else -> return false
        }
        return true
    }
    if (event.isShiftPressed) return false
    when (val action = ink.options.shortcuts.actionOf(event.nativeKeyEvent.keyCode)) {
        ShortcutAction.PEN -> ink.pickTool(InkTool.PEN)
        ShortcutAction.MARKER -> ink.pickTool(InkTool.MARKER)
        ShortcutAction.ERASER -> ink.pickTool(InkTool.ERASER)
        ShortcutAction.CLEAR -> page.clearInk()
        ShortcutAction.NEXT -> page.turn(next = true)
        ShortcutAction.PREVIOUS -> page.turn(next = false)
        ShortcutAction.VIEW -> if (ink.markup) ink.showMarkup(false) else return false
        else -> return action != null && ink.markup && ink.pickColor(action.color)
    }
    return true
}
