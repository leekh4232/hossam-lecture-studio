package kr.hossam.lecturestudio.android.feature.document.save

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import kr.hossam.lecturestudio.android.core.data.files.COPY_FOLDER
import kr.hossam.lecturestudio.android.core.ui.DangerButton
import kr.hossam.lecturestudio.android.core.ui.InputDialog
import kr.hossam.lecturestudio.android.core.ui.NoteDialog
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.feature.document.DocumentLoad
import kr.hossam.lecturestudio.android.feature.document.DocumentUiState
import kr.hossam.lecturestudio.android.feature.document.DocumentViewModel
import kr.hossam.lecturestudio.android.feature.document.PasswordDialog
import kr.hossam.lecturestudio.android.feature.document.lock.LockChoice
import kr.hossam.lecturestudio.android.feature.document.lock.SecurityDialog
import kr.hossam.lecturestudio.android.feature.document.lock.change
import kr.hossam.lecturestudio.android.feature.document.lock.label
import kr.hossam.lecturestudio.android.feature.document.lock.lockChoices
import kr.hossam.lecturestudio.android.feature.document.output.CapturedDialog
import kr.hossam.lecturestudio.android.feature.document.output.CompressedDialog
import kr.hossam.lecturestudio.android.feature.document.output.PrintDialog
import java.time.Instant
import java.time.ZoneId

/** S23 읽기 전용 띠. [access]는 「모든 파일에 대한 접근」을 켜는 시스템 화면. 이미 켰거나 없는 기기면 null */
@Composable
internal fun ReadOnlyBanner(
    access: () -> Intent?,
    onSaveAs: () -> Unit,
) {
    val context = LocalContext.current
    var explains by rememberSaveable { mutableStateOf(false) }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.errorContainer)
                .padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val color = MaterialTheme.colorScheme.onErrorContainer
        Icon(painterResource(R.drawable.ic_lock), contentDescription = null, modifier = Modifier.size(18.dp), tint = color)
        Text(stringResource(R.string.save_read_only), Modifier.weight(1f), color = color, fontSize = 13.sp)
        val colors = ButtonDefaults.textButtonColors(contentColor = color)
        TextButton(onClick = { explains = true }, colors = colors) { Text(stringResource(R.string.save_read_only_why)) }
        TextButton(onClick = onSaveAs, colors = colors) { Text(stringResource(R.string.save_as_action)) }
    }
    if (explains) {
        val settings = access()
        AlertDialog(
            onDismissRequest = { explains = false },
            title = { Text(stringResource(R.string.save_read_only_title)) },
            text = { Text(stringResource(R.string.save_read_only_body), Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = { explains = false }) { Text(stringResource(R.string.action_close)) } },
            dismissButton = {
                if (settings != null) {
                    TextButton(
                        onClick = {
                            explains = false
                            context.startActivity(settings)
                        },
                    ) { Text(stringResource(R.string.access_open)) }
                }
            },
        )
    }
}

