package kr.hossam.lecturestudio.android.feature.document.lesson

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kr.hossam.lecturestudio.android.core.model.lesson.DraftSentence
import kr.hossam.lecturestudio.android.core.model.lesson.DraftSource
import kr.hossam.lecturestudio.android.core.model.lesson.addSentence
import kr.hossam.lecturestudio.android.core.model.lesson.confirmSentence
import kr.hossam.lecturestudio.android.core.model.lesson.isWebAddress
import kr.hossam.lecturestudio.android.core.model.lesson.minutesOf
import kr.hossam.lecturestudio.android.core.model.lesson.removeSentence
import kr.hossam.lecturestudio.android.core.model.lesson.setNote
import kr.hossam.lecturestudio.android.core.model.lesson.setSay
import kr.hossam.lecturestudio.android.core.model.lesson.setShown
import kr.hossam.lecturestudio.android.core.ui.DangerButton
import kr.hossam.lecturestudio.android.core.ui.InputDialog
import kr.hossam.lecturestudio.android.core.ui.Note
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.core.ui.openLink

// 대본 확인 화면의 문장과 부탁, 그리고 쓰고 묻는 창

/** 보고 있는 장면의 문장과 부탁. [head]는 낮은 화면에서 문장 위에 함께 밀리는 것 */
@Composable
internal fun Sentences(
    viewModel: DraftViewModel,
    ready: DraftLoad.Ready,
    modifier: Modifier,
    head: (@Composable () -> Unit)?,
) {
    val at = viewModel.scene
    val scene = ready.draft.scenes.getOrNull(at) ?: return
    val editor = viewModel.editor?.takeIf { it.has(at) }
    // 장면을 옮기면 처음부터 보임
    key(scene.id) {
        LazyColumn(modifier, contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (head != null) item { head() }
            item {
                Text(stringResource(R.string.edit_scene, at + 1, scene.id), fontWeight = FontWeight.SemiBold)
                val (errors, warnings) = ready.opened.faultsOf(scene.id)
                Faults(errors, warnings)
            }
            itemsIndexed(scene.sentences) { n, sentence -> SentenceCard(viewModel, ready, editor, sentence, n) }
            if (scene.sentences.isEmpty() && editor != null) {
                item {
                    TextButton({ viewModel.write(DraftWriting.NewSentence(at, 0)) }, enabled = viewModel.idle) {
                        Text(stringResource(R.string.draft_add))
                    }
                }
            }
            item { SceneNote(viewModel, scene.note, isFixed = editor == null) }
        }
    }
}

@Composable
private fun SentenceCard(
    viewModel: DraftViewModel,
    ready: DraftLoad.Ready,
    editor: DraftViewModel.Editor?,
    sentence: DraftSentence,
    n: Int,
) = Surface(
    onClick = { viewModel.replay(n) },
    Modifier.fillMaxWidth(),
    color = MaterialTheme.colorScheme.surfaceContainer,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
) {
    val scene = viewModel.scene
    val idle = viewModel.idle
    Column(Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 4.dp), Arrangement.spacedBy(6.dp)) {
        Note(stringResource(R.string.draft_sentence, n + 1) + " · " + stringResource(R.string.draft_about, minutesOf(sentence.length)))
        Text(sentence.say, fontSize = 18.sp, lineHeight = 28.sp)
        if (sentence.text != sentence.say) Text(stringResource(R.string.draft_shown_as, sentence.text), fontSize = 14.sp)
        for (id in sentence.sources) {
            ready.draft.sources
                .find { it.id == id }
                ?.let { Source(viewModel, it) }
        }
        if (sentence.unsure != null) {
            FlowRow(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer).padding(horizontal = 12.dp),
                Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.draft_sentence_unsure, sentence.unsure.orEmpty()),
                    Modifier.padding(vertical = 8.dp),
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    fontSize = 14.sp,
                )
                if (editor != null) {
                    Key(R.string.draft_confirm, idle) { editor.change(scene) { confirmSentence(it, n) } }
                }
            }
        }
        // 글자를 문장의 왼쪽에 맞춤
        FlowRow(Modifier.offset(x = (-8).dp)) {
            if (editor != null) Key(R.string.draft_edit, idle) { viewModel.write(DraftWriting.Sentence(scene, n)) }
            if (ready.opened.marksOf(scene, n).isNotEmpty()) Key(R.string.draft_marks) { viewModel.replay(n) }
            if (editor != null) {
                Key(R.string.draft_add_below, idle) { viewModel.write(DraftWriting.NewSentence(scene, n + 1)) }
                val isLast =
                    ready.draft.scenes[scene]
                        .sentences.size == 1
                Key(R.string.draft_remove, idle && !isLast) { editor.change(scene) { removeSentence(it, n) } }
            }
        }
    }
}

