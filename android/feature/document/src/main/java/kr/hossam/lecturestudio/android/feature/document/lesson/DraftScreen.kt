package kr.hossam.lecturestudio.android.feature.document.lesson

import androidx.activity.compose.LocalActivity
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kr.hossam.lecturestudio.android.core.model.lesson.DraftScene
import kr.hossam.lecturestudio.android.core.model.lesson.DraftStage
import kr.hossam.lecturestudio.android.core.model.lesson.minutesOf
import kr.hossam.lecturestudio.android.core.ui.ActionButton
import kr.hossam.lecturestudio.android.core.ui.DelayedProgressLine
import kr.hossam.lecturestudio.android.core.ui.KeyButton
import kr.hossam.lecturestudio.android.core.ui.MessageHost
import kr.hossam.lecturestudio.android.core.ui.Note
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.feature.document.BehindStatusBar
import kr.hossam.lecturestudio.android.feature.document.DocumentFrame
import kr.hossam.lecturestudio.android.feature.document.DocumentHost
import kr.hossam.lecturestudio.android.feature.document.MenuTitle
import kr.hossam.lecturestudio.android.feature.document.OpenFailedPane
import kr.hossam.lecturestudio.android.feature.document.isLight
import kr.hossam.lecturestudio.android.feature.document.look.DocumentBars
import kr.hossam.lecturestudio.android.feature.document.look.Floats
import kr.hossam.lecturestudio.android.feature.document.look.bottomInset
import kr.hossam.lecturestudio.android.feature.document.look.clearOf
import kr.hossam.lecturestudio.android.feature.document.organize.HelpItem
import kr.hossam.lecturestudio.android.feature.document.organize.MenuItem
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** 대본 확인 화면(docs/DRAFT.md): 장면마다 판서를 다 그린 화면과 대본의 문장. 초안의 글은 글로만 보임 */
@Composable
fun DraftScreen(
    viewModel: DraftViewModel,
    host: DocumentHost,
) {
    val activity = LocalActivity.current
    LifecycleStartEffect(viewModel) { onStopOrDispose { if (activity?.isChangingConfigurations != true) viewModel.savePlace() } }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(viewModel, owner) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.watch() } }
    val snackbar = remember { SnackbarHostState() }
    LessonEvents(viewModel.events, snackbar, host.onLeave)
    val close = { viewModel.leave(null) }
    val load = viewModel.load
    val floats = remember { Floats() }
    val bars =
        DocumentBars(
            host,
            viewModel.name,
            note = (load as? DraftLoad.Ready)?.let { stringResource(R.string.draft_note, it.draft.scenes.size) },
            onHome = host.onHome ?: close,
            kit = null,
            sideOpen = false,
            onSide = null,
            onFind = null,
            save = null,
            // 필통이 없는 막대에는 자리가 없어 아래의 머리에 둠
            more = null,
            pages = null,
            onEndFull = {},
        )
    DocumentFrame(bars, floats, full = false, bare = false, hasBanner = false, banners = {}) {
        when (load) {
            DraftLoad.Checking -> Checking(R.string.draft_checking, floats)
            is DraftLoad.Lost ->
                OpenFailedPane(
                    floats,
                    load.error,
                    onRemove = {
                        viewModel.removeFromRecent()
                        close()
                    },
                    onFindAgain = host.onPickFile,
                )
            DraftLoad.NeedsFolder ->
                FolderPane(viewModel.uri, R.string.draft_folder_note, floats, viewModel::pickFolder) {
                    item { LookOnly(viewModel) }
                }
            is DraftLoad.Refused -> Telling(R.string.draft_refused, load.why, emptyList(), floats)
            is DraftLoad.Unread -> Telling(R.string.draft_unread, stringResource(R.string.draft_unread_note), load.faults, floats)
            is DraftLoad.Ready -> DraftContent(viewModel, load, host, floats)
        }
        MessageHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = floats.lift()))
    }
    DraftAsks(viewModel)
    DraftWritings(viewModel)
}