/** 문서 위에 뜨는 창 모두 */
@Composable
internal fun SaveDialogs(
    state: DocumentUiState,
    viewModel: DocumentViewModel,
) {
    val dialog = state.dialog
    val name = state.file?.displayName.orEmpty()
    // 안드로이드 저장 창이 떠 있는 동안 이 화면이 다시 만들어져도 고른 값을 지킴
    var flatten by rememberSaveable { mutableStateOf(false) }
    val saveAs = dialog as? SaveDialog.SaveAs
    val create =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(PDF_MIME)) { uri ->
            when {
                uri == null -> Unit
                saveAs == null -> viewModel.dropPicked(uri)
                else -> viewModel.saveAs(uri, flatten, saveAs.lock.change(state.security), saveAs.leave)
            }
        }
    val rescue =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(PDF_MIME)) { uri ->
            when {
                uri == null -> Unit
                dialog != SaveDialog.ReplaceFailed -> viewModel.dropPicked(uri)
                else -> viewModel.rescue(uri)
            }
        }
    val compressed =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(PDF_MIME)) { uri ->
            if (uri != null) viewModel.saveCompressed(uri)
        }
    val access =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            (dialog as? SaveDialog.Access)?.let { viewModel.onAccessAnswered(it.leave) }
        }
    when (dialog) {
        is SaveDialog.Access ->
            AccessDialog(
                onCancel = viewModel::closeDialog,
                onCopy = { viewModel.saveCopy(dialog.leave) },
                onOpen = { viewModel.accessSettings?.let(access::launch) },
            )
        is SaveDialog.Unsaved ->
            UnsavedDialog(
                state.unsaved,
                onCancel = viewModel::closeDialog,
                onDiscard = { viewModel.discard(dialog.leave) },
                onSave = { viewModel.save(dialog.leave) },
            )
        is SaveDialog.SaveAs ->
            SaveAsDialog(
                dialog.name ?: copyName(name),
                flatten,
                onFlatten = { flatten = it },
                lock = { text ->
                    LockGroup(state, dialog.lock) {
                        if (it == LockChoice.NEW) {
                            viewModel.askSecurity(back = dialog.copy(name = text, lock = LockChoice.NEXT))
                        } else {
                            viewModel.showDialog(dialog.copy(lock = it))
                        }
                    }
                },
                onCancel = viewModel::closeDialog,
                onPick = create::launch,
            )
        SaveDialog.ChangedOutside ->
            SaveAsNeededDialog(
                title = stringResource(R.string.save_changed_title),
                body = stringResource(R.string.save_changed_body),
                onCancel = viewModel::closeDialog,
                onSaveAs = { viewModel.askSaveAs() },
            )
        is SaveDialog.Gone ->
            SaveAsNeededDialog(
                title = stringResource(R.string.save_gone_title),
                body = stringResource(R.string.save_gone_body),
                onCancel = viewModel::closeDialog,
                onSaveAs = { viewModel.askSaveAs(dialog.leave) },
            )
        is SaveDialog.BreaksSignature ->
            SignedDialog(
                onCancel = viewModel::closeDialog,
                onSave = { viewModel.save(dialog.leave, breaksSignature = true) },
                onSaveAs = { viewModel.askSaveAs(dialog.leave) },
            )
        SaveDialog.ReplaceFailed ->
            SaveAsNeededDialog(
                title = stringResource(R.string.save_replace_failed_title),
                body = stringResource(R.string.save_replace_failed_body),
                onCancel = {
                    viewModel.closeDialog()
                    viewModel.leave(null)
                },
                onSaveAs = { rescue.launch(copyName(name)) },
            )
        is SaveDialog.Unlock ->
            PasswordDialog(
                title = stringResource(R.string.lock_owner_title),
                body = stringResource(R.string.lock_owner_body),
                action = stringResource(R.string.lock_owner_action),
                dialog.wrong,
                checking = false,
                viewModel::unlock,
                onCancel = viewModel::closeDialog,
                label = R.string.lock_owner,
            )
        is SaveDialog.Security ->
            SecurityDialog(state.access, state.security, onCancel = viewModel::closeDialog, onApply = viewModel::secure)
        is SaveDialog.Compressed ->
            CompressedDialog(dialog, compressedName(name), onCancel = viewModel::dropCompressed, onPick = compressed::launch)
        is SaveDialog.Captured -> CapturedDialog(dialog.file, onClose = viewModel::closeDialog)
        SaveDialog.Print -> {
            val ready = state.load as? DocumentLoad.Ready ?: return
            PrintDialog(ready.canvas.page, ready.document.pageCount, onCancel = viewModel::closeDialog, onPrint = viewModel::print)
        }
        SaveDialog.Share -> ShareDialog(onCancel = viewModel::closeDialog, onShare = viewModel::share)
        is SaveDialog.Note ->
            NoteDialog(viewModel.noteStyle, onCancel = viewModel::closeDialog) { viewModel.addNote(dialog.at, it) }
        null -> Unit
    }
    val saving = state.saving
    if (saving?.step != null) SavingDialog(saving.title, saving.step, saving.percent, onCancel = viewModel::cancelSaving)
}

