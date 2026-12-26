package kr.hossam.lecturestudio.android.feature.document.ink

import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import kr.hossam.lecturestudio.android.core.model.PageSize
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.core.ui.koreanFontFamily
import kr.hossam.lecturestudio.android.core.ui.maskedPassword
import kr.hossam.lecturestudio.android.engine.api.FieldKind
import kr.hossam.lecturestudio.android.feature.document.reader.PageCanvasState
import kotlin.math.roundToInt

/** 쪽 위에 열어 둔 편집 칸: 글 상자(S15), 메모, 양식 칸 */
@Composable
internal fun EditorOverlay(session: InkSession) {
    val editor = session.editor ?: return
    BackHandler(onBack = session::finishEditing)
    when (editor) {
        is TextEditor -> TextBoxEditor(session, editor)
        is NoteEditor -> NoteSheet(session, editor)
        is FieldEditor ->
            when (editor.field.kind) {
                FieldKind.COMBO, FieldKind.LIST -> FieldChoices(session, editor)
                else -> FieldTextEditor(session, editor)
            }
    }
}

@Composable
private fun TextBoxEditor(
    session: InkSession,
    editor: TextEditor,
) {
    val canvas = session.canvas
    val g = canvas.geometry ?: return
    val scale = g.pxPerPt(canvas.view)
    val box = g.onScreen(editor.page, editor.rect, canvas.view)
    val focus = remember(editor) { FocusRequester() }
    LaunchedEffect(editor) { focus.requestFocus() }
    val gap = with(LocalDensity.current) { EDITOR_GAP.toPx() }
    val bottom = box.top + maxOf(editor.laidOut.height, editor.size * LINE_HEIGHT) * scale
    LaunchedEffect(g, editor.laidOut, editor.size) { canvas.reveal(box.top, bottom + gap) }
    val label = stringResource(R.string.ink_text)
    BasicTextField(
        state = editor.state,
        modifier =
            Modifier
                .at(box, isFixed = editor.annot != null)
                .border(1.dp, MaterialTheme.colorScheme.primary)
                .background(Color.White)
                .focusRequester(focus)
                .semantics { contentDescription = label },
        textStyle =
            TextStyle(
                color = inkColor(editor.color),
                fontSize = with(LocalDensity.current) { (editor.size * scale).toSp() },
                fontFamily = koreanFontFamily(),
                lineHeight = LINE_HEIGHT.em,
                lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
                platformStyle = PlatformTextStyle(includeFontPadding = false),
            ),
        onTextLayout = { result ->
            result()?.size?.let { editor.laidOut = PageSize(it.width / scale, it.height / scale) }
        },
    )
    Bar(Modifier.nextTo(Rect(box.left, box.top, box.right, bottom), gap, canvas.room), spacing = 6.dp) {
        TextButton(onClick = session::finishEditing) { Text(stringResource(R.string.action_done)) }
        TextSizes(editor.size, session::setTextSize)
    }
}

@Composable
private fun FieldTextEditor(
    session: InkSession,
    editor: FieldEditor,
) {
    val field = editor.field
    val canvas = session.canvas
    val g = canvas.geometry ?: return
    val box = g.onScreen(editor.page, field.rect, canvas.view)
    val focus = remember(editor) { FocusRequester() }
    LaunchedEffect(editor) { focus.requestFocus() }
    LaunchedEffect(g) { canvas.reveal(box.top, box.bottom) }
    val size = if (field.textSize > 0) field.textSize else minOf(12f, field.rect.height * 0.65f)
    val style =
        TextStyle(
            color = Color.Black,
            fontSize = with(LocalDensity.current) { (size * g.pxPerPt(canvas.view)).toSp() },
            fontFamily = koreanFontFamily(),
        )
    val modifier =
        Modifier
            .at(box, isFixed = true)
            .border(2.dp, MaterialTheme.colorScheme.primary)
            .background(Color.White)
            .focusRequester(focus)
            .semantics { contentDescription = field.label }
    val limit = if (field.maxLength > 0) InputTransformation.maxLength(field.maxLength) else null
    if (field.password) {
        BasicSecureTextField(
            state = editor.state,
            modifier = modifier.maskedPassword(editor.state),
            inputTransformation = limit,
            textStyle = style,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            onKeyboardAction = { session.finishEditing() },
        )
    } else {
        BasicTextField(
            state = editor.state,
            modifier = modifier,
            inputTransformation = limit,
            textStyle = style,
            keyboardOptions = KeyboardOptions(imeAction = if (field.multiline) ImeAction.Default else ImeAction.Done),
            onKeyboardAction = { session.finishEditing() },
            lineLimits = if (field.multiline) TextFieldLineLimits.Default else TextFieldLineLimits.SingleLine,
            decorator = { text ->
                Box(contentAlignment = if (field.multiline) Alignment.TopStart else Alignment.CenterStart) { text() }
            },
        )
    }
}

