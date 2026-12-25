package kr.hossam.lecturestudio.android.feature.document.lesson

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kr.hossam.lecturestudio.android.core.model.DocumentKind
import kr.hossam.lecturestudio.android.core.model.lesson.LessonScene
import kr.hossam.lecturestudio.android.core.model.lesson.Quiz
import kr.hossam.lecturestudio.android.core.model.lesson.msOf
import kr.hossam.lecturestudio.android.core.model.lesson.with
import kr.hossam.lecturestudio.android.core.ui.ActionButton
import kr.hossam.lecturestudio.android.core.ui.DangerButton
import kr.hossam.lecturestudio.android.core.ui.InputDialog
import kr.hossam.lecturestudio.android.core.ui.Note
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.core.ui.SwitchRow

// 장면 편집의 창. 올바르게 적었을 때만 「확인」을 누를 수 있고, 한 번 확인한 것이 되돌리기 하나가 됨

@Composable
private fun OkButton(
    enabled: Boolean = true,
    onClick: () -> Unit,
) = Button(onClick, enabled = enabled) { Text(stringResource(R.string.edit_ok)) }

/** 적은 초를 ms로. 잘못 적었으면 null */
private fun msIn(seconds: String): Double? =
    seconds
        .trim()
        .toBigDecimalOrNull()
        ?.movePointRight(3)
        ?.toDouble()
        ?.takeIf { it >= 0 && it < A_DAY }

private const val A_DAY = 86_400_000.0

@Composable
private fun SecondsField(
    value: String,
    @StringRes label: Int,
    modifier: Modifier = Modifier,
    isWrong: Boolean,
    onChange: (String) -> Unit,
) = OutlinedTextField(
    value,
    onChange,
    modifier,
    label = { Text(stringResource(label), maxLines = 1) },
    suffix = { Text(stringResource(R.string.edit_second)) },
    isError = isWrong,
    singleLine = true,
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
)

@Composable
internal fun SecondsDialog(
    title: String,
    ms: Double,
    least: Double,
    onCancel: () -> Unit,
    onDone: (Double) -> Unit,
) {
    val before = secondsOf(ms)
    var text by remember { mutableStateOf(before) }
    val typed = if (text == before) ms else msIn(text)?.takeIf { it >= least }
    InputDialog(title, onCancel, confirm = { OkButton(typed != null) { onDone(typed!!) } }) {
        SecondsField(text, R.string.edit_seconds_label, Modifier.fillMaxWidth(), typed == null) { text = it }
    }
}

@Composable
internal fun ScriptDialog(
    scene: LessonScene,
    onClose: () -> Unit,
    onDone: (String) -> Unit,
) {
    var text by remember { mutableStateOf(scene.text) }
    InputDialog(
        stringResource(R.string.edit_script),
        onClose,
        confirm = {
            OkButton {
                onClose()
                onDone(text)
            }
        },
        spacing = 8.dp,
    ) {
        OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), minLines = 4)
        if (scene.audio != null) Note(stringResource(R.string.edit_script_note))
    }
}

/** [title]이 비면 챕터를 없앰 */
@Composable
internal fun ChapterDialog(
    title: String,
    onClose: () -> Unit,
    onDone: (JsonElement?) -> Unit,
) {
    var text by remember { mutableStateOf(title) }
    InputDialog(
        stringResource(R.string.edit_chapter),
        onClose,
        confirm = {
            OkButton {
                onClose()
                if (text != title) onDone(text.trim().takeIf { it.isNotEmpty() }?.let(::JsonPrimitive))
            }
        },
        spacing = 8.dp,
    ) {
        OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), singleLine = true)
        Note(stringResource(R.string.edit_chapter_note))
    }
}

/** 창에서 고치는 자막 하나. 모르는 필드와 손대지 않은 시각은 [fields]의 것을 그대로 씀 */
private data class CaptionRow(
    val fields: JsonObject,
    val start: String,
    val end: String,
    val text: String,
) {
    private val startMs = msOf("start_ms", start)
    private val endMs = msOf("end_ms", end)
    val startsWrong = startMs == null
    val endsWrong = endMs == null || startMs != null && endMs <= startMs
    val isRight = !startsWrong && !endsWrong && text.isNotBlank()

    private fun msOf(
        name: String,
        typed: String,
    ): Double? = fields.number(name)?.takeIf { secondsOf(it) == typed } ?: msIn(typed)

    fun toJson(): JsonObject {
        val time = { all: JsonObject, name: String, ms: Double -> if (all.number(name) == ms) all else all.with(name, msOf(ms)) }
        val timed = time(time(fields, "start_ms", startMs!!), "end_ms", endMs!!)
        return if ((timed["text"] as? JsonPrimitive)?.content == text) timed else timed.with("text", JsonPrimitive(text))
    }

    companion object {
        fun of(fields: JsonObject) =
            CaptionRow(
                fields,
                secondsOf(fields.number("start_ms")!!),
                secondsOf(fields.number("end_ms")!!),
                (fields["text"] as JsonPrimitive).content,
            )
    }
}