/** S18 */
@Composable
private fun UnsavedDialog(
    unsaved: Int,
    onCancel: () -> Unit,
    onDiscard: () -> Unit,
    onSave: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        icon = { Icon(painterResource(R.drawable.ic_save), contentDescription = null) },
        title = { Text(stringResource(R.string.save_unsaved_title)) },
        text = { Text(stringResource(R.string.save_unsaved_body, unsaved)) },
        confirmButton = { Button(onClick = onSave) { Text(stringResource(R.string.save_and_close)) } },
        dismissButton = {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) }
            DangerButton(R.string.save_discard, onDiscard)
        },
    )
}

/** 쓸 수 없는 파일을 처음 저장할 때 */
@Composable
private fun AccessDialog(
    onCancel: () -> Unit,
    onCopy: () -> Unit,
    onOpen: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        icon = { Icon(painterResource(R.drawable.ic_save), contentDescription = null) },
        title = { Text(stringResource(R.string.access_save_title)) },
        text = { Text(stringResource(R.string.access_save_body, COPY_FOLDER), Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { Button(onClick = onOpen) { Text(stringResource(R.string.access_open)) } },
        dismissButton = {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) }
            TextButton(onClick = onCopy) { Text(stringResource(R.string.access_save_copy)) }
        },
    )
}

/** 저장하지 않은 변경이 있는 문서를 공유하기 전에 알림 */
@Composable
private fun ShareDialog(
    onCancel: () -> Unit,
    onShare: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        icon = { Icon(painterResource(R.drawable.ic_share), contentDescription = null) },
        title = { Text(stringResource(R.string.save_unsaved_title)) },
        text = { Text(stringResource(R.string.share_unsaved_body)) },
        confirmButton = { Button(onClick = onShare) { Text(stringResource(R.string.share_anyway)) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** S19. [lock]은 암호 묶음을 그리는 함수이고 지금 넣은 이름을 받음 */
@Composable
private fun SaveAsDialog(
    name: String,
    flatten: Boolean,
    onFlatten: (Boolean) -> Unit,
    lock: @Composable (name: String) -> Unit,
    onCancel: () -> Unit,
    onPick: (String) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(name) }
    InputDialog(
        title = stringResource(R.string.save_as_action),
        onDismiss = onCancel,
        confirm = { PickPlaceButton(text, onPick) },
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.save_name)) },
            singleLine = true,
        )
        GroupTitle(R.string.save_marks)
        Column(Modifier.selectableGroup()) {
            Choice(stringResource(R.string.save_marks_keep), !flatten, R.string.save_marks_keep_note) { onFlatten(false) }
            Choice(stringResource(R.string.save_marks_flatten), flatten, R.string.save_marks_flatten_note) { onFlatten(true) }
        }
        lock(text)
    }
}

/** 「저장 위치 고르기」. [onPick]은 넣은 이름 [text]에 확장자를 붙여 받음 */
@Composable
internal fun PickPlaceButton(
    text: String,
    onPick: (String) -> Unit,
) {
    Button(onClick = { onPick(withPdfExtension(text)) }, enabled = text.isNotBlank()) {
        Icon(painterResource(R.drawable.ic_folder), contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        Text(stringResource(R.string.save_pick_place))
    }
}

/** 암호를 그대로 둘지, 새로 걸지, 없앨지. 소유자가 아니면 바꿀 수 없으므로 보이지 않음 */
@Composable
private fun LockGroup(
    state: DocumentUiState,
    selected: LockChoice,
    onSelect: (LockChoice) -> Unit,
) {
    val choices = lockChoices(state.access, state.security)
    if (choices.size == 1) return
    GroupTitle(R.string.lock_title)
    Column(Modifier.selectableGroup()) {
        for (choice in choices) Choice(stringResource(choice.label(state.security)), choice == selected) { onSelect(choice) }
    }
}

@Composable
internal fun GroupTitle(
    @StringRes title: Int,
) = Text(
    stringResource(title),
    Modifier.padding(top = 20.dp, bottom = 4.dp),
    color = MaterialTheme.colorScheme.primary,
    fontSize = 13.sp,
)

@Composable
internal fun Choice(
    title: String,
    selected: Boolean,
    @StringRes note: Int? = null,
    onSelect: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected, role = Role.RadioButton, onClick = onSelect)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RadioButton(selected, onClick = null)
        Column {
            Text(title, color = MaterialTheme.colorScheme.onSurface)
            if (note != null) Text(stringResource(note), fontSize = 13.sp)
        }
    }
}

