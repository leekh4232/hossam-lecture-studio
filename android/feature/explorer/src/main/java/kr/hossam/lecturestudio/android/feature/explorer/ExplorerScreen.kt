package kr.hossam.lecturestudio.android.feature.explorer

import android.net.Uri
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import kr.hossam.lecturestudio.android.core.data.files.StorageEntry
import kr.hossam.lecturestudio.android.core.ui.ActionButton
import kr.hossam.lecturestudio.android.core.ui.DelayedProgressLine
import kr.hossam.lecturestudio.android.core.ui.Pill
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.core.ui.SideLayout
import kr.hossam.lecturestudio.android.core.ui.isWide
import kr.hossam.lecturestudio.android.core.ui.sizeText
import java.io.File
import java.util.Date

/**
 * 폴더 트리로 파일 열기. 가로는 왼쪽 트리가 늘 보이고, 세로는 위 막대의 단추로 열고 닫음.
 * 뒤로 가기는 위 폴더가 아니라 앞 화면으로 감. [target]은 마지막으로 본 폴더 대신 보일 폴더의 경로, [onOpen]은 고른 파일의 주소를, [onElsewhere]는 시스템 문서 고르기 창을 맡음
 */
@Composable
fun ExplorerScreen(
    viewModel: ExplorerViewModel,
    target: String?,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onElsewhere: () -> Unit,
) {
    LifecycleStartEffect(viewModel, target) {
        viewModel.refresh(target)
        onStopOrDispose {}
    }
    val wide = isWide()
    var treeOpen by rememberSaveable { mutableStateOf(false) }
    BackHandler(treeOpen && !wide) { treeOpen = false }
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize()) {
            TopBar(onBack, onTree = if (viewModel.granted && !wide) ({ treeOpen = !treeOpen }) else null, onElsewhere)
            Box(
                Modifier
                    .weight(1f)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)),
            ) {
                if (viewModel.granted) {
                    SideLayout(
                        open = wide || treeOpen,
                        onClose = { treeOpen = false },
                        side = { modifier -> Tree(viewModel, modifier, onPicked = { treeOpen = false }) },
                    ) { Folder(viewModel, onOpen) }
                } else {
                    AccessPane(viewModel, onElsewhere)
                }
            }
        }
    }
}

@Composable
private fun TopBar(
    onBack: () -> Unit,
    onTree: (() -> Unit)?,
    onElsewhere: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .height(64.dp)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ActionButton(R.drawable.ic_back, R.string.action_back, onClick = onBack)
        if (onTree != null) ActionButton(R.drawable.ic_side, R.string.files_tree, onClick = onTree)
        Text(
            stringResource(R.string.action_open_file),
            Modifier.weight(1f).padding(horizontal = 4.dp),
            fontSize = 18.sp,
            fontWeight = FontWeight.Medium,
        )
        TextButton(onClick = onElsewhere) { Text(stringResource(R.string.files_elsewhere)) }
    }
}

/** 권한을 켜기 전. 켜지 않아도 시스템 문서 고르기 창으로 열 수 있음 */
@Composable
private fun AccessPane(
    viewModel: ExplorerViewModel,
    onElsewhere: () -> Unit,
) {
    val context = LocalContext.current
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        Alignment.CenterHorizontally,
    ) {
        Icon(painterResource(R.drawable.ic_folder), contentDescription = null, modifier = Modifier.size(48.dp))
        Text(stringResource(R.string.access_open_title), fontSize = 22.sp, textAlign = TextAlign.Center)
        Text(stringResource(R.string.access_open_body), Modifier.widthIn(max = 520.dp), MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = { context.startActivity(viewModel.settingsIntent) }) { Text(stringResource(R.string.access_open)) }
        TextButton(onClick = onElsewhere) { Text(stringResource(R.string.files_elsewhere)) }
    }
}

// ---------- 왼쪽 트리 ----------

@Composable
private fun Tree(
    viewModel: ExplorerViewModel,
    modifier: Modifier,
    onPicked: () -> Unit,
) {
    val rows = viewModel.rows
    val here = viewModel.here
    val list = rememberLazyListState()
    val at = rows.indexOfFirst { it.node == here }
    // 지금 폴더가 화면 밖에 있으면 보이는 데까지 옮김
    LaunchedEffect(here, at >= 0) {
        if (at >= 0 && list.layoutInfo.visibleItemsInfo.none { it.index == at }) list.animateScrollToItem(at)
    }
    LazyColumn(
        modifier.background(MaterialTheme.colorScheme.surfaceContainerLow),
        list,
        contentPadding = PaddingValues(vertical = 8.dp),
    ) {
        items(rows, key = { "${it.node.place.kind} ${it.node.place.folder} ${it.node.folder}" }) { row ->
            TreeItem(row, selected = row.node == here, onToggle = { viewModel.toggle(row.node) }) {
                viewModel.show(row.node.folder, row.node.place)
                onPicked()
            }
        }
    }
}