@Composable
private fun Key(
    @StringRes text: Int,
    enabled: Boolean = true,
    onClick: () -> Unit,
) = TextButton(onClick, enabled = enabled, contentPadding = PaddingValues(horizontal = 8.dp)) { Text(stringResource(text)) }

/** 근거의 제목과 주소. 주소는 무엇인지 보고 누르게 그대로 보이고, http와 https만 브라우저로 엶 */
@Composable
private fun Source(
    viewModel: DraftViewModel,
    source: DraftSource,
) = Column {
    val context = LocalContext.current
    val read = source.read
    Note(
        if (read ==
            null
        ) {
            stringResource(R.string.draft_source, source.title)
        } else {
            stringResource(R.string.draft_source_read, source.title, read)
        },
    )
    val url = source.url ?: return@Column
    TextButton(
        { if (!isWebAddress(url) || !context.openLink(url)) viewModel.say(R.string.link_no_app) },
        contentPadding = PaddingValues(vertical = 8.dp),
    ) { Text(url, fontSize = 13.sp) }
}

@Composable
private fun SceneNote(
    viewModel: DraftViewModel,
    note: String?,
    isFixed: Boolean,
) = Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
    Text(stringResource(R.string.draft_scene_note), fontWeight = FontWeight.SemiBold)
    Note(stringResource(R.string.draft_scene_note_hint))
    if (note != null) Text(note, Modifier.padding(top = 8.dp), fontSize = 16.sp, lineHeight = 24.sp)
    if (!isFixed) {
        Key(if (note == null) R.string.draft_write_note else R.string.draft_edit, viewModel.idle) {
            viewModel.write(DraftWriting.Note(viewModel.scene))
        }
    }
}

// ---------- 창 ----------

/** 문장과 부탁을 쓰는 창 */
@Composable
internal fun DraftWritings(viewModel: DraftViewModel) {
    val writing = viewModel.writing ?: return
    val editor = viewModel.editor ?: return
    val scene = (viewModel.load as? DraftLoad.Ready)?.draft?.scenes?.getOrNull(writing.scene) ?: return
    val close = viewModel::endWriting
    when (writing) {
        is DraftWriting.Sentence -> {
            val sentence = scene.sentences.getOrNull(writing.at) ?: return
            SentenceDialog(stringResource(R.string.draft_say, writing.at + 1), sentence, close) { say, shown ->
                editor.change(writing.scene) {
                    val said = if (say == sentence.say) this else setSay(it, writing.at, say)
                    if (shown == sentence.shown) said else said.setShown(it, writing.at, shown)
                }
            }
        }
        is DraftWriting.NewSentence ->
            SentenceDialog(stringResource(R.string.draft_new_say), null, close) { say, shown ->
                editor.change(writing.scene) { addSentence(it, writing.at, say).setShown(it, writing.at, shown) }
            }
        is DraftWriting.Note -> NoteDialog(scene.note.orEmpty(), close) { note -> editor.change(writing.scene) { setNote(it, note) } }
    }
}

/** 따로 적은 자막과 화면의 글. 읽을 말과 같으면 비었음 */
private val DraftSentence.shown get() = if (text == say) "" else text

@Composable
private fun SentenceDialog(
    label: String,
    sentence: DraftSentence?,
    onClose: () -> Unit,
    onDone: (say: String, shown: String) -> Unit,
) {
    var say by rememberSaveable { mutableStateOf(sentence?.say.orEmpty()) }
    var shown by rememberSaveable { mutableStateOf(sentence?.shown.orEmpty()) }
    InputDialog(
        stringResource(if (sentence == null) R.string.draft_add else R.string.draft_edit),
        onClose,
        confirm = {
            Button(
                {
                    onClose()
                    onDone(say, shown)
                },
                enabled = say.isNotBlank(),
            ) { Text(stringResource(R.string.edit_ok)) }
        },
        spacing = 12.dp,
    ) {
        OutlinedTextField(say, { say = it }, Modifier.fillMaxWidth(), label = { Text(label) }, minLines = 3)
        OutlinedTextField(shown, { shown = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.draft_shown)) })
    }
}

