package kr.hossam.lecturestudio.android.feature.home

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import kr.hossam.lecturestudio.android.core.data.bookmark.BookmarkedPage
import kr.hossam.lecturestudio.android.core.model.Look
import kr.hossam.lecturestudio.android.core.ui.ActionButton
import kr.hossam.lecturestudio.android.core.ui.HossamTheme
import kr.hossam.lecturestudio.android.core.ui.KEY_SIZE
import kr.hossam.lecturestudio.android.core.ui.LocalCaseColors
import kr.hossam.lecturestudio.android.core.ui.LocalLook
import kr.hossam.lecturestudio.android.core.ui.NewNoteDialog
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.core.ui.openManual
import kr.hossam.lecturestudio.android.core.ui.shareDocuments
import kr.hossam.lecturestudio.android.core.ui.tape

/**
 * 첫 화면 S1~S3. [onPickFile]은 문서 고르기 창, [onNewNote]는 「새 노트」 단추, [onMade]는 새 노트를 만든 뒤(그 주소), [onOpen]은 최근 카드를 눌렀을 때(URI 문자열).
 * [onOpenAll]은 함께 고른 문서를 탭으로 엶. [usesTabs]가 거짓이고 둘 이상이면 탭을 켜도 되는지 물은 뒤에 부름.
 * [snackbar]는 화면들 위에 뜨는 알림 자리.
 * [onBookmark]는 북마크한 쪽의 문서를 열기 바로 앞에 부름. [opened]는 닫지 않고 둔 문서의 이름이고, 누르면 그 차례로 [onReturn]을 부름.
 * [record]는 위 막대의 녹화 단추. 메뉴와 최근 문서의 모양은 화면 모양을 따름([HomeFrame], [RecentList])
 */
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onPickFile: () -> Unit,
    onNewNote: () -> Unit,
    onMade: (String) -> Unit,
    onOpen: (String) -> Unit,
    usesTabs: Boolean,
    onOpenAll: (List<String>) -> Unit,
    onBookmark: (BookmarkedPage) -> Unit,
    onSettings: () -> Unit,
    opened: List<String>,
    onReturn: (Int) -> Unit,
    record: @Composable () -> Unit,
    snackbar: SnackbarHostState,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val openBookmark = { page: BookmarkedPage ->
        onBookmark(page)
        viewModel.openBookmark(page, onOpen)
    }
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val share = { items: List<RecentItem> ->
        scope.launch {
            val found = viewModel.reachable(items)
            val missing = items.size - found.size
            if (missing > 0) {
                Toast.makeText(context, resources.getString(R.string.s1_share_missing, missing), Toast.LENGTH_LONG).show()
            }
            if (found.isNotEmpty() && !context.shareDocuments(found.map { Uri.parse(it.uri) to it.kind })) {
                val failed = if (found.size > 1) R.string.share_failed_some else R.string.share_failed
                Toast.makeText(context, failed, Toast.LENGTH_LONG).show()
            }
        }
        Unit
    }
    HomeContent(
        state,
        onPickFile,
        onNewNote,
        onOpen,
        usesTabs,
        onOpenAll,
        share,
        viewModel::remove,
        openBookmark,
        onSettings,
        opened,
        onReturn,
        record,
    )

    // 화면을 돌리거나 문서에 다녀오면 다시 띄움. 그동안은 되돌릴 수 있는 채로 둠
    val removed by viewModel.removed.collectAsStateWithLifecycle()
    LaunchedEffect(removed) {
        if (removed.isEmpty()) return@LaunchedEffect
        val text = resources.getString(R.string.s1_removed, removed.size)
        val result = snackbar.showSnackbar(text, resources.getString(R.string.ink_undo), duration = SnackbarDuration.Long)
        if (result == SnackbarResult.ActionPerformed) viewModel.undoRemove() else viewModel.finishRemove()
    }
    val showMade by rememberUpdatedState(onMade)
    LaunchedEffect(viewModel) {
        viewModel.made.collect { uri ->
            if (uri == null) Toast.makeText(context, R.string.note_failed, Toast.LENGTH_LONG).show() else showMade(uri.toString())
        }
    }
    val note by viewModel.note.collectAsStateWithLifecycle()
    note?.let { NewNoteDialog(it, onCancel = viewModel::closeNote, onMake = viewModel::make) }
}