@Composable
private fun Telling(
    @StringRes title: Int,
    note: String,
    faults: List<String>,
    floats: Floats,
) = PlainPane(floats) {
    item { PaneTitle(stringResource(title)) }
    item { Note(note) }
    items(faults) { Text("· $it") }
}

@Composable
private fun MoreMenu(
    viewModel: DraftViewModel,
    host: DocumentHost,
) = Box {
    var open by remember { mutableStateOf(false) }
    ActionButton(R.drawable.ic_more, R.string.action_more) { open = true }
    DropdownMenu(open, onDismissRequest = { open = false }) {
        val close = { open = false }
        MenuTitle(viewModel.name)
        MenuItem(R.drawable.ic_close, stringResource(R.string.close_document), close) { viewModel.leave(null) }
        HorizontalDivider()
        MenuItem(R.drawable.ic_settings, stringResource(R.string.action_settings), close, onClick = host.onSettings)
        HelpItem(close)
        MenuItem(R.drawable.ic_feedback, stringResource(R.string.fb_title), close, onClick = host.onFeedback)
    }
}

/** 넓으면 목록과 화면, 문장을 나란히 두고, 좁으면 화면 아래에 문장을 둠. 폰처럼 작은 화면에서는 위의 것도 문장과 함께 밀림 */
@Composable
private fun DraftContent(
    viewModel: DraftViewModel,
    ready: DraftLoad.Ready,
    host: DocumentHost,
    floats: Floats,
) {
    val back = MaterialTheme.colorScheme.surface
    BehindStatusBar(floats, setOf(back.isLight), sideOpen = false)
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(back)
            .clearOf(floats)
            .padding(bottom = bottomInset()),
    ) {
        val isWide = maxWidth >= WIDE
        val isSmall = maxHeight < LOW || maxWidth < NARROW
        val ratio =
            ready.opened.lesson
                ?.video
                ?.run { width.toFloat() / height } ?: 1f
        val high = minOf(maxWidth / ratio, maxHeight * PICTURE_PART)
        val head = @Composable { DraftHead(viewModel, ready, host) }
        Column {
            if (!isSmall) {
                head()
                HorizontalDivider()
            }
            val list = @Composable { width: Modifier -> SceneList(viewModel, ready, width.fillMaxHeight()) }
            val picture = @Composable { room: Modifier -> Picture(viewModel, ready, room) }
            val sentences = @Composable { room: Modifier -> Sentences(viewModel, ready, room, head.takeIf { isSmall }) }
            when {
                ready.draft.scenes.isEmpty() -> {
                    if (isSmall) head()
                    Empty(Modifier.weight(1f))
                }
                isWide ->
                    Row(Modifier.weight(1f)) {
                        if (!isSmall) {
                            list(Modifier.width(LIST_WIDTH))
                            VerticalDivider()
                        }
                        Column(Modifier.weight(1f)) {
                            picture(Modifier.weight(1f).fillMaxWidth())
                            SceneKeys(viewModel, ready)
                        }
                        VerticalDivider()
                        sentences(Modifier.width(SENTENCES_WIDTH).fillMaxHeight())
                    }
                else -> {
                    picture(Modifier.fillMaxWidth().height(high))
                    SceneKeys(viewModel, ready)
                    HorizontalDivider()
                    sentences(Modifier.weight(1f).fillMaxWidth())
                }
            }
        }
        if (!viewModel.idle) DelayedProgressLine(progress = null)
    }
}

