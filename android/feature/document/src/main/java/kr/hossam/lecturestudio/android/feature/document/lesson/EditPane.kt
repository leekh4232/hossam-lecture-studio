package kr.hossam.lecturestudio.android.feature.document.lesson

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kr.hossam.lecturestudio.android.core.model.lesson.Shape
import kr.hossam.lecturestudio.android.core.model.lesson.Step
import kr.hossam.lecturestudio.android.core.model.lesson.TimedScene
import kr.hossam.lecturestudio.android.core.model.lesson.msOf
import kr.hossam.lecturestudio.android.core.ui.ActionButton
import kr.hossam.lecturestudio.android.core.ui.DangerButton
import kr.hossam.lecturestudio.android.core.ui.KeyButton
import kr.hossam.lecturestudio.android.core.ui.Note
import kr.hossam.lecturestudio.android.core.ui.Pill
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.feature.document.belowStatusBar
import kr.hossam.lecturestudio.android.feature.document.ink.Swatches
import java.math.BigDecimal
import java.math.RoundingMode

/** 장면 편집의 위 막대 */
@Composable
internal fun EditBar(
    viewModel: LessonViewModel,
    editor: LessonEditor,
) = Surface(Modifier.fillMaxWidth()) {
    Row(
        Modifier.belowStatusBar().padding(start = 16.dp, end = 8.dp),
        Arrangement.spacedBy(4.dp),
        Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.edit_title, viewModel.name),
            Modifier.weight(1f),
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        ActionButton(R.drawable.ic_undo, R.string.ink_undo, enabled = editor.canUndo, onClick = editor::undo)
        ActionButton(R.drawable.ic_redo, R.string.ink_redo, enabled = editor.canRedo, onClick = editor::redo)
        Button({ viewModel.save() }, enabled = editor.isDirty && !editor.busy) { Text(stringResource(R.string.save_action)) }
        TextButton(viewModel::endEdit) { Text(stringResource(R.string.edit_end)) }
    }
}