@Composable
private fun HomeContent(
    state: HomeUiState,
    onPickFile: () -> Unit,
    onNewNote: () -> Unit,
    onOpen: (String) -> Unit,
    usesTabs: Boolean,
    onOpenAll: (List<String>) -> Unit,
    onShare: (List<RecentItem>) -> Unit,
    onRemove: (List<String>) -> Unit,
    onBookmark: (BookmarkedPage) -> Unit,
    onSettings: () -> Unit,
    opened: List<String>,
    onReturn: (Int) -> Unit,
    record: @Composable () -> Unit,
) {
    // 찾기 칸이 닫혀 있으면 null
    var query by rememberSaveable { mutableStateOf<String?>(null) }
    var tab by rememberSaveable { mutableStateOf(HomeTab.RECENT) }
    val items = state.items.matching(query)
    // 체크한 문서의 주소를 체크한 차례로 둠. 하나라도 있으면 체크 모드
    var picks by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val picked = items.picked(picks)
    val picking = picked.isNotEmpty()
    val endPicking = { picks = emptyList() }
    var asksTabs by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state, picks) {
        // 목록에서 사라졌다 다시 들어온 문서가 저절로 체크되지 않게 함
        if (state.loaded && picked.size < picks.size) picks = picked.map { it.uri }
        if (state.loaded && !picking) asksTabs = false
    }
    BackHandler(enabled = query != null) { query = null }
    BackHandler(enabled = picking, onBack = endPicking)
    val openPicked = {
        onOpenAll(picked.map { it.uri })
        endPicking()
    }
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize()) {
            if (picking) {
                PickingBar(
                    count = picked.size,
                    allPicked = picked.size == items.size,
                    onEnd = endPicking,
                    onPickAll = { picks = (picked + items).map { it.uri }.distinct() },
                    onOpen = { if (!usesTabs && picked.size > 1) asksTabs = true else openPicked() },
                    onShare = { onShare(picked) },
                    onRemove = {
                        onRemove(picked.map { it.uri })
                        endPicking()
                    },
                )
            } else {
                HomeTopBar(query, onQuery = {
                    query = it
                    tab = HomeTab.RECENT
                }, record)
            }
            if (opened.isNotEmpty()) OpenedRow(opened, enabled = !picking, onReturn)
            val menu =
                listOf(
                    MenuKey(R.drawable.ic_open, R.string.action_open_file, onClick = onPickFile),
                    MenuKey(R.drawable.ic_note_add, R.string.note_new, onClick = onNewNote),
                    MenuKey(R.drawable.ic_history, R.string.home_tab_recent, tab == HomeTab.RECENT) { tab = HomeTab.RECENT },
                    MenuKey(R.drawable.ic_bookmark, R.string.home_tab_bookmarks, tab == HomeTab.BOOKMARKS) { tab = HomeTab.BOOKMARKS },
                    MenuKey(R.drawable.ic_settings, R.string.action_settings, onClick = onSettings),
                )
            HomeFrame(menu, enabled = !picking, Modifier.weight(1f)) { below ->
                val room = PaddingValues(start = 28.dp, top = 24.dp, end = 28.dp, bottom = 24.dp + below)
                when {
                    !state.loaded -> Unit
                    tab == HomeTab.BOOKMARKS -> BookmarkTab(state.bookmarks, room, onBookmark)
                    state.items.isEmpty() -> EmptyState(onPickFile)
                    items.isEmpty() ->
                        Text(stringResource(R.string.home_search_none), Modifier.padding(room), MaterialTheme.colorScheme.onSurfaceVariant)
                    else ->
                        // 맨 앞 문서가 바뀌면(방금 연 문서, 찾기) 목록을 맨 위에서 다시 보임
                        key(items.first().uri) {
                            RecentList(items, room, picks.takeIf { picking }, onOpen, onPick = { uri ->
                                picks = if (uri in picks) picks - uri else picks + uri
                            }, onShare = { onShare(listOf(it)) }, onRemove = { onRemove(listOf(it)) })
                        }
                }
            }
        }
    }
    if (asksTabs && picking) {
        AskTabsDialog(onCancel = { asksTabs = false }) {
            asksTabs = false
            openPicked()
        }
    }
}