@Composable
private fun Empty(modifier: Modifier) =
    Column(modifier.fillMaxWidth().padding(32.dp), Arrangement.spacedBy(8.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        PaneTitle(stringResource(R.string.draft_empty))
        Note(stringResource(R.string.draft_empty_note))
    }

// ---------- 초안 전체 ----------

@Composable
private fun DraftHead(
    viewModel: DraftViewModel,
    ready: DraftLoad.Ready,
    host: DocumentHost,
) = Column(Modifier.fillMaxWidth().padding(start = 16.dp, top = 4.dp, end = 8.dp, bottom = 4.dp)) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.padding(end = 16.dp)) {
            Stages(ready.stage)
            Text(summaryOf(ready), fontSize = 13.sp)
        }
        Keys(viewModel, viewModel.editor, ready) { MoreMenu(viewModel, host) }
    }
    if (viewModel.editor == null && !viewModel.inPlace) LookOnly(viewModel)
    if (viewModel.outside) {
        Told {
            Text(stringResource(R.string.draft_outside), Modifier.weight(1f), fontSize = 13.sp)
            TextButton({ viewModel.ask(DraftAsk.Reread) }) { Text(stringResource(R.string.draft_reread)) }
        }
    }
    Standing(viewModel, ready)
    val (errors, warnings) = ready.opened.faultsOf(null)
    val wrong = ready.standing?.wrong?.takeIf { errors.isEmpty() }
    Faults(errors + listOfNotNull(wrong), warnings)
}

@Composable
private fun Stages(now: DraftStage) {
    val said = stringResource(R.string.draft_stages) + ": " + now.said
    FlowRow(
        Modifier.padding(vertical = 4.dp).semantics(mergeDescendants = true) { contentDescription = said },
        Arrangement.spacedBy(4.dp),
        Arrangement.spacedBy(4.dp),
    ) {
        for (stage in DraftStage.entries) {
            val isNow = stage == now
            Text(
                stage.said,
                Modifier
                    .background(if (isNow) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainer)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                color = if (isNow) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
                fontWeight = if (isNow) FontWeight.SemiBold else null,
            )
        }
    }
}

@Composable
private fun summaryOf(ready: DraftLoad.Ready): String {
    val draft = ready.draft
    val some = { count: Int, text: Int -> if (count > 0) text to count else null }
    val counts =
        listOfNotNull(
            R.string.draft_unsure to draft.unsure,
            R.string.draft_cited to draft.cited,
            some(draft.notes, R.string.draft_notes),
            some(ready.opened.errors.size, R.string.draft_errors),
            some(ready.opened.warnings.size, R.string.draft_warnings),
        ).map { (text, count) -> stringResource(text, count) }
    val size =
        listOf(stringResource(R.string.draft_scenes, draft.scenes.size), stringResource(R.string.draft_about, minutesOf(draft.aboutMs)))
    return (size + counts).joinToString(" · ")
}

@Composable
private fun Keys(
    viewModel: DraftViewModel,
    editor: DraftViewModel.Editor?,
    ready: DraftLoad.Ready,
    more: @Composable () -> Unit,
) = Column(horizontalAlignment = Alignment.End) {
    val idle = viewModel.idle
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (editor != null) {
            ActionButton(R.drawable.ic_undo, R.string.ink_undo, enabled = idle && editor.canUndo, onClick = editor::undo)
            ActionButton(R.drawable.ic_redo, R.string.ink_redo, enabled = idle && editor.canRedo, onClick = editor::redo)
            TextButton({ viewModel.save() }, enabled = idle && editor.isDirty) { Text(stringResource(R.string.save_action)) }
            Button(viewModel::askApprove, enabled = idle && ready.approvable) {
                Text(stringResource(if (ready.approved) R.string.draft_approved else R.string.draft_approve))
            }
        }
        more()
    }
    if (editor != null && ready.opened.errors.isNotEmpty()) Note(stringResource(R.string.draft_approve_needs))
}

/** 고치지도 승인하지도 못하는 까닭 */
@Composable
private fun LookOnly(viewModel: DraftViewModel) =
    Told {
        val context = LocalContext.current
        val settings = viewModel.accessSettings
        val why =
            when {
                viewModel.isOld -> R.string.draft_look_only_old
                settings != null -> R.string.draft_look_only
                else -> R.string.draft_look_only_here
            }
        Text(stringResource(why), Modifier.weight(1f), fontSize = 13.sp)
        if (settings != null) TextButton({ context.startActivity(settings) }) { Text(stringResource(R.string.draft_access)) }
    }

