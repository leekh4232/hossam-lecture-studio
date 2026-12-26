package kr.hossam.lecturestudio.android.feature.document.lesson

import android.net.Uri
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kr.hossam.lecturestudio.android.core.ui.ActionButton
import kr.hossam.lecturestudio.android.core.ui.DelayedProgressLine
import kr.hossam.lecturestudio.android.core.ui.MessageHost
import kr.hossam.lecturestudio.android.core.ui.Note
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.feature.document.BehindStatusBar
import kr.hossam.lecturestudio.android.feature.document.DocumentFrame
import kr.hossam.lecturestudio.android.feature.document.DocumentHost
import kr.hossam.lecturestudio.android.feature.document.LookFloats
import kr.hossam.lecturestudio.android.feature.document.MenuTitle
import kr.hossam.lecturestudio.android.feature.document.OpenFailedPane
import kr.hossam.lecturestudio.android.feature.document.ink.InkLayer
import kr.hossam.lecturestudio.android.feature.document.ink.looseToolKit
import kr.hossam.lecturestudio.android.feature.document.ink.onKey
import kr.hossam.lecturestudio.android.feature.document.ink.turnOf
import kr.hossam.lecturestudio.android.feature.document.isLight
import kr.hossam.lecturestudio.android.feature.document.look.DocumentBars
import kr.hossam.lecturestudio.android.feature.document.look.Floats
import kr.hossam.lecturestudio.android.feature.document.look.clearOf
import kr.hossam.lecturestudio.android.feature.document.look.lowers
import kr.hossam.lecturestudio.android.feature.document.organize.HelpItem
import kr.hossam.lecturestudio.android.feature.document.organize.MenuItem
import kr.hossam.lecturestudio.android.feature.document.save.DocumentEvent

/** 강의 파일의 화면: 영상의 그림과 그 위의 사람 판서, 아래의 재생 막대 */
@Composable
fun LessonScreen(
    viewModel: LessonViewModel,
    host: DocumentHost,
) {
    val activity = LocalActivity.current
    // 화면을 돌리거나 창 크기를 바꿀 때는 재생을 이어 감
    LifecycleStartEffect(viewModel) { onStopOrDispose { if (activity?.isChangingConfigurations != true) viewModel.onStop() } }
    val snackbar = remember { SnackbarHostState() }
    LessonEvents(viewModel.events, snackbar, host.onLeave)
    val close = { viewModel.leave(null) }
    val load = viewModel.load
    val ready = load as? LessonLoad.Ready
    var fullPage by rememberSaveable { mutableStateOf(false) }
    var making by rememberSaveable { mutableStateOf(false) }
    val editor = viewModel.editor
    val full = fullPage && ready != null && editor == null
    val floats = remember { Floats() }
    val bars =
        DocumentBars(
            host,
            viewModel.name,
            note = ready?.let { stringResource(R.string.lesson_note, it.opened.times.scenes.size) },
            onHome = host.onHome ?: close,
            kit = if (ready != null) looseToolKit(viewModel.ink) else null,
            sideOpen = false,
            onSide = null,
            onFind = null,
            save = null,
            more = { MoreMenu(viewModel, host, ready != null, onFull = { fullPage = true }, onMake = { making = true }) },
            pages = null,
            onEndFull = { fullPage = false },
        )
    DocumentFrame(bars, floats, full, bare = editor != null, topBar = {
        if (editor !=
            null
        ) {
            EditBar(viewModel, editor)
        }
    }, hasBanner = false, banners = {}) {
        when (load) {
            LessonLoad.Checking -> Checking(R.string.lesson_checking, floats)
            is LessonLoad.Lost ->
                OpenFailedPane(
                    floats,
                    load.error,
                    onRemove = {
                        viewModel.removeFromRecent()
                        close()
                    },
                    onFindAgain = host.onPickFile,
                )
            LessonLoad.NeedsFolder -> FolderPane(viewModel.uri, R.string.lesson_folder_note, floats, viewModel::pickFolder)
            is LessonLoad.Faulty -> FaultPane(load.faults, floats, viewModel::check)
            is LessonLoad.Ready -> LessonContent(viewModel, load, bars, floats, full, onMake = { making = true })
        }
        MessageHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = floats.lift()))
    }
    EditAsks(viewModel)
    BackHandler(editor != null, viewModel::endEdit)
    if (making) MakeDialog(onClose = { making = false }, onMake = viewModel::make)
}

@Composable
internal fun LessonEvents(
    events: Flow<DocumentEvent>,
    snackbar: SnackbarHostState,
    onLeave: (String?) -> Unit,
) {
    val resources = LocalResources.current
    val currentOnLeave by rememberUpdatedState(onLeave)
    LaunchedEffect(events) {
        events.collect { event ->
            when (event) {
                is DocumentEvent.Say -> launch { snackbar.showSnackbar(resources.getString(event.text)) }
                is DocumentEvent.Leave -> currentOnLeave(event.to)
                // 나머지는 다른 문서에서만 옴
                else -> Unit
            }
        }
    }
}