/** 지금 장면의 판서와 장면을 고치는 판 */
@Composable
internal fun EditPane(
    viewModel: LessonViewModel,
    editor: LessonEditor,
    ready: LessonLoad.Ready,
    modifier: Modifier,
) = Surface(modifier) {
    val timed = ready.opened.times.scenes[viewModel.scene]
    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(8.dp)) {
        val errors = ready.opened.errors
        if (errors.isNotEmpty()) {
            Text(stringResource(R.string.edit_faults), color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
            errors.forEach { Text("· $it", color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
            HorizontalDivider()
        }
        // 열어 둔 창은 화면을 돌려도 남고, 장면이 바뀌거나 앱이 꺼져 편집이 끝났으면 남지 않음
        key(editor.session, viewModel.scene) {
            Title(R.string.edit_marks)
            if (timed.scene.quiz == null) Marks(editor, viewModel.scene, timed) else Note(stringResource(R.string.edit_quiz_no_marks))
            HorizontalDivider()
            SceneKeys(viewModel, editor, ready, timed)
        }
    }
}

@Composable
private fun Title(
    @StringRes text: Int,
) = Text(stringResource(text), fontWeight = FontWeight.SemiBold)

@Composable
private fun Group(content: @Composable RowScope.() -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) { content() }

// ---------- 판서 ----------

@Composable
private fun Marks(
    editor: LessonEditor,
    scene: Int,
    timed: TimedScene,
) {
    Group {
        for (shape in DRAWN) Pill(shape.label, editor.adding == shape) { editor.startAdding(shape.takeIf { editor.adding != it }) }
    }
    Note(stringResource(if (editor.adding != null) R.string.edit_add_drag else R.string.edit_add_hint))
    val begins = timed.begins
    timed.scene.steps.forEachIndexed { at, step ->
        val picked = editor.step == at
        StepRow(at, step, aimOf(editor.draft.step(scene, at)), begins[at], picked) { editor.pick(at.takeUnless { picked }) }
        if (picked) key(at) { PickedStep(editor, step, begins[at]) }
    }
}

@Composable
private fun StepRow(
    at: Int,
    step: Step,
    aim: String?,
    begin: Double,
    picked: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick,
        Modifier.fillMaxWidth().semantics { selected = picked },
        shape = MaterialTheme.shapes.small,
        color = if (picked) colors.secondaryContainer else colors.surfaceContainerHigh,
    ) {
        Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Text("${at + 1}. ${stringResource(step.shape.label)}", maxLines = 1)
            Text(aim.orEmpty(), Modifier.weight(1f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(stringResource(R.string.edit_seconds, secondsOf(begin)), fontSize = 13.sp, maxLines = 1)
        }
    }
}

/** 판서가 가리키는 글 */
private fun aimOf(step: JsonObject): String? = ((step["target"] as? JsonObject)?.get("text") as? JsonPrimitive)?.content?.let { "「$it」" }

/** 고른 판서에 할 일 */
@Composable
private fun PickedStep(
    editor: LessonEditor,
    step: Step,
    begin: Double,
) = Column(Modifier.shownWhenPicked().padding(start = 8.dp, bottom = 8.dp), Arrangement.spacedBy(4.dp)) {
    val shape = step.shape
    val ink = step.ink
    if (shape != null && ink == null) {
        Group { for (each in DRAWN) Pill(each.label, each == shape) { editor.setShape(each) } }
    }
    if (shape != null) {
        // 파일에 적힌 색이 목록에 없으면 앞에 둠
        val colors = if (step.color in COLORS) COLORS else listOf(step.color) + COLORS
        Group { Swatches(colors, colors.indexOf(step.color), onPick = { editor.setColor(colors[it]) }) }
    }
    Group {
        if (shape != null && ink == null && !editor.aimsAtText) {
            OutlinedButton(editor::fitToText) { Text(stringResource(R.string.edit_fit)) }
        }
        DangerButton(R.string.edit_remove_mark, editor::removeStep)
    }
    TimeStepper(editor, R.string.edit_start, begin) { editor.setTimes(startMs = it) }
    TextButton(editor::startNow) { Text(stringResource(R.string.edit_start_now)) }
    // 이미 그려져 있는 획은 길이를 바꾸면 점의 시각을 정할 수 없음
    if (shape != null && !(ink != null && step.duration == 0.0)) {
        TimeStepper(editor, R.string.edit_duration, step.duration, least = STEP_MS) { editor.setTimes(durationMs = it) }
    }
    if (ink != null) {
        Stepper(R.string.ink_widths, plain(ink.width), { editor.setInkWidth((ink.width + it).coerceIn(1.0, WIDEST)) }, onEnter = null)
    }
}

/** 그림에서 고른 판서도 판에 바로 보이게 밀어 둠 */
@Composable
private fun Modifier.shownWhenPicked(): Modifier {
    val view = remember { BringIntoViewRequester() }
    LaunchedEffect(Unit) { view.bringIntoView() }
    return bringIntoViewRequester(view)
}

/** 시각이나 길이 [ms]를 0.1초씩 바꾸거나, 값을 눌러 직접 적음 */
@Composable
private fun TimeStepper(
    editor: LessonEditor,
    @StringRes label: Int,
    ms: Double,
    least: Double = 0.0,
    onChange: (Double) -> Unit,
) {
    var typing by rememberSaveable { mutableStateOf(false) }
    Stepper(
        label,
        stringResource(R.string.edit_seconds, secondsOf(ms)),
        { onChange((ms + it * STEP_MS).coerceAtLeast(least)) },
        onEnter = {
            editor.startTyping()
            typing = true
        },
    )
    if (!typing) return
    SecondsDialog(stringResource(label), ms, least, onCancel = { typing = false }) {
        typing = false
        if (it != ms) onChange(it)
    }
}

@Composable
private fun Stepper(
    @StringRes label: Int,
    value: String,
    onStep: (Int) -> Unit,
    onEnter: (() -> Unit)?,
) = Row(verticalAlignment = Alignment.CenterVertically) {
    val name = stringResource(label)
    Text(name, Modifier.weight(1f))
    KeyButton(stringResource(R.string.edit_less, name), onClick = { onStep(-1) }) { Text("−", fontSize = 20.sp) }
    if (onEnter == null) Text(value, Modifier.padding(horizontal = 12.dp)) else TextButton(onEnter) { Text(value) }
    KeyButton(stringResource(R.string.edit_greater, name), onClick = { onStep(1) }) { Text("+", fontSize = 20.sp) }
}

// ---------- 장면 ----------

private enum class SceneDialog { SCRIPT, CAPTIONS, CHAPTER, QUIZ, REMOVE }

@Composable
private fun ColumnScope.SceneKeys(
    viewModel: LessonViewModel,
    editor: LessonEditor,
    ready: LessonLoad.Ready,
    timed: TimedScene,
) {
    val scene = timed.scene
    val at = viewModel.scene
    val count = ready.opened.times.scenes.size
    var opened by rememberSaveable { mutableStateOf<SceneDialog?>(null) }
    val open = { dialog: SceneDialog ->
        editor.startTyping()
        opened = dialog
    }
    val close = { opened = null }
    Text(stringResource(R.string.edit_scene, at + 1, scene.id), fontWeight = FontWeight.SemiBold)
    if (scene.needsVoice) Text(stringResource(R.string.edit_needs_voice), color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
    val captions = scene.captions
    Item(R.string.edit_script, scene.text) { open(SceneDialog.SCRIPT) }
    Item(
        R.string.lesson_captions,
        if (captions ==
            null
        ) {
            stringResource(R.string.edit_captions_script)
        } else {
            stringResource(R.string.edit_captions_count, captions.size)
        },
    ) { open(SceneDialog.CAPTIONS) }
    Item(R.string.edit_chapter, scene.chapter ?: stringResource(R.string.edit_none)) { open(SceneDialog.CHAPTER) }
    Item(R.string.edit_quiz, scene.quiz?.question ?: stringResource(R.string.edit_none)) { open(SceneDialog.QUIZ) }
    TimeStepper(editor, R.string.edit_lead, scene.leadMs) { editor.setField("lead_ms", msOf(it)) }
    TimeStepper(editor, R.string.edit_tail, scene.tailMs) { editor.setField("tail_ms", msOf(it)) }
    Group {
        OutlinedButton({ editor.moveScene(-1) }, enabled = at > 0) { Text(stringResource(R.string.edit_scene_earlier)) }
        OutlinedButton({ editor.moveScene(1) }, enabled = at < count - 1) { Text(stringResource(R.string.edit_scene_later)) }
        if (count > 1) DangerButton(R.string.edit_scene_remove) { open(SceneDialog.REMOVE) }
    }
    when (opened) {
        SceneDialog.SCRIPT -> ScriptDialog(scene, close, editor::setText)
        SceneDialog.CAPTIONS -> CaptionsDialog(editor.draft.scene(at), timed.voiceMs, close) { editor.setField("captions", it) }
        SceneDialog.CHAPTER -> ChapterDialog(scene.chapter.orEmpty(), close) { editor.setField("chapter", it) }
        SceneDialog.QUIZ ->
            QuizDialog(editor.draft.scene(at)["quiz"] as? JsonObject, scene.quiz, scene.steps.isNotEmpty(), close) {
                editor.setField("quiz", it)
            }
        SceneDialog.REMOVE -> RemoveSceneDialog(scene.id, close, editor::removeScene)
        null -> Unit
    }
}

/** 누르면 창에서 고치는 한 줄 */
@Composable
private fun Item(
    @StringRes label: Int,
    value: String,
    onClick: () -> Unit,
) = Surface(
    onClick,
    Modifier.fillMaxWidth(),
    shape = MaterialTheme.shapes.small,
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
) {
    Column(Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 6.dp), Arrangement.Center) {
        Text(stringResource(label))
        if (value.isNotBlank()) Text(value, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

private val Shape?.label
    @StringRes get() =
        when (this) {
            Shape.HIGHLIGHT -> R.string.edit_highlight
            Shape.UNDERLINE -> R.string.edit_underline
            Shape.CIRCLE -> R.string.edit_circle
            Shape.BOX -> R.string.edit_box
            Shape.ARROW -> R.string.edit_arrow
            Shape.INK -> R.string.edit_ink
            null -> R.string.edit_erase
        }

/** 네모를 끌어 더하거나 서로 바꿀 수 있는 종류. 손으로 쓴 획은 만들지 못함 */
private val DRAWN = Shape.entries - Shape.INK

/** 형식의 처음 색(빨강과 노랑)부터 */
private val COLORS = listOf(0xFF3B30, 0xFFF200, 0x0A84FF, 0x34C759, 0xAF52DE, 0x1D1D1F)
private const val STEP_MS = 100.0
private const val WIDEST = 100.0

/** 「1.25」 */
internal fun secondsOf(ms: Double): String = plain(ms / 1000)

private fun plain(value: Double): String =
    BigDecimal
        .valueOf(value)
        .setScale(3, RoundingMode.HALF_UP)
        .stripTrailingZeros()
        .toPlainString()
