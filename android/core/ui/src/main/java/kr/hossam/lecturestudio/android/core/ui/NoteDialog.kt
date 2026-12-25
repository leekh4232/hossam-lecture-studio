package kr.hossam.lecturestudio.android.core.ui

import android.graphics.Paint
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kr.hossam.lecturestudio.android.core.model.NoteKind
import kr.hossam.lecturestudio.android.core.model.NoteMark
import kr.hossam.lecturestudio.android.core.model.NotePage
import kr.hossam.lecturestudio.android.core.model.NoteSize
import kr.hossam.lecturestudio.android.core.model.NoteStyle
import kr.hossam.lecturestudio.android.core.model.Pt
import kr.hossam.lecturestudio.android.core.model.draw
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/** 첫 화면의 「새 노트」. [onMake]는 고른 노트와 파일 이름을 받음 */
@Composable
fun NewNoteDialog(
    first: NoteStyle,
    onCancel: () -> Unit,
    onMake: (NotePage, String) -> Unit,
) {
    var page by rememberNotePage(first)
    // 고치기 전에는 고른 노트를 따라 바뀜
    var typed by rememberSaveable { mutableStateOf<String?>(null) }
    val name = typed ?: "${stringResource(page.style.kind.label)} ${page.fileStamp(LocalDate.now())}.pdf"
    InputDialog(
        title = stringResource(R.string.note_new),
        onDismiss = onCancel,
        confirm = {
            Button(onClick = { onMake(page, name) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.note_make)) }
        },
        spacing = SPACING,
    ) {
        NoteFields(page) { page = it }
        OutlinedTextField(
            value = name,
            onValueChange = { typed = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.note_name)) },
            singleLine = true,
        )
    }
}

/** 열어 둔 PDF의 「노트 쪽 추가」 */
@Composable
fun NoteDialog(
    first: NoteStyle,
    onCancel: () -> Unit,
    onAdd: (NotePage) -> Unit,
) {
    var page by rememberNotePage(first)
    InputDialog(
        title = stringResource(R.string.note_insert_title),
        onDismiss = onCancel,
        confirm = { Button(onClick = { onAdd(page) }) { Text(stringResource(R.string.note_insert_action)) } },
        spacing = SPACING,
    ) { NoteFields(page) { page = it } }
}

/** 처음에는 마지막에 고른 [first]와 오늘 날짜 */
@Composable
private fun rememberNotePage(first: NoteStyle): MutableState<NotePage> =
    rememberSaveable(stateSaver = NotePageSaver) { mutableStateOf(NotePage(first, LocalDate.now().toEpochDay())) }

private val NotePageSaver =
    listSaver<NotePage, Any>(
        save = { (style, day) -> listOf(style.kind.name, style.wide, style.mondayFirst, style.size.name, day) },
        restore = { (kind, wide, mondayFirst, size, day) ->
            NotePage(
                NoteStyle(NoteKind.valueOf(kind as String), wide as Boolean, mondayFirst as Boolean, NoteSize.valueOf(size as String)),
                day as Long,
            )
        },
    )

@Composable
private fun NoteFields(
    page: NotePage,
    onChange: (NotePage) -> Unit,
) {
    val style = page.style
    val restyle = { next: NoteStyle -> onChange(page.copy(style = next)) }
    FlowRow(
        Modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (kind in NoteKind.entries) {
            val next = style.copy(kind = kind)
            NoteTile(page.copy(style = next), selected = kind == style.kind) { restyle(next) }
        }
    }
    Field(R.string.note_size) {
        Pill(NoteSize.A4.label, style.size == NoteSize.A4) { restyle(style.copy(size = NoteSize.A4)) }
        // 영상과 화면에 맞춘 크기라 가로형으로 시작함
        Pill(NoteSize.SCREEN.label, style.size == NoteSize.SCREEN) { restyle(style.copy(size = NoteSize.SCREEN, wide = true)) }
    }
    Field(R.string.note_direction) {
        Pill(R.string.note_tall, !style.wide) { restyle(style.copy(wide = false)) }
        Pill(R.string.note_wide, style.wide) { restyle(style.copy(wide = true)) }
    }
    val size = stringResource(style.size.label)
    val direction = stringResource(if (style.wide) R.string.note_wide else R.string.note_tall)
    val name = stringResource(style.kind.label)
    if (!style.kind.isPlanner) {
        Text(stringResource(R.string.note_result, size, direction, name))
        return
    }
    Field(R.string.note_date) { DateButton(page.date) { onChange(page.copy(day = it.toEpochDay())) } }
    Field(R.string.note_week_start) {
        Pill(R.string.note_sunday, !style.mondayFirst) { restyle(style.copy(mondayFirst = false)) }
        Pill(R.string.note_monday, style.mondayFirst) { restyle(style.copy(mondayFirst = true)) }
    }
    Text(stringResource(R.string.note_result_dated, size, direction, name, page.title.orEmpty()))
}