@Composable
private fun LessonContent(
    viewModel: LessonViewModel,
    ready: LessonLoad.Ready,
    bars: DocumentBars,
    floats: Floats,
    full: Boolean,
    onMake: () -> Unit,
) {
    val playing by ready.player.playing.collectAsStateWithLifecycle()
    LaunchedEffect(playing) {
        // 올라온 필통은 그림의 아래와 자막을 가림
        if (playing) floats.low = true
        while (playing) withFrameNanos { viewModel.show() }
        viewModel.show()
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    BehindStatusBar(floats, setOf(MaterialTheme.colorScheme.surfaceDim.isLight), sideOpen = false)
    val editor = viewModel.editor
    Column(
        Modifier
            .fillMaxSize()
            .then(if (playing) Modifier.keepScreenOn() else Modifier)
            .onPreviewKeyEvent(viewModel::onKey)
            .focusRequester(focus)
            .focusable(),
    ) {
        if (editor != null) {
            Editing(viewModel, editor, ready, playing, Modifier.weight(1f).fillMaxWidth())
        } else {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                Stage(viewModel, ready, playing, Modifier.clearOf(floats).lowers(floats))
                LookFloats(bars, floats, full, finding = false)
            }
        }
        PlayBar(viewModel, ready, playing, onMake)
    }
}

@Composable
private fun Editing(
    viewModel: LessonViewModel,
    editor: LessonEditor,
    ready: LessonLoad.Ready,
    playing: Boolean,
    modifier: Modifier,
) = EditRoom(
    modifier,
    stage = {
        Stage(viewModel, ready, playing, Modifier)
        if (editor.busy) DelayedProgressLine(progress = null)
    },
    pane = { EditPane(viewModel, editor, ready, Modifier.fillMaxSize()) },
)

/**
 * 장면 편집: 그림과 고치는 판. 가로 화면이면 오른쪽에, 세로 화면이면 아래에 둠.
 * 가로와 세로를 다른 갈래로 그리면 화면을 돌릴 때 판에서 연 창과 적던 글이 사라지므로 크기만 바꿈
 */
@Composable
internal fun EditRoom(
    modifier: Modifier,
    stage: @Composable () -> Unit,
    pane: @Composable () -> Unit,
) = BoxWithConstraints(modifier) {
    val isWide = maxWidth >= maxHeight
    val paneRoom = if (isWide) DpSize(PANE_WIDTH, maxHeight) else DpSize(maxWidth, maxHeight / 2)
    val stageRoom = if (isWide) DpSize(maxWidth - PANE_WIDTH, maxHeight) else paneRoom
    Box(Modifier.size(stageRoom)) { stage() }
    Box(Modifier.align(Alignment.BottomEnd).size(paneRoom)) { pane() }
}

/** 영상의 그림과 사람 판서. 긋는 동안의 선은 맨 위의 판서 층이 그림 */
@Composable
private fun Stage(
    viewModel: LessonViewModel,
    ready: LessonLoad.Ready,
    playing: Boolean,
    modifier: Modifier,
) = Box(modifier.fillMaxSize()) {
    val ink = viewModel.ink
    val editor = viewModel.editor
    val video = ready.opened.lesson!!.video
    Canvas(Modifier.fillMaxSize()) {
        val placed = ink.place(size, video.width, video.height)
        val t = viewModel.shown
        // 자막을 켜고 끄면 같은 시각을 다시 그림
        viewModel.captions
        viewModel.picked
        if (t < 0) return@Canvas
        withTransform({
            translate(placed.left, placed.top)
            scale(placed.scale, placed.scale, Offset.Zero)
        }) {
            clipRect(right = video.width.toFloat(), bottom = video.height.toFloat()) {
                ready.picture.draw(drawContext.canvas.nativeCanvas, t, editor?.held)
                for (line in ink.linesOn(ready.picture.screen)) draw(line)
            }
        }
    }
    if (editor != null) {
        if (!playing) EditLayer(viewModel, editor, ready)
        return@Box
    }
    AndroidView(
        factory = { InkLayer(it, ink) },
        modifier = Modifier.fillMaxSize(),
        update = { it.visibility = if (ink.markup) View.VISIBLE else View.GONE },
    )
    if (!playing) QuizKeys(viewModel, ready)
}

