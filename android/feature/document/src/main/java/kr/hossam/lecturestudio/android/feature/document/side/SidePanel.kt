package kr.hossam.lecturestudio.android.feature.document.side

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.collectLatest
import kr.hossam.lecturestudio.android.core.data.bookmark.Bookmark
import kr.hossam.lecturestudio.android.core.model.ReadTheme
import kr.hossam.lecturestudio.android.core.ui.InputDialog
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.engine.api.AnnotKind
import kr.hossam.lecturestudio.android.engine.api.MarkKind
import kr.hossam.lecturestudio.android.engine.api.OpenDocument
import kr.hossam.lecturestudio.android.engine.api.OutlineItem
import kr.hossam.lecturestudio.android.feature.document.DocumentViewModel
import kr.hossam.lecturestudio.android.feature.document.ink.InkSession
import kr.hossam.lecturestudio.android.feature.document.organize.GridShape
import kr.hossam.lecturestudio.android.feature.document.organize.PageGrid
import kr.hossam.lecturestudio.android.feature.document.reader.PageCanvasState
import kr.hossam.lecturestudio.android.feature.document.reader.PageThumbs

/** 옆 칸의 탭(S7~S9) */
enum class SideTab(
    @param:StringRes internal val label: Int,
) {
    THUMBS(R.string.s7_tab_thumbs),
    OUTLINE(R.string.s8_tab_outline),
    BOOKMARKS(R.string.home_tab_bookmarks),
    NOTES(R.string.s9_tab_notes),
}

/** 문서가 열려 있는 동안 옆 칸을 닫아도 들고 있는 것 */
internal class SideContent(
    val document: OpenDocument,
    thumbWidth: Int,
) {
    val thumbs = PageThumbs(document, thumbWidth)
    val notes = NoteList(document)
}