/** 같은 파일에 저장할 수 없어 다른 이름으로 저장을 권하는 창 */
@Composable
private fun SaveAsNeededDialog(
    title: String,
    body: String,
    onCancel: () -> Unit,
    onSaveAs: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(dismissOnClickOutside = false),
        icon = { Icon(painterResource(R.drawable.ic_error), contentDescription = null) },
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = { Button(onClick = onSaveAs) { Text(stringResource(R.string.save_as_action)) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** 서명한 문서의 쪽을 바꿔 저장하려 할 때. 원래 파일을 지키는 다른 이름으로 저장을 권함 */
@Composable
private fun SignedDialog(
    onCancel: () -> Unit,
    onSave: () -> Unit,
    onSaveAs: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        icon = { Icon(painterResource(R.drawable.ic_sign), contentDescription = null) },
        title = { Text(stringResource(R.string.save_signed_title)) },
        text = { Text(stringResource(R.string.save_signed_body)) },
        confirmButton = { Button(onClick = onSaveAs) { Text(stringResource(R.string.save_as_action)) } },
        dismissButton = {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) }
            DangerButton(R.string.save_signed_anyway, onSave)
        },
    )
}

/** S21. 파일을 쓰기 시작하면 취소하지 못함 */
@Composable
private fun SavingDialog(
    @StringRes title: Int,
    step: SaveStep,
    percent: Int,
    onCancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(title)) },
        text = {
            Column {
                Text(
                    stringResource(
                        when (step) {
                            SaveStep.Writing -> R.string.save_step_writing
                            SaveStep.Checking -> R.string.save_step_checking
                            SaveStep.Replacing -> R.string.save_step_replacing
                        },
                    ),
                )
                Spacer(Modifier.height(16.dp))
                if (step == SaveStep.Writing) {
                    LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onCancel, enabled = step != SaveStep.Replacing) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

/** S22. 「취소」는 문서를 닫고 임시 보관본은 남겨 둠 */
@Composable
internal fun DraftDialog(
    draft: DocumentLoad.DraftFound,
    onCancel: () -> Unit,
    onDrop: () -> Unit,
    onRestore: () -> Unit,
) {
    val time = Instant.ofEpochMilli(draft.savedAt).atZone(ZoneId.systemDefault())
    val body =
        if (draft.restorable) {
            stringResource(R.string.save_draft_body, time.monthValue, time.dayOfMonth, time.hour, time.minute, draft.changes)
        } else {
            stringResource(R.string.save_draft_changed)
        }
    val from = draft.from?.let { "\n\n" + stringResource(R.string.save_draft_from, it) }.orEmpty()
    AlertDialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(dismissOnClickOutside = false),
        icon = { Icon(painterResource(R.drawable.ic_history), contentDescription = null) },
        title = { Text(stringResource(R.string.save_draft_title)) },
        text = { Text(body + from) },
        confirmButton = {
            if (draft.restorable) Button(onClick = onRestore) { Text(stringResource(R.string.save_draft_restore)) }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) }
            DangerButton(R.string.save_draft_drop, onDrop)
        },
    )
}

private const val PDF_MIME = "application/pdf"