private fun DrawScope.draw(line: LessonLine) {
    val path = Path()
    line.points.forEachIndexed { i, it -> if (i == 0) path.moveTo(it.x, it.y) else path.lineTo(it.x, it.y) }
    // 점 하나로는 그려지지 않음
    if (line.points.size == 1) path.lineTo(line.points[0].x + 0.01f, line.points[0].y)
    val style = line.style
    drawPath(path, Color(OPAQUE or style.color), style.opacity, Stroke(style.width, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** 스페이스로 재생하고 멈추며, 쪽을 넘기는 키로 장면을 옮김. 받아 쓴 키면 참 */
private fun LessonViewModel.onKey(event: KeyEvent): Boolean {
    if (event.key == Key.Spacebar) {
        if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) toggle()
        return true
    }
    step(next = ink.turnOf(event) ?: return editor?.let { onKey(event, it) } ?: ink.onKey(event))
    return true
}

/** 장면 편집의 단축키. 펜의 단축키는 쓰지 않음 */
private fun LessonViewModel.onKey(
    event: KeyEvent,
    editor: LessonEditor,
): Boolean {
    if (event.type != KeyEventType.KeyDown || event.nativeKeyEvent.repeatCount > 0) return false
    val control = event.isCtrlPressed || event.isMetaPressed
    when {
        control && event.key == Key.S -> if (editor.isDirty) save()
        control && (event.key == Key.Y || event.key == Key.Z && event.isShiftPressed) -> editor.redo()
        control && event.key == Key.Z -> editor.undo()
        !control && (event.key == Key.Delete || event.key == Key.Backspace) && editor.step != null -> editor.removeStep()
        else -> return false
    }
    return true
}

@Composable
private fun MoreMenu(
    viewModel: LessonViewModel,
    host: DocumentHost,
    ready: Boolean,
    onFull: () -> Unit,
    onMake: () -> Unit,
) = Box {
    var open by remember { mutableStateOf(false) }
    ActionButton(R.drawable.ic_more, R.string.action_more) { open = true }
    DropdownMenu(open, onDismissRequest = { open = false }) {
        val close = { open = false }
        MenuTitle(viewModel.name)
        if (ready) {
            MenuItem(R.drawable.ic_pen, stringResource(R.string.edit_start_editing), close, onClick = viewModel::edit)
            MenuItem(R.drawable.ic_record, stringResource(R.string.lesson_make), close, onClick = onMake)
            MenuItem(R.drawable.ic_fullscreen, stringResource(R.string.full_start), close, onClick = onFull)
        }
        MenuItem(R.drawable.ic_close, stringResource(R.string.close_document), close) { viewModel.leave(null) }
        HorizontalDivider()
        MenuItem(R.drawable.ic_settings, stringResource(R.string.action_settings), close, onClick = host.onSettings)
        HelpItem(close)
        MenuItem(R.drawable.ic_feedback, stringResource(R.string.fb_title), close, onClick = host.onFeedback)
    }
}

@Composable
internal fun Checking(
    @StringRes text: Int,
    floats: Floats,
) {
    BehindStatusBar(floats, setOf(MaterialTheme.colorScheme.surfaceDim.isLight), sideOpen = false)
    DelayedProgressLine(progress = null)
    Box(Modifier.fillMaxSize(), Alignment.Center) { Note(stringResource(text)) }
}

@Composable
internal fun FolderPane(
    file: Uri,
    @StringRes note: Int,
    floats: Floats,
    onPick: (Uri) -> Unit,
    more: LazyListScope.() -> Unit = {},
) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { if (it != null) onPick(it) }
    PlainPane(floats) {
        item { PaneTitle(stringResource(R.string.lesson_folder)) }
        item { Note(stringResource(note)) }
        item { Button(onClick = { picker.launch(file) }) { Text(stringResource(R.string.lesson_folder_pick)) } }
        more()
    }
}

/** 검사에서 찾은 문제를 모두 보임 */
@Composable
private fun FaultPane(
    faults: List<String>,
    floats: Floats,
    onCheck: () -> Unit,
) = PlainPane(floats) {
    item { PaneTitle(stringResource(R.string.lesson_faults)) }
    item { Note(stringResource(R.string.lesson_faults_note, faults.size)) }
    items(faults) { Text("· $it") }
    item { Button(onClick = onCheck) { Text(stringResource(R.string.lesson_check_again)) } }
}

@Composable
internal fun PaneTitle(text: String) = Text(text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)

@Composable
internal fun PlainPane(
    floats: Floats,
    content: LazyListScope.() -> Unit,
) {
    val back = MaterialTheme.colorScheme.surface
    BehindStatusBar(floats, setOf(back.isLight), sideOpen = false)
    LazyColumn(
        Modifier
            .fillMaxSize()
            .background(back)
            .padding(horizontal = 32.dp)
            .padding(top = 72.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

private val PANE_WIDTH = 360.dp
private const val OPAQUE = 0xFF shl 24
