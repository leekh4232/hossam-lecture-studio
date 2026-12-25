package kr.hossam.lecturestudio.android.feature.document.ink

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import kr.hossam.lecturestudio.android.core.data.settings.ShortcutAction
import kr.hossam.lecturestudio.android.core.model.InkTool

/** 설정에서 이 키에 준 일. Ctrl 같은 키와 함께 누르는 것은 부르는 쪽이 거름 */
internal fun InkSession.actionOf(event: KeyEvent): ShortcutAction? = options.shortcuts.actionOf(event.nativeKeyEvent.keyCode)

/**
 * 블루투스 자판의 단축키(ARCHITECTURE 「설정」). 바꿀 수 없는 것은 Ctrl과 함께 누르는 키, Delete, 글을 쓰는 동안의 Esc.
 * 받아 쓴 키면 참. 저장 단축키는 `onSaveKey`가, 발표 모드와 빈 쪽은 `onPresentKey`와 `onBlankPageKey`가 먼저 받음
 */
internal fun InkSession.onKey(event: KeyEvent): Boolean {
    if (event.type != KeyEventType.KeyDown || event.isAltPressed) return false
    if (editor != null) {
        // 나머지 키는 쓰는 칸이 받음
        if (event.key == Key.Escape) finishEditing()
        return event.key == Key.Escape
    }
    if (event.isCtrlPressed || event.isMetaPressed) return onCommandKey(event.key, event.isShiftPressed)
    if (event.isShiftPressed) return false
    val action = actionOf(event)
    if (action == ShortcutAction.NEXT || action == ShortcutAction.PREVIOUS) {
        // 누르고 있으면 움직임 없이 빨리 넘김
        canvas.turn(forward = action == ShortcutAction.NEXT, slides = event.nativeKeyEvent.repeatCount == 0)
        return true
    }
    // 누르고 있으면 되풀이하는 것은 쪽 넘기기뿐
    if (event.nativeKeyEvent.repeatCount > 0) return false
    if (event.key == Key.Delete || event.key == Key.Backspace) {
        if (picked == null) return false
        deletePicked()
        return true
    }
    when (action) {
        ShortcutAction.PEN -> pickTool(InkTool.PEN)
        ShortcutAction.MARKER -> pickTool(InkTool.MARKER)
        ShortcutAction.ERASER -> pickTool(InkTool.ERASER)
        ShortcutAction.TEXT -> pickTool(InkTool.TEXT)
        ShortcutAction.CLEAR -> clearPage()
        ShortcutAction.VIEW ->
            when {
                picked != null || selection.found != null -> letGo()
                markup -> showMarkup(false)
                else -> return false
            }
        // 색은 「메모·펜」 모드에서만 고름
        else -> return action != null && markup && pickColor(action.color)
    }
    return true
}

private fun InkSession.onCommandKey(
    key: Key,
    shift: Boolean,
): Boolean {
    when {
        key == Key.Z && shift -> redo()
        key == Key.Z -> undo()
        shift -> return false
        key == Key.Y -> redo()
        key == Key.C && selection.found != null -> takeSelection(share = false)
        key == Key.X && canCopy -> cutPicked()
        key == Key.C && canCopy -> copyPicked()
        key == Key.V && clip != null -> paste()
        else -> return false
    }
    return true
}
