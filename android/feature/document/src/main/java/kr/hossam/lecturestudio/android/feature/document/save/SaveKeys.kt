package kr.hossam.lecturestudio.android.feature.document.save

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import kr.hossam.lecturestudio.android.feature.document.DocumentViewModel

/** 블루투스 자판의 Ctrl+S(저장)와 Ctrl+Shift+S(다른 이름으로 저장). 위 막대의 단추가 꺼져 있으면 키만 받고 저장하지 않음 */
internal fun DocumentViewModel.onSaveKey(event: KeyEvent): Boolean {
    val command = event.isCtrlPressed || event.isMetaPressed
    if (event.type != KeyEventType.KeyDown || event.key != Key.S || !command || event.isAltPressed) return false
    val now = state.value
    when {
        now.saving != null -> Unit
        event.isShiftPressed -> askSaveAs()
        else -> save()
    }
    return true
}