@Composable
private fun TreeItem(
    row: TreeRow,
    selected: Boolean,
    onToggle: () -> Unit,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val name = if (row.depth == 0) row.node.place.name() else row.node.folder.name
    val color = if (selected) colors.onSecondaryContainer else colors.onSurface
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (selected) colors.secondaryContainer else colors.surfaceContainerLow)
            .selectable(selected, onClick = onClick)
            .heightIn(min = 48.dp)
            // 깊은 폴더도 이름이 보일 자리를 남김
            .padding(start = 16.dp * minOf(row.depth, DEEPEST_INDENT), end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (row.expandable) {
            IconButton(onClick = onToggle) {
                val label = if (row.expanded) R.string.files_collapse else R.string.files_expand
                Icon(
                    painterResource(R.drawable.ic_chevron),
                    contentDescription = stringResource(label, name),
                    modifier = Modifier.size(20.dp).rotate(if (row.expanded) 90f else 0f),
                    tint = color,
                )
            }
        } else {
            Spacer(Modifier.width(48.dp))
        }
        Icon(
            painterResource(R.drawable.ic_folder),
            contentDescription = null,
            tint = if (selected) color else colors.primary,
            modifier = Modifier.size(20.dp),
        )
        Text(name, Modifier.padding(start = 8.dp), color, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Place.name(): String =
    when (kind) {
        PlaceKind.DOWNLOADS -> stringResource(R.string.files_downloads)
        PlaceKind.DOCUMENTS -> stringResource(R.string.files_documents)
        PlaceKind.VOLUME -> label.orEmpty()
    }

// ---------- 오른쪽 목록 ----------

@Composable
private fun Folder(
    viewModel: ExplorerViewModel,
    onOpen: (String) -> Unit,
) {
    val here = viewModel.here ?: return
    val volume = viewModel.volume ?: return
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            ActionButton(R.drawable.ic_back, R.string.files_up, here.folder != volume.folder, Modifier.rotate(90f), viewModel::up)
            Trail(here.folder, volume, Modifier.weight(1f)) { viewModel.show(it) }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Pill(R.string.files_by_name, !viewModel.byDate) { viewModel.sortByDate(false) }
                Pill(R.string.files_by_date, viewModel.byDate) { viewModel.sortByDate(true) }
            }
        }
        when (val content = viewModel.content) {
            FolderContent.Loading -> DelayedProgressLine(progress = null)
            FolderContent.Unreadable -> Message(R.string.files_unreadable)
            is FolderContent.Entries ->
                if (content.list.isEmpty()) {
                    Message(R.string.files_empty)
                } else {
                    Entries(here.folder, content.list) {
                        if (it.isFolder) viewModel.show(it.file) else onOpen(Uri.fromFile(it.file).toString())
                    }
                }
        }
    }
}

/** 지금 자리. 폴더 이름을 누르면 그 폴더로 올라감 */
@Composable
private fun Trail(
    folder: File,
    volume: Place,
    modifier: Modifier,
    onPick: (File) -> Unit,
) {
    val scroll = rememberScrollState()
    LaunchedEffect(folder, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    Row(modifier.horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
        trail(folder, volume.folder).forEachIndexed { i, step ->
            if (i > 0) Icon(painterResource(R.drawable.ic_chevron), contentDescription = null, modifier = Modifier.size(16.dp))
            TextButton(onClick = { onPick(step) }) { Text(if (i == 0) volume.name() else step.name, maxLines = 1) }
        }
    }
}

@Composable
private fun Message(
    @StringRes text: Int,
) = Text(stringResource(text), Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
internal fun Entries(
    folder: File,
    entries: List<StorageEntry>,
    onPick: (StorageEntry) -> Unit,
) {
    val context = LocalContext.current
    val date = remember { DateFormat.getDateFormat(context) }
    val time = remember { DateFormat.getTimeFormat(context) }
    // 폴더를 옮기면 맨 위부터 보임
    val list = remember(folder) { LazyListState() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val oneLine = maxWidth >= ONE_LINE * LocalDensity.current.fontScale
        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(bottom = 24.dp)) {
            items(entries, key = { it.file.name }) { entry ->
                val modified = Date(entry.modifiedAt)
                EntryRow(entry, "${date.format(modified)} ${time.format(modified)}", oneLine) { onPick(entry) }
            }
        }
    }
}

/** [oneLine]이 거짓이면 이름이 보일 자리를 남기려고 고친 때와 크기를 이름 아래에 둠 */
@Composable
private fun EntryRow(
    entry: StorageEntry,
    modified: String,
    oneLine: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 24.dp),
        Arrangement.spacedBy(16.dp),
        Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(if (entry.isFolder) R.drawable.ic_folder else R.drawable.ic_file),
            contentDescription = if (entry.isFolder) stringResource(R.string.files_folder) else null,
            tint = if (entry.isFolder) colors.primary else colors.onSurfaceVariant,
        )
        val size = if (entry.isFolder) "" else sizeText(entry.size)
        Column(Modifier.weight(1f)) {
            Text(entry.file.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!oneLine) {
                Text(
                    listOf(modified, size).filter { it.isNotEmpty() }.joinToString(" · "),
                    color = colors.onSurfaceVariant,
                    fontSize = 13.sp,
                )
            }
        }
        if (!oneLine) return@Row
        Text(modified, color = colors.onSurfaceVariant, fontSize = 13.sp)
        Text(
            size,
            Modifier.width(64.dp),
            color = colors.onSurfaceVariant,
            fontSize = 13.sp,
            textAlign = TextAlign.End,
        )
    }
}

private const val DEEPEST_INDENT = 6

/** 이름, 고친 때, 크기를 한 줄에 두는 가장 좁은 폭(보통 글자 크기에서) */
private val ONE_LINE = 520.dp