@Composable
private fun Standing(
    viewModel: DraftViewModel,
    ready: DraftLoad.Ready,
) {
    val approval = ready.standing?.approval ?: return
    val changes = ready.changes ?: return
    val at = remember(approval.at) { WHEN.format(Instant.ofEpochMilli(approval.at).atZone(ZoneId.systemDefault())) }
    Told {
        Column(Modifier.weight(1f)) {
            Text(
                if (ready.approved) {
                    stringResource(R.string.draft_approved_at, at)
                } else {
                    stringResource(R.string.draft_changed_since, at, changes.scenes.size)
                },
                fontSize = 13.sp,
            )
            changes.whole.forEach { Text("· $it", fontSize = 13.sp) }
        }
        if (changes.scenes.isNotEmpty()) {
            Row(
                Modifier
                    .toggleable(viewModel.onlyChanged, role = Role.Checkbox) { viewModel.onlyChanged = it }
                    .heightIn(min = TOUCH)
                    .padding(horizontal = 8.dp),
                Arrangement.spacedBy(8.dp),
                Alignment.CenterVertically,
            ) {
                Checkbox(viewModel.onlyChanged, onCheckedChange = null)
                Text(stringResource(R.string.draft_only_changed), fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun Told(content: @Composable RowScope.() -> Unit) =
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically,
        content,
    )

@Composable
internal fun Faults(
    errors: List<String>,
    warnings: List<String>,
) = Column {
    errors.forEach { Text("· $it", color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
    warnings.forEach { Note("· $it") }
}

// ---------- 장면 ----------

/** 목록에 보일 장면의 차례 */
private fun DraftViewModel.listed(ready: DraftLoad.Ready): List<Int> =
    ready.draft.scenes.indices
        .filter { !onlyChanged || ready.isChanged(it) }

private fun DraftLoad.Ready.isChanged(scene: Int) = draft.scenes[scene].id in changes?.scenes.orEmpty()

/** 「3. 챕터」. 챕터가 없으면 id */
private fun DraftLoad.Ready.titleOf(scene: Int): String {
    val chapter =
        opened.lesson
            ?.scenes
            ?.getOrNull(scene)
            ?.chapter
    return "${scene + 1}. ${chapter ?: draft.scenes[scene].id}"
}

@Composable
private fun SceneList(
    viewModel: DraftViewModel,
    ready: DraftLoad.Ready,
    modifier: Modifier,
) {
    val listed = viewModel.listed(ready)
    val state = rememberLazyListState()
    LaunchedEffect(viewModel.scene) {
        val at = listed.indexOf(viewModel.scene)
        if (at >= 0 && state.layoutInfo.visibleItemsInfo.none { it.index == at }) state.scrollToItem(at)
    }
    LazyColumn(modifier, state) {
        items(listed) { at -> SceneRow(ready, at, at == viewModel.scene, Modifier.fillMaxWidth()) { viewModel.goTo(at) } }
    }
}

@Composable
private fun SceneRow(
    ready: DraftLoad.Ready,
    at: Int,
    selected: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) = Column(
    modifier
        .selectable(selected, onClick = onClick)
        .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
        .heightIn(min = TOUCH)
        .padding(horizontal = 16.dp, vertical = 10.dp),
) {
    val scene = ready.draft.scenes[at]
    val isWrong =
        ready.opened
            .faultsOf(scene.id)
            .first
            .isNotEmpty()
    // 고른 줄의 바탕에서는 빨간 글이 읽히지 않음
    val plain = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface
    val color = if (isWrong && !selected) MaterialTheme.colorScheme.error else plain
    Text(ready.titleOf(at), color = color, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    scene.sentences.firstOrNull()?.let { Text(it.text, color = plain, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    val about = aboutOf(ready, at, scene)
    if (about.isNotEmpty()) Text(about, color = color, fontSize = 12.sp)
}

/** 「3쪽 · 바뀜 · 오류 1」 */
@Composable
private fun aboutOf(
    ready: DraftLoad.Ready,
    at: Int,
    scene: DraftScene,
): String {
    val page =
        ready.opened.lesson
            ?.scenes
            ?.getOrNull(at)
            ?.page ?: 0
    val (errors, warnings) = ready.opened.faultsOf(scene.id)
    return listOfNotNull(
        if (page > 0) stringResource(R.string.draft_page, page) else null,
        if (ready.isChanged(at)) stringResource(R.string.draft_changed) else null,
        if (errors.isNotEmpty()) stringResource(R.string.draft_scene_errors, errors.size) else null,
        if (warnings.isNotEmpty()) stringResource(R.string.draft_scene_warnings, warnings.size) else null,
        if (scene.note != null) stringResource(R.string.draft_has_note) else null,
    ).joinToString(" · ")
}

/** 앞뒤 장면으로 가고 장면을 고름. 바뀐 장면만 볼 때는 그 사이에서만 옮김 */
@Composable
private fun SceneKeys(
    viewModel: DraftViewModel,
    ready: DraftLoad.Ready,
) = Row(Modifier.fillMaxWidth(), Arrangement.Center, Alignment.CenterVertically) {
    val listed = viewModel.listed(ready)
    val scene = viewModel.scene
    val key = @Composable { sign: String, label: Int, next: Int? ->
        KeyButton(stringResource(label), enabled = next != null, onClick = { next?.let(viewModel::goTo) }) {
            Text(sign, fontSize = 22.sp)
        }
    }
    key("‹", R.string.lesson_previous, listed.lastOrNull { it < scene })
    Box(Modifier.weight(1f, fill = false)) {
        var open by remember { mutableStateOf(false) }
        KeyButton(stringResource(R.string.lesson_scenes), onClick = { open = true }) {
            Text(ready.titleOf(scene), Modifier.padding(horizontal = 12.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            for (at in listed) {
                DropdownMenuItem(
                    text = {
                        val about = aboutOf(ready, at, ready.draft.scenes[at])
                        Column {
                            Text(ready.titleOf(at), fontWeight = if (at == scene) FontWeight.SemiBold else null)
                            if (about.isNotEmpty()) Note(about)
                        }
                    },
                    onClick = {
                        open = false
                        viewModel.goTo(at)
                    },
                )
            }
        }
    }
    key("›", R.string.lesson_next, listed.firstOrNull { it > scene })
}

/** 판서까지 다 그린 장면의 화면 */
@Composable
private fun Picture(
    viewModel: DraftViewModel,
    ready: DraftLoad.Ready,
    modifier: Modifier,
) = Box(modifier.background(MaterialTheme.colorScheme.surfaceDim).padding(8.dp), Alignment.Center) {
    if (viewModel.unseen) {
        Text(stringResource(R.string.draft_no_picture), Modifier.padding(24.dp), textAlign = TextAlign.Center)
        return@Box
    }
    val video = ready.opened.lesson?.video ?: return@Box
    val said = stringResource(R.string.draft_picture, viewModel.scene + 1)
    Canvas(Modifier.fillMaxSize().semantics { contentDescription = said }) {
        val seen = viewModel.seen ?: return@Canvas
        val scale = minOf(size.width / video.width, size.height / video.height)
        withTransform({
            translate((size.width - video.width * scale) / 2, (size.height - video.height * scale) / 2)
            scale(scale, scale, Offset.Zero)
        }) {
            clipRect(right = video.width.toFloat(), bottom = video.height.toFloat()) {
                seen.picture.draw(drawContext.canvas.nativeCanvas, seen.t)
            }
        }
    }
}

private val WHEN = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(Locale.KOREA)

/** 손가락으로 누르는 자리의 높이 */
internal val TOUCH = 48.dp
private val WIDE = 840.dp
private val NARROW = 600.dp
private val LOW = 480.dp
private val LIST_WIDTH = 220.dp
private val SENTENCES_WIDTH = 420.dp

/** 세로 화면에서 그림이 쓰는 가장 큰 높이 */
private const val PICTURE_PART = 0.4f
