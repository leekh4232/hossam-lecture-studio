package kr.hossam.lecturestudio.android.core.ui

import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed

/** Ctrl, Meta, Alt, Shift 가운데 하나라도 함께 눌렀는지. 단축키로 정할 때와 받을 때의 기준이 같아야 함 */
val KeyEvent.hasModifier: Boolean get() = isCtrlPressed || isMetaPressed || isAltPressed || isShiftPressed