@Composable
private fun FieldChoices(
    session: InkSession,
    editor: FieldEditor,
) {
    val g = session.canvas.geometry ?: return
    Box(Modifier.at(g.onScreen(editor.page, editor.field.rect, session.canvas.view), isFixed = true)) {
        DropdownMenu(expanded = true, onDismissRequest = session::finishEditing) {
            for (option in editor.field.options) {
                val picked = option == editor.field.value
                DropdownMenuItem(
                    text = { Text(option, fontWeight = if (picked) FontWeight.Bold else null) },
                    onClick = {
                        editor.state.setTextAndPlaceCursorAtEnd(option)
                        session.finishEditing()
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NoteSheet(
    session: InkSession,
    editor: NoteEditor,
) {
    val context = LocalContext.current
    val changed =
        editor.annot?.modified?.takeIf { it > 0 }?.let {
            DateUtils.formatDateTime(context, it, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME)
        }
    val focus = remember(editor) { FocusRequester() }
    LaunchedEffect(editor) { if (editor.annot == null) focus.requestFocus() }
    ModalBottomSheet(
        onDismissRequest = session::finishEditing,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 24.dp), Arrangement.spacedBy(12.dp)) {
            Text(
                if (changed == null) stringResource(R.string.ink_note) else stringResource(R.string.note_changed, changed),
                style = MaterialTheme.typography.titleMedium,
            )
            OutlinedTextField(
                state = editor.state,
                // 자판이 떠서 자리가 모자라면 칸이 줄고 아래 단추는 남음
                modifier = Modifier.weight(1f, fill = false).fillMaxWidth().focusRequester(focus),
                readOnly = !editor.editable,
                label = { Text(stringResource(R.string.note_field)) },
                lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 4, maxHeightInLines = 10),
            )
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.End)) {
                if (editor.annot != null && editor.editable) {
                    TextButton(onClick = session::deleteNote) { Text(stringResource(R.string.ink_delete)) }
                }
                Button(onClick = session::finishEditing) { Text(stringResource(R.string.action_done)) }
            }
        }
    }
}

/** 쓰는 칸이 화면 자판이나 아래 도구에 가리거나 화면 아래로 나가면 쪽 판을 올림. [top]은 화면 안에 남김 */
private fun PageCanvasState.reveal(
    top: Float,
    bottom: Float,
) {
    val hidden = bottom - ((geometry ?: return).viewportHeight - room.bottom)
    if (hidden <= 0) return
    transform(Offset(0f, -minOf(hidden, top.coerceAtLeast(0f))), 1f, Offset.Zero)
    settle()
}

/** 화면의 [box] 자리에 둠. [isFixed]가 거짓이면 폭은 [box]까지, 높이는 내용만큼 늘어남 */
private fun Modifier.at(
    box: Rect,
    isFixed: Boolean,
) = layout { measurable, constraints ->
    val width = box.width.roundToInt()
    val height = box.height.roundToInt()
    val least = NEW_WIDTH.roundToPx()
    val placeable = measurable.measure(if (isFixed) Constraints(width, width, height) else Constraints(least, maxOf(least, width)))
    layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(box.left.roundToInt(), box.top.roundToInt()) }
}

/** MuPDF의 글 상자 줄 높이(em) */
private const val LINE_HEIGHT = 1.2f
private val NEW_WIDTH = 24.dp
private val EDITOR_GAP = 12.dp
