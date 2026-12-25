package kr.hossam.lecturestudio.android.feature.settings

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kr.hossam.lecturestudio.android.core.data.settings.ShortcutAction
import kr.hossam.lecturestudio.android.core.data.settings.Shortcuts
import kr.hossam.lecturestudio.android.core.data.settings.shortcutName
import kr.hossam.lecturestudio.android.core.ui.DangerButton
import kr.hossam.lecturestudio.android.core.ui.Note
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.core.ui.hasModifier

@Composable
internal fun ShortcutItems(
    shortcuts: Shortcuts,
    update: Update,
) {
    // 고치는 동작과 그 안의 자리. 키 목록 끝이면 새 키
    var editing by remember { mutableStateOf<Pair<ShortcutAction, Int>?>(null) }
    Note(stringResource(R.string.set_keys_note))
    for (action in ShortcutAction.entries) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(action.title(), Modifier.weight(1f))
            ChipRow {
                shortcuts.of(action).forEachIndexed { i, code ->
                    AssistChip(onClick = { editing = action to i }, label = { Text(shortcutName(code).orEmpty()) })
                }
                IconButton(onClick = { editing = action to shortcuts.of(action).size }) {
                    Icon(painterResource(R.drawable.ic_add), stringResource(R.string.set_add_key, action.title()))
                }
            }
        }
    }
    TextButton(onClick = { update { it.copy(shortcuts = Shortcuts()) } }) { Text(stringResource(R.string.set_reset_keys)) }
    editing?.let { (action, at) ->
        val codes = shortcuts.of(action)
        val put = { next: List<Int> ->
            editing = null
            update { it.copy(shortcuts = it.shortcuts.with(action, next)) }
        }
        ShortcutDialog(
            action,
            usedBy = { code -> shortcuts.actionOf(code) },
            onDelete = if (at < codes.size) ({ put(codes - codes[at]) }) else null,
            onDismiss = { editing = null },
            onKey = { put(codes.take(at) + it + codes.drop(at + 1)) },
        )
    }
}

/** 누른 키를 받음. 다른 동작이 쓰는 키면 어느 동작인지 알리고 다시 기다림 */
@Composable
private fun ShortcutDialog(
    action: ShortcutAction,
    usedBy: (Int) -> ShortcutAction?,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
    onKey: (Int) -> Unit,
) {
    var taken by remember { mutableStateOf<Pair<Int, ShortcutAction>?>(null) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val receive = { event: KeyEvent ->
        val code = event.nativeKeyEvent.keyCode
        val usable = !event.hasModifier && shortcutName(code) != null
        if (usable && event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
            when (val user = usedBy(code)) {
                null -> onKey(code)
                action -> onDismiss()
                else -> taken = code to user
            }
        }
        usable
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.onPreviewKeyEvent(receive).focusRequester(focus).focusable(),
        icon = { Icon(painterResource(R.drawable.ic_keyboard), contentDescription = null) },
        title = { Text(stringResource(R.string.set_key_title, action.title())) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.set_key_body))
                taken?.let { (code, user) ->
                    Text(
                        stringResource(R.string.set_key_taken, shortcutName(code).orEmpty(), user.title()),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
        dismissButton = onDelete?.let { { DangerButton(R.string.set_delete_key, it) } },
    )
}

@Composable
private fun ShortcutAction.title(): String =
    when (this) {
        ShortcutAction.PEN -> stringResource(R.string.ink_pen)
        ShortcutAction.MARKER -> stringResource(R.string.ink_marker)
        ShortcutAction.ERASER -> stringResource(R.string.ink_eraser)
        ShortcutAction.CLEAR -> stringResource(R.string.ink_clear_page)
        ShortcutAction.TEXT -> stringResource(R.string.ink_text)
        ShortcutAction.VIEW -> stringResource(R.string.ink_mode_view)
        ShortcutAction.NEXT -> stringResource(R.string.ink_next_page)
        ShortcutAction.PREVIOUS -> stringResource(R.string.ink_prev_page)
        ShortcutAction.PRESENT -> stringResource(R.string.present_menu)
        ShortcutAction.FADING -> stringResource(R.string.ink_fading)
        ShortcutAction.BOARD -> stringResource(R.string.present_blank)
        ShortcutAction.BLANK -> stringResource(R.string.pages_blank)
        ShortcutAction.RECORD -> stringResource(R.string.record_key)
        ShortcutAction.RECORD_PAUSE -> stringResource(R.string.record_pause_key)
        else -> stringResource(R.string.ink_color, color + 1)
    }