private fun JsonObject.number(name: String) = (get(name) as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull

/** 장면 [scene]의 자막. 따로 적지 않으면 대본이 자막임. [voiceMs]는 음성의 길이 */
@Composable
internal fun CaptionsDialog(
    scene: JsonObject,
    voiceMs: Double,
    onClose: () -> Unit,
    onDone: (JsonElement?) -> Unit,
) {
    val before = scene["captions"] as? JsonArray
    var own by remember { mutableStateOf(before != null) }
    var rows by remember { mutableStateOf(before.orEmpty().map { CaptionRow.of(it as JsonObject) }) }
    InputDialog(
        stringResource(R.string.lesson_captions),
        onClose,
        confirm = {
            OkButton(!own || rows.all { it.isRight }) {
                onClose()
                val next = if (own) JsonArray(rows.map { it.toJson() }) else null
                if (next != before) onDone(next)
            }
        },
        spacing = 8.dp,
    ) {
        SwitchRow(R.string.edit_captions_own, own, R.string.edit_captions_own_note) { own = it }
        if (!own) return@InputDialog
        rows.forEachIndexed { at, row ->
            val change = { next: CaptionRow -> rows = rows.mapIndexed { i, it -> if (i == at) next else it } }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                SecondsField(row.start, R.string.edit_start, Modifier.weight(1f), row.startsWrong) { change(row.copy(start = it)) }
                SecondsField(row.end, R.string.edit_end_time, Modifier.weight(1f), row.endsWrong) { change(row.copy(end = it)) }
                ActionButton(R.drawable.ic_delete, R.string.edit_caption_remove) { rows = rows.filterIndexed { i, _ -> i != at } }
            }
            OutlinedTextField(row.text, { change(row.copy(text = it)) }, Modifier.fillMaxWidth(), isError = row.text.isBlank())
        }
        TextButton({
            val from = rows.lastOrNull()?.end ?: "0"
            val to = (msIn(from) ?: 0.0).let { maxOf(it + NEW_CAPTION, if (rows.isEmpty()) voiceMs else 0.0) }
            rows += CaptionRow(JsonObject(emptyMap()), from, secondsOf(to), "")
        }) { Text(stringResource(R.string.edit_caption_add)) }
    }
}

/** 새 자막을 보이는 시간(ms) */
private const val NEW_CAPTION = 2000.0