@Composable
private fun HomeTopBar(
    query: String?,
    onQuery: (String?) -> Unit,
    record: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val look = LocalLook.current
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (look == Look.LINE) colors.surfaceContainerHighest else colors.surface)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .height(KEY_SIZE),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (query != null) {
            SearchField(query, onQuery, Modifier.weight(1f))
            ActionButton(R.drawable.ic_close, R.string.action_close) { onQuery(null) }
        } else {
            val case = look == Look.CASE
            // 이름표가 화면 가운데에 오게 찾기와 도움말 단추만큼 앞을 비움
            if (case) Spacer(Modifier.width(KEY_SIZE * 2))
            Box(Modifier.weight(1f).padding(horizontal = 20.dp), if (case) Alignment.Center else Alignment.CenterStart) {
                val tag = Modifier.rotate(-1f).tape(LocalCaseColors.current.tape).padding(horizontal = 22.dp, vertical = 4.dp)
                Text(
                    stringResource(R.string.app_name),
                    if (case) tag else Modifier,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            ActionButton(R.drawable.ic_search, R.string.action_search) { onQuery("") }
            ActionButton(R.drawable.ic_help, R.string.action_help, onClick = context::openManual)
        }
        record()
    }
}

/** 닫지 않고 둔 문서로 돌아가는 줄. 넘치면 옆으로 밀어 봄 */
@Composable
private fun OpenedRow(
    names: List<String>,
    enabled: Boolean,
    onReturn: (Int) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.home_opened), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
        names.forEachIndexed { i, name ->
            AssistChip(
                onClick = { onReturn(i) },
                enabled = enabled,
                label = {
                    Text(
                        name.ifEmpty { stringResource(R.string.tabs_unnamed) },
                        Modifier.widthIn(max = 200.dp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            )
        }
    }
}

@Composable
private fun SearchField(
    query: String,
    onQuery: (String) -> Unit,
    modifier: Modifier,
) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    // 체크 모드를 끝내거나 화면을 돌려 다시 나온 칸은 자판을 띄우지 않음
    LaunchedEffect(Unit) { if (query.isEmpty()) focus.requestFocus() }
    TextField(
        value = query,
        onValueChange = onQuery,
        modifier = modifier.focusRequester(focus),
        placeholder = { Text(stringResource(R.string.home_search_hint)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
        colors =
            TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
    )
}

/** 문서별로 묶은 북마크. 누르면 그 쪽에서 엶 */
@Composable
private fun BookmarkTab(
    files: List<BookmarkedFile>,
    room: PaddingValues,
    onOpen: (BookmarkedPage) -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = room) {
        item { Text(stringResource(R.string.home_tab_bookmarks), fontSize = 22.sp, lineHeight = 28.sp) }
        if (files.isEmpty()) {
            item {
                Text(
                    stringResource(R.string.home_bookmarks_empty),
                    Modifier.padding(top = 16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        for (file in files) {
            item {
                Text(
                    file.name,
                    Modifier.padding(top = 20.dp, bottom = 4.dp),
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            items(file.pages) { BookmarkRow(it, onOpen) }
        }
    }
}

@Composable
private fun BookmarkRow(
    bookmark: BookmarkedPage,
    onOpen: (BookmarkedPage) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .clickable { onOpen(bookmark) }
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_bookmark_filled), contentDescription = null)
        Text(stringResource(R.string.s9_page, bookmark.page + 1))
        Text(
            bookmark.name,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun EmptyState(onPickFile: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier =
                Modifier
                    .size(96.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_file),
                contentDescription = null,
                modifier = Modifier.size(48.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        Spacer(Modifier.height(20.dp))
        Text(
            text = stringResource(R.string.s3_empty_title),
            fontSize = 22.sp,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.s3_empty_body),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        Button(onClick = onPickFile) {
            Icon(painterResource(R.drawable.ic_folder), contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(stringResource(R.string.action_open_file))
        }
    }
}

@Preview(widthDp = 1280, heightDp = 800)
@Composable
private fun HomeScreenPreview() {
    HossamTheme(Look.LINE) { HomeContent(HomeUiState(loaded = true), {}, {}, {}, false, {}, {}, {}, {}, {}, emptyList(), {}, {}) }
}