@Composable
private fun Field(
    @StringRes label: Int,
    content: @Composable () -> Unit,
) = FlowRow(
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    itemVerticalAlignment = Alignment.CenterVertically,
) {
    Note(stringResource(label))
    content()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateButton(
    date: LocalDate,
    onPick: (LocalDate) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }) {
        Text(stringResource(R.string.s1_opened_date_year, date.year, date.monthValue, date.dayOfMonth))
    }
    if (!open) return
    // 달력은 날짜를 UTC 자정의 밀리초로 주고받음
    val state = rememberDatePickerState(initialSelectedDateMillis = TimeUnit.DAYS.toMillis(date.toEpochDay()))
    DatePickerDialog(
        onDismissRequest = { open = false },
        confirmButton = {
            TextButton(
                onClick = {
                    state.selectedDateMillis?.let { onPick(LocalDate.ofEpochDay(TimeUnit.MILLISECONDS.toDays(it))) }
                    open = false
                },
            ) { Text(stringResource(R.string.note_date_pick)) }
        },
        dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.action_cancel)) } },
    ) {
        // 낮은 화면에서도 달력 끝까지 닿게 함
        DatePicker(state, Modifier.verticalScroll(rememberScrollState()))
    }
}

@Composable
private fun NoteTile(
    page: NotePage,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    val frame = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
    Column(
        Modifier
            .clip(shape)
            .border(2.dp, frame, shape)
            .selectable(selected, role = Role.RadioButton, onClick = onSelect)
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.size(PICTURE), Alignment.Center) { NotePicture(page) }
        Text(stringResource(page.style.kind.label), fontSize = 13.sp)
    }
}

/** 만들 쪽의 작은 그림. 플래너가 아니면 칸과 줄이 보이게 왼쪽 위만 크게 그림 */
@Composable
private fun NotePicture(page: NotePage) {
    val sheet = remember(page) { page.draw() }
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val ratio = sheet.size.width / sheet.size.height
    Canvas(Modifier.aspectRatio(ratio).border(1.dp, MaterialTheme.colorScheme.outlineVariant).clipToBounds()) {
        val scale = size.width / sheet.size.width * if (page.style.kind.isPlanner) 1f else CLOSE_UP
        for (mark in sheet.marks) drawMark(mark, scale, paint)
    }
}

private fun DrawScope.drawMark(
    mark: NoteMark,
    scale: Float,
    paint: Paint,
) {
    val color = Color(OPAQUE or mark.color)

    fun place(at: Pt) = Offset(at.x * scale, at.y * scale)
    when (mark) {
        is NoteMark.Fill ->
            drawRect(color, place(Pt(mark.area.left, mark.area.top)), Size(mark.area.width * scale, mark.area.height * scale))
        is NoteMark.Line -> drawLine(color, place(mark.from), place(mark.to), (mark.width * scale).coerceAtLeast(1f))
        is NoteMark.Dot -> drawCircle(color, (mark.radius * scale).coerceAtLeast(1f), place(mark.at))
        is NoteMark.Label -> {
            val at = place(mark.at)
            paint.color = color.toArgb()
            paint.textSize = mark.size * scale
            paint.textAlign = if (mark.centered) Paint.Align.CENTER else Paint.Align.LEFT
            drawContext.canvas.nativeCanvas.drawText(mark.text, at.x, at.y, paint)
        }
    }
}

private val NoteKind.label: Int
    @StringRes get() =
        when (this) {
            NoteKind.BLANK -> R.string.note_blank
            NoteKind.LINED -> R.string.note_lined
            NoteKind.GRID -> R.string.note_grid
            NoteKind.DOTS -> R.string.note_dots
            NoteKind.LEGAL -> R.string.note_legal
            NoteKind.MONTH -> R.string.note_month
            NoteKind.WEEK -> R.string.note_week
        }

private val NoteSize.label: Int
    @StringRes get() =
        when (this) {
            NoteSize.A4 -> R.string.note_a4
            NoteSize.SCREEN -> R.string.note_screen
        }

private val SPACING = 12.dp
private val PICTURE = 88.dp

/** 플래너가 아닌 노트의 그림을 키우는 배율 */
private const val CLOSE_UP = 2.5f
private const val OPAQUE = 0xFF000000.toInt()