/** [before]는 파일에 적힌 그대로이고 [quiz]는 읽은 것. 둘 다 null이면 새로 만듦. [hidesMarks]면 이 장면의 판서가 보이지 않게 됨 */
@Composable
internal fun QuizDialog(
    before: JsonObject?,
    quiz: Quiz?,
    hidesMarks: Boolean,
    onClose: () -> Unit,
    onDone: (JsonElement?) -> Unit,
) {
    var question by remember { mutableStateOf(quiz?.question.orEmpty()) }
    var choices by remember { mutableStateOf(quiz?.choices ?: listOf("", "")) }
    var answer by remember { mutableIntStateOf(quiz?.answer ?: 1) }
    var explain by remember { mutableStateOf(quiz?.explain.orEmpty()) }
    var think by remember { mutableStateOf(secondsOf(quiz?.thinkMs ?: THINK)) }
    var shown by remember { mutableStateOf(secondsOf(quiz?.answerMs ?: ANSWER)) }
    val waits = { text: String -> msIn(text)?.takeIf { it in 1000.0..120_000.0 } }
    val right = question.isNotBlank() && choices.none { it.isBlank() } && waits(think) != null && waits(shown) != null
    val made = {
        var next = before ?: JsonObject(emptyMap())
        // 바꾼 것만 적음
        val put = { name: String, changed: Boolean, value: JsonElement ->
            if (changed ||
                name !in next &&
                name in NEEDED
            ) {
                next = next.with(name, value)
            }
        }
        put("question", question != quiz?.question, JsonPrimitive(question.trim()))
        put("choices", choices != quiz?.choices, JsonArray(choices.map { JsonPrimitive(it.trim()) }))
        put("answer", answer != quiz?.answer, JsonPrimitive(answer))
        put("explain", explain != quiz?.explain.orEmpty(), JsonPrimitive(explain.trim()))
        put("think_ms", think != secondsOf(quiz?.thinkMs ?: THINK), msOf(waits(think)!!))
        put("answer_ms", shown != secondsOf(quiz?.answerMs ?: ANSWER), msOf(waits(shown)!!))
        next
    }
    InputDialog(
        stringResource(R.string.edit_quiz),
        onClose,
        confirm = {
            OkButton(right) {
                onClose()
                made().let { if (it != before) onDone(it) }
            }
        },
        dismiss = {
            TextButton(onClose) { Text(stringResource(R.string.action_cancel)) }
            if (before != null) {
                DangerButton(R.string.edit_quiz_remove) {
                    onClose()
                    onDone(null)
                }
            }
        },
        spacing = 8.dp,
    ) {
        if (before == null &&
            hidesMarks
        ) {
            Text(stringResource(R.string.edit_quiz_hides), color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
        }
        OutlinedTextField(question, { question = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.edit_question)) })
        Note(stringResource(R.string.edit_choices_note))
        choices.forEachIndexed { at, choice ->
            val name = stringResource(R.string.edit_choice, at + 1)
            val correct = stringResource(R.string.edit_choice_right, at + 1)
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(
                    answer == at + 1,
                    onClick = { answer = at + 1 },
                    Modifier.semantics { contentDescription = correct },
                )
                OutlinedTextField(
                    choice,
                    { typed -> choices = choices.mapIndexed { i, it -> if (i == at) typed else it } },
                    Modifier.weight(1f),
                    label = { Text(name) },
                )
                if (choices.size > LEAST_CHOICES) {
                    ActionButton(R.drawable.ic_delete, R.string.edit_choice_remove) {
                        choices = choices.filterIndexed { i, _ -> i != at }
                        // 정답이던 보기를 지우면 첫 보기로 둠
                        answer =
                            if (answer == at + 1) {
                                1
                            } else if (answer > at + 1) {
                                answer - 1
                            } else {
                                answer
                            }
                    }
                }
            }
        }
        if (choices.size < MOST_CHOICES) TextButton({ choices += "" }) { Text(stringResource(R.string.edit_choice_add)) }
        OutlinedTextField(explain, { explain = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.edit_explain)) })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondsField(think, R.string.edit_think, Modifier.weight(1f), waits(think) == null) { think = it }
            SecondsField(shown, R.string.edit_answer_time, Modifier.weight(1f), waits(shown) == null) { shown = it }
        }
        Note(stringResource(R.string.edit_quiz_times))
    }
}

/** 처음 만들 때 반드시 적는 필드 */
private val NEEDED = setOf("question", "choices", "answer")
private const val THINK = 10_000.0
private const val ANSWER = 5000.0
private const val LEAST_CHOICES = 2
private const val MOST_CHOICES = 5

@Composable
internal fun RemoveSceneDialog(
    scene: String,
    onClose: () -> Unit,
    onRemove: () -> Unit,
) = AlertDialog(
    onDismissRequest = onClose,
    title = { Text(stringResource(R.string.edit_scene_remove_title, scene)) },
    text = { Text(stringResource(R.string.edit_scene_remove_body)) },
    confirmButton = {
        DangerButton(R.string.edit_scene_remove) {
            onClose()
            onRemove()
        }
    },
    dismissButton = { TextButton(onClose) { Text(stringResource(R.string.action_cancel)) } },
)

/** 저장하면서 묻는 창 */
@Composable
internal fun EditAsks(viewModel: LessonViewModel) {
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(DocumentKind.LESSON.mime)) { target: Uri? ->
            if (target != null) viewModel.saveAs(target)
        }
    val ask = viewModel.asking ?: return
    val saveAs = { picker.launch("${viewModel.name}.lecture") }
    val (title, body) =
        when (ask) {
            is EditAsk.Unsaved -> R.string.save_unsaved_title to R.string.edit_unsaved_body
            is EditAsk.Changed -> R.string.edit_changed_title to R.string.edit_changed_body
            is EditAsk.NoPlace -> R.string.edit_no_write_title to R.string.edit_no_write_body
        }
    AlertDialog(
        onDismissRequest = viewModel::closeAsk,
        title = { Text(stringResource(title)) },
        text = { Text(stringResource(body), Modifier.padding(top = 4.dp)) },
        confirmButton = {
            if (ask is EditAsk.Unsaved) {
                Button({ viewModel.save(then = ask.then) }) { Text(stringResource(R.string.save_action)) }
            } else {
                Button(saveAs) { Text(stringResource(R.string.save_as_action)) }
            }
        },
        dismissButton = {
            TextButton(viewModel::closeAsk) { Text(stringResource(R.string.action_cancel)) }
            when (ask) {
                is EditAsk.Unsaved -> DangerButton(R.string.edit_discard) { viewModel.discard(ask.then) }
                is EditAsk.Changed -> DangerButton(R.string.edit_overwrite) { viewModel.save(force = true, ask.then) }
                is EditAsk.NoPlace -> Unit
            }
        },
    )
}