@Composable
private fun NoteDialog(
    note: String,
    onClose: () -> Unit,
    onDone: (String) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(note) }
    InputDialog(
        stringResource(R.string.draft_scene_note),
        onClose,
        confirm = {
            Button({
                onClose()
                onDone(text)
            }) { Text(stringResource(R.string.edit_ok)) }
        },
        spacing = 8.dp,
    ) {
        OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), minLines = 3)
        Note(stringResource(R.string.draft_scene_note_hint))
    }
}

@Composable
internal fun DraftAsks(viewModel: DraftViewModel) {
    val close = viewModel::closeAsk
    val cancel = @Composable { TextButton(close) { Text(stringResource(R.string.action_cancel)) } }
    val ok = @Composable { TextButton(close) { Text(stringResource(R.string.edit_ok)) } }
    val save = @Composable { then: () -> Unit -> Button({ viewModel.save(then = then) }) { Text(stringResource(R.string.save_action)) } }
    when (val ask = viewModel.asking ?: return) {
        is DraftAsk.Unsaved ->
            Ask(R.string.draft_unsaved_title, stringResource(R.string.draft_unsaved_body), close, { save(ask.then) }) {
                cancel()
                DangerButton(R.string.draft_not_saved) { viewModel.discard(ask.then) }
            }
        is DraftAsk.Changed ->
            Ask(R.string.draft_moved_title, stringResource(R.string.draft_moved_body), close, {
                TextButton(viewModel::rereadNow) { Text(stringResource(R.string.draft_reread)) }
            }) {
                cancel()
                DangerButton(R.string.edit_overwrite) { viewModel.save(force = true, ask.then) }
            }
        DraftAsk.Reread ->
            Ask(R.string.draft_reread_title, stringResource(R.string.draft_reread_body), close, {
                DangerButton(R.string.draft_reread_now, viewModel::rereadNow)
            }, cancel)
        DraftAsk.SaveFirst ->
            Ask(R.string.draft_unsaved_title, stringResource(R.string.draft_save_first), close, { save(viewModel::askApprove) }, cancel)
        DraftAsk.Approve -> {
            val ready = viewModel.load as? DraftLoad.Ready ?: return
            Ask(R.string.draft_approve_title, approvalOf(ready), close, {
                Button(viewModel::approve) { Text(stringResource(R.string.draft_approve_yes)) }
            }, cancel)
        }
        DraftAsk.Moved -> Ask(R.string.draft_not_approved, stringResource(R.string.draft_not_approved_body), close, ok)
        is DraftAsk.NotApproved -> Ask(R.string.draft_approve_failed, ask.why, close, ok)
    }
}

@Composable
private fun approvalOf(ready: DraftLoad.Ready): String {
    val draft = ready.draft
    val left =
        listOfNotNull(
            if (draft.unsure > 0) stringResource(R.string.draft_approve_unsure, draft.unsure) else null,
            if (draft.notes > 0) stringResource(R.string.draft_approve_notes, draft.notes) else null,
        )
    val size = stringResource(R.string.draft_approve_size, draft.scenes.size, minutesOf(draft.aboutMs))
    val rest = if (left.isEmpty()) null else stringResource(R.string.draft_approve_left, left.joinToString(", "))
    val said = listOfNotNull(size, rest, stringResource(R.string.draft_approve_after)).joinToString(" ")
    return said + "\n\n" + stringResource(R.string.draft_approve_here)
}

@Composable
private fun Ask(
    @StringRes title: Int,
    body: String,
    onClose: () -> Unit,
    confirm: @Composable () -> Unit,
    dismiss: (@Composable () -> Unit)? = null,
) = AlertDialog(
    onDismissRequest = onClose,
    title = { Text(stringResource(title)) },
    text = { Text(body) },
    confirmButton = confirm,
    dismissButton = dismiss,
)