/** 옆 칸. 보이는 탭의 것만 읽음. [onInsert]는 그 자리에 넣을 PDF를 고르게 하고, [onMoved]는 고른 곳으로 옮긴 뒤에 부름. [top]은 비울 상태 표시줄의 높이 */
@Composable
internal fun SidePanel(
    content: SideContent,
    canvas: PageCanvasState,
    ink: InkSession,
    viewModel: DocumentViewModel,
    tab: SideTab,
    outline: List<OutlineItem>?,
    bookmarks: List<Bookmark>,
    theme: ReadTheme,
    onInsert: (Int) -> Unit,
    onMoved: () -> Unit,
    top: Dp,
    modifier: Modifier,
) {
    val go = { page: Int, y: Float ->
        canvas.jumpTo(page, y)
        onMoved()
    }
    Row(modifier.background(MaterialTheme.colorScheme.surfaceContainerLow).padding(top = top)) {
        Column(Modifier.weight(1f)) {
            PrimaryTabRow(tab.ordinal, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                for (each in SideTab.entries) {
                    // text 칸은 좌우 여백이 16dp라 280dp 옆 칸에서 「작은 쪽」이 잘림
                    Tab(selected = each == tab, onClick = { viewModel.pickSideTab(each) }, Modifier.height(48.dp)) {
                        Text(stringResource(each.label), fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                    }
                }
            }
            when (tab) {
                SideTab.THUMBS -> ThumbGrid(content, canvas, ink, viewModel, theme, onInsert) { go(it, 0f) }
                SideTab.OUTLINE -> if (outline != null) OutlineList(outline, canvas, go)
                SideTab.BOOKMARKS -> BookmarkList(bookmarks, canvas, viewModel) { go(it, 0f) }
                SideTab.NOTES ->
                    NoteRows(content, ink) {
                        canvas.showArea(it.page, it.area)
                        onMoved()
                    }
            }
        }
        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

/** S7. 지금 쪽을 칠하고, 처음 열 때 지금 쪽이 보이게 둠. 길게 누르면 쪽 메뉴, 쪽 사이는 쪽 넣기 메뉴 */
@Composable
private fun ThumbGrid(
    content: SideContent,
    canvas: PageCanvasState,
    ink: InkSession,
    viewModel: DocumentViewModel,
    theme: ReadTheme,
    onInsert: (Int) -> Unit,
    onPick: (Int) -> Unit,
) {
    // 처음 열 때 한 번만 읽음. 여기서 지금 쪽을 지켜보면 쪽이 바뀔 때마다 옆 칸 전체를 다시 짬
    val grid = rememberLazyGridState(initialFirstVisibleItemIndex = Snapshot.withoutReadObservation { canvas.page })
    PageGrid(content.thumbs, content.document, ink, viewModel, theme, grid, SIDE_GRID, picks = false, onInsert) { page, _, thumb ->
        // 지금 쪽이 바뀌면 칠한 칸과 새로 칠할 칸만 다시 짬
        val selected by remember(canvas, page) { derivedStateOf { canvas.page == page } }
        thumb(selected, false, Modifier.clickable { onPick(page) })
    }
}

/** S8. 지금 읽는 장을 칠하고, 처음 열 때 그 장이 보이게 둠. 갈 곳이 없는 줄은 흐리게 둠 */
@Composable
private fun OutlineList(
    items: List<OutlineItem>,
    canvas: PageCanvasState,
    onGo: (Int, Float) -> Unit,
) {
    if (items.isEmpty()) return EmptyList(R.string.s8_empty)
    val current by remember(items, canvas) { derivedStateOf { items.indexAt(canvas.page) } }
    val list = rememberLazyListState(Snapshot.withoutReadObservation { current }.coerceAtLeast(0))
    LazyColumn(state = list, contentPadding = LIST_PADDING) {
        itemsIndexed(items) { index, item ->
            val page = item.page
            SideRow(
                title = item.title,
                selected = index == current,
                onClick = page?.let { { onGo(it, item.y) } },
                indent = item.depth.coerceAtMost(DEEPEST_INDENT),
            ) {
                if (page != null) PageNumber("${page + 1}")
            }
        }
    }
}

/** S9 왼쪽. 길게 누르면 이름을 바꿈 */
@Composable
private fun BookmarkList(
    bookmarks: List<Bookmark>,
    canvas: PageCanvasState,
    viewModel: DocumentViewModel,
    onGo: (Int) -> Unit,
) {
    var renaming by remember { mutableStateOf<Bookmark?>(null) }
    LazyColumn(contentPadding = LIST_PADDING) {
        items(bookmarks, key = { it.page }) { bookmark ->
            SideRow(
                title = stringResource(R.string.s9_page, bookmark.page + 1),
                subtitle = bookmark.name,
                icon = R.drawable.ic_bookmark_filled,
                selected = bookmark.page == canvas.page,
                onClick = { onGo(bookmark.page) },
                onLongClick = { renaming = bookmark },
            ) {
                IconButton(onClick = { viewModel.removeBookmark(bookmark) }) {
                    Icon(
                        painterResource(R.drawable.ic_close),
                        stringResource(R.string.bookmark_remove),
                        Modifier.size(18.dp),
                    )
                }
            }
        }
        if (bookmarks.none { it.page == canvas.page }) {
            item(key = "add") {
                SideRow(
                    title = stringResource(R.string.bookmark_add),
                    icon = R.drawable.ic_add,
                    color = MaterialTheme.colorScheme.primary,
                    onClick = { viewModel.toggleBookmark(canvas.page) },
                )
            }
        }
    }
    renaming?.let { bookmark ->
        RenameDialog(bookmark.name, onDismiss = { renaming = null }) {
            viewModel.renameBookmark(bookmark, it)
            renaming = null
        }
    }
}

@Composable
private fun RenameDialog(
    name: String,
    onDismiss: () -> Unit,
    onDone: (String) -> Unit,
) {
    var text by remember { mutableStateOf(name) }
    InputDialog(
        title = stringResource(R.string.bookmark_rename),
        onDismiss = onDismiss,
        confirm = { Button(onClick = { onDone(text.trim()) }) { Text(stringResource(R.string.action_done)) } },
    ) {
        OutlinedTextField(text, onValueChange = { text = it }, Modifier.fillMaxWidth(), singleLine = true)
    }
}

/** S9 오른쪽. 탭이 보이는 동안 쪽을 차례로 읽고, 문서가 바뀌면 바뀐 쪽만 다시 읽음 */
@Composable
private fun NoteRows(
    content: SideContent,
    ink: InkSession,
    onPick: (NoteRow) -> Unit,
) {
    val notes = content.notes
    LaunchedEffect(notes, ink) {
        snapshotFlow { List(content.document.pageCount, ink::pageVersion) }.collectLatest(notes::load)
    }
    val rows by remember(notes) { derivedStateOf { notes.rows } }
    val reading = notes.reading
    if (rows.isEmpty() && reading == null) return EmptyList(R.string.s9_notes_empty)
    LazyColumn(contentPadding = LIST_PADDING) {
        items(rows) { row ->
            val (icon, label) = row.look()
            SideRow(stringResource(label, row.strokes), subtitle = row.excerpt, icon = icon, onClick = { onPick(row) }) {
                PageNumber(stringResource(R.string.s9_page, row.page + 1))
            }
        }
        if (reading != null) {
            item {
                Text(
                    stringResource(R.string.s9_notes_reading, reading + 1),
                    Modifier.padding(12.dp),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** 주석 종류마다의 그림과 이름 */
private fun NoteRow.look(): Pair<Int, Int> =
    when (kind) {
        AnnotKind.INK -> if (isMarker) R.drawable.ic_marker to R.string.s9_marker else R.drawable.ic_pen to R.string.s9_ink
        AnnotKind.SHAPE -> R.drawable.ic_shape to R.string.ink_shape
        AnnotKind.MARK ->
            R.drawable.ic_highlight to
                when (mark) {
                    MarkKind.UNDERLINE -> R.string.select_underline
                    MarkKind.STRIKE_OUT -> R.string.select_strike_out
                    MarkKind.HIGHLIGHT, null -> R.string.select_highlight
                }
        AnnotKind.TEXT_BOX -> R.drawable.ic_text to R.string.ink_text
        AnnotKind.NOTE -> R.drawable.ic_note to R.string.s9_note
        AnnotKind.PICTURE -> R.drawable.ic_image to R.string.s9_picture
    }

/** 목록 한 줄. [onClick]이 null이면 흐리게 두고 누를 수 없음 */
@Composable
internal fun SideRow(
    title: String,
    subtitle: String = "",
    @DrawableRes icon: Int? = null,
    selected: Boolean = false,
    color: Color = MaterialTheme.colorScheme.onSurface,
    indent: Int = 0,
    onClick: (() -> Unit)?,
    onLongClick: (() -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val textColor =
        when {
            onClick == null -> colors.onSurface.copy(alpha = 0.38f)
            selected -> colors.onSecondaryContainer
            else -> color
        }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(if (selected) colors.secondaryContainer else Color.Transparent)
            .combinedClickable(enabled = onClick != null, onLongClick = onLongClick, onClick = onClick ?: {})
            .heightIn(min = 48.dp)
            .padding(start = 12.dp + INDENT * indent, end = 12.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(painterResource(icon), contentDescription = null, tint = textColor)
        Column(Modifier.weight(1f)) {
            Text(title, color = textColor, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotEmpty()) {
                Text(
                    subtitle,
                    color = if (selected) textColor else colors.onSurfaceVariant,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        CompositionLocalProvider(LocalContentColor provides textColor) { trailing() }
    }
}

@Composable
private fun PageNumber(text: String) = Text(text, color = LocalContentColor.current.copy(alpha = 0.75f), fontSize = 12.sp)

@Composable
internal fun EmptyList(
    @StringRes text: Int,
) {
    Text(stringResource(text), Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private val SIDE_GRID = GridShape(GridCells.Fixed(2), padding = 12.dp, across = 12.dp, down = 12.dp)
internal val LIST_PADDING = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
private val INDENT = 16.dp

/** 이보다 깊은 목차는 더 들여 쓰지 않음. 제목이 보일 자리를 남김 */
internal const val DEEPEST_INDENT = 5
