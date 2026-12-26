package kr.hossam.lecturestudio.android.feature.document.organize

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.sp
import kr.hossam.lecturestudio.android.core.model.FloatRect
import kr.hossam.lecturestudio.android.core.model.ReadTheme
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.core.ui.openManual
import kr.hossam.lecturestudio.android.engine.api.OpenDocument
import kr.hossam.lecturestudio.android.feature.document.DocumentViewModel
import kr.hossam.lecturestudio.android.feature.document.ink.InkSession
import kr.hossam.lecturestudio.android.feature.document.lock.LockMark
import kr.hossam.lecturestudio.android.feature.document.reader.PageColors
import kr.hossam.lecturestudio.android.feature.document.reader.PageThumbs
import kr.hossam.lecturestudio.android.feature.document.reader.rememberPageColors

/** 격자의 칸 수와 간격. [across]는 칸 사이 가로, [down]은 세로 */
internal class GridShape(
    val columns: GridCells,
    val padding: Dp,
    val across: Dp,
    val down: Dp,
)

/** 길게 눌러 연 메뉴. [at]은 격자 안 px */
private sealed interface GridMenu {
    val at: Offset

    data class OnPage(
        val page: Int,
        override val at: Offset,
    ) : GridMenu

    data class Between(
        val gap: GridGap,
        override val at: Offset,
    ) : GridMenu
}

/** 작은 쪽 그림을 그리는 함수. 고른 칸인지, 체크를 붙일지, 누르기를 받을 [Modifier]를 받음 */
internal typealias ThumbSlot = @Composable (selected: Boolean, checked: Boolean, modifier: Modifier) -> Unit

/**
 * 옆 칸과 쪽 정리 화면이 함께 쓰는 작은 쪽 격자. 쪽을 길게 누르면 쪽 메뉴, 쪽 사이는 넣기 메뉴가 뜸.
 * [picks]면 고른 쪽이 없을 때 길게 누르기로 그 쪽을 고르고, 길게 눌러 끌어 순서를 바꿈. 칸마다 쪽 번호와 [OpenDocument.pageId]로 [cell]을 부름
 */
@Composable
internal fun PageGrid(
    thumbs: PageThumbs,
    document: OpenDocument,
    ink: InkSession,
    viewModel: DocumentViewModel,
    theme: ReadTheme,
    grid: LazyGridState,
    shape: GridShape,
    picks: Boolean,
    onInsert: (Int) -> Unit,
    cell: @Composable (page: Int, id: Int, thumb: ThumbSlot) -> Unit,
) {
    val organizer = viewModel.organizer
    val ids = organizer.ids
    val colorsOf = rememberPageColors(theme, document)
    var menu by remember { mutableStateOf<GridMenu?>(null) }
    var dragged by remember { mutableStateOf<Int?>(null) }

    // 끄는 손가락 자리. 움직일 때마다 바뀌므로 그리기와 밀기에서만 읽음
    var dragAt by remember { mutableStateOf(Offset.Zero) }
    val padding = with(LocalDensity.current) { shape.padding.toPx() }
    val cells = { grid.cells(padding) }
    val haptics = LocalHapticFeedback.current
    val onDrop by rememberUpdatedState { page: Int, at: Int -> viewModel.movePages(organizer.targets(page), at) }
    val lineColor = MaterialTheme.colorScheme.primary
    val halfGap = shape.across / 2
    Box(
        Modifier
            .fillMaxSize()
            .drawWithContent {
                drawContent()
                val shown = cells()
                val pointed = if (dragged != null) shown.gapAt(dragAt.x, dragAt.y) else (menu as? GridMenu.Between)?.gap
                val gap = pointed ?: return@drawWithContent
                val box = shown.firstOrNull { it.page == gap.beside }?.box ?: return@drawWithContent
                val x = if (gap.at == gap.beside) box.left - halfGap.toPx() else box.right + halfGap.toPx()
                val width = GAP_LINE.toPx()
                drawRect(lineColor, Offset(x - width / 2, box.top), Size(width, box.bottom - box.top))
            }.pointerInput(grid, picks, padding) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val start = awaitLongPressOrCancellation(down.id)?.position ?: return@awaitEachGesture
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    val page = cells().pageAt(start.x, start.y, GAP_EDGE.toPx())
                    // 처음 고르는 길게 누르기는 메뉴를 띄우지 않고, 이어서 끌면 순서만 바꾸고 다시 놓음
                    val picksFirst = picks && page != null && !organizer.hasPicked
                    if (picksFirst) organizer.toggle(organizer.ids[page])
                    var at = start
                    var cancelled = false
                    do {
                        // 칸을 누른 것이나 스크롤로 받지 않게 먼저 가져감
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        // 시스템이 손가락을 가져가면 이미 쓴 이벤트가 옴
                        cancelled = cancelled || event.changes.any { it.isConsumed }
                        event.changes.forEach { it.consume() }
                        event.changes.firstOrNull { it.id == down.id }?.let { at = it.position }
                        dragAt = at
                        if (picks && (at - start).getDistance() > viewConfiguration.touchSlop) dragged = page
                    } while (event.changes.any { it.pressed })
                    val moving = dragged
                    dragged = null
                    when {
                        cancelled -> Unit
                        moving != null -> cells().gapAt(at.x, at.y)?.let { onDrop(moving, it.at) }
                        picksFirst -> Unit
                        page != null -> menu = GridMenu.OnPage(page, start)
                        else -> menu = cells().gapAt(start.x, start.y)?.let { GridMenu.Between(it, start) }
                    }
                    if (picksFirst && (cancelled || moving != null)) organizer.unpick()
                }
            },
    ) {
        LazyVerticalGrid(
            columns = shape.columns,
            state = grid,
            contentPadding = PaddingValues(shape.padding),
            horizontalArrangement = Arrangement.spacedBy(shape.across),
            verticalArrangement = Arrangement.spacedBy(shape.down),
        ) {
            items(ids.size, key = { ids[it] }) { page ->
                val id = ids[page]
                cell(page, id) { selected, checked, modifier ->
                    val size = document.pageSize(page)
                    // TalkBack의 길게 누르기도 같은 일을 함
                    val picksFirst = picks && !organizer.hasPicked
                    val longLabel = stringResource(if (picksFirst) R.string.pages_pick else R.string.pages_menu)
                    val pageLabel = stringResource(R.string.s5_page_label, page + 1, ids.size)
                    val spoken =
                        Modifier.semantics(mergeDescendants = true) {
                            contentDescription = pageLabel
                            this.selected = selected
                            onLongClick(longLabel) {
                                if (picksFirst) {
                                    organizer.toggle(id)
                                    return@onLongClick true
                                }
                                val box = cells().firstOrNull { it.page == page }?.box
                                if (box != null) menu = GridMenu.OnPage(page, Offset(box.left, box.top))
                                box != null
                            }
                        }
                    PageThumb(
                        thumbs,
                        colorsOf(page),
                        page,
                        id,
                        ink.pageVersion(page),
                        size.width / size.height,
                        selected,
                        checked,
                        faded = organizer.isCut(id) || dragged?.let { page in organizer.targets(it) } == true,
                        spoken.then(modifier),
                    )
                }
            }
        }
        menu?.let { open ->
            val close = { menu = null }
            Box(Modifier.offset { open.at.round() }) {
                DropdownMenu(expanded = true, onDismissRequest = close) {
                    when (open) {
                        is GridMenu.OnPage -> PageMenuItems(viewModel, organizer.targets(open.page), close)
                        is GridMenu.Between -> InsertMenuItems(viewModel, open.gap.at, onInsert, close)
                    }
                }
            }
        }
    }
    if (dragged != null) {
        val band = with(LocalDensity.current) { SCROLL_BAND.toPx() }
        val fastest = with(LocalDensity.current) { SCROLL_STEP.toPx() }
        LaunchedEffect(grid, band) {
            while (true) {
                withFrameNanos {}
                val step =
                    edgeScroll(
                        dragAt.y,
                        grid.layoutInfo.viewportSize.height
                            .toFloat(),
                        band,
                        fastest,
                    )
                if (step != 0f) grid.scrollBy(step)
            }
        }
    }
}

/** 보이는 칸. 격자가 알려 주는 자리는 안쪽 여백 [padding]을 뺀 것 */
private fun LazyGridState.cells(padding: Float): List<GridCell> =
    layoutInfo.visibleItemsInfo.map {
        val left = it.offset.x + padding
        val top = it.offset.y + padding
        GridCell(it.index, FloatRect(left, top, left + it.size.width, top + it.size.height))
    }

@Composable
private fun PageMenuItems(
    viewModel: DocumentViewModel,
    pages: List<Int>,
    close: () -> Unit,
) {
    if (pages.size > 1) {
        Text(
            stringResource(R.string.pages_count, pages.size),
            Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp,
        )
    }
    MenuItem(R.drawable.ic_rotate, stringResource(R.string.pages_rotate), close) { viewModel.rotatePages(pages) }
    MenuItem(R.drawable.ic_cut, stringResource(R.string.pages_cut), close) { viewModel.organizer.cut(pages) }
    MenuItem(R.drawable.ic_delete, stringResource(R.string.pages_delete), close) { viewModel.deletePages(pages) }
}

/** S29. [at] 자리에 넣을 것 고르기 */
@Composable
internal fun InsertMenuItems(
    viewModel: DocumentViewModel,
    at: Int,
    onInsert: (Int) -> Unit,
    close: () -> Unit,
) {
    val cut = viewModel.organizer.cut
    if (cut.isNotEmpty()) {
        MenuItem(R.drawable.ic_paste, stringResource(R.string.pages_paste, cut.size), close) { viewModel.movePages(cut, at) }
    }
    MenuItem(R.drawable.ic_add, stringResource(R.string.pages_blank), close) { viewModel.addBlankPage(at) }
    MenuItem(R.drawable.ic_note_add, stringResource(R.string.note_insert), close) { viewModel.askNote(at) }
    MenuItem(R.drawable.ic_file, stringResource(R.string.pages_insert), close) { onInsert(at) }
}

/** 메뉴 한 줄. 누르면 메뉴를 닫음. 문서가 막아 둔([locked]) 일은 흐리게 두지만, 까닭을 알리려고 누를 수 있음 */
@Composable
internal fun MenuItem(
    icon: Int,
    label: String,
    close: () -> Unit,
    locked: Boolean = false,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        modifier = Modifier.alpha(if (locked) LOCKED_ALPHA else 1f),
        trailingIcon = if (locked) ({ LockMark() }) else null,
        text = { Text(label) },
        onClick = {
            close()
            onClick()
        },
        leadingIcon = { Icon(painterResource(icon), contentDescription = null) },
    )
}

/** 「더 보기」의 「도움말」 */
@Composable
internal fun HelpItem(close: () -> Unit) {
    val context = LocalContext.current
    MenuItem(R.drawable.ic_help, stringResource(R.string.action_help), close, onClick = context::openManual)
}

/** 작은 쪽 하나. 칸이 보일 때 그리기 시작하고, 스크롤로 벗어나면 그리던 일을 취소함 */
@Composable
internal fun PageThumb(
    thumbs: PageThumbs,
    colors: PageColors,
    page: Int,
    id: Int,
    version: Int,
    ratio: Float,
    selected: Boolean,
    checked: Boolean,
    faded: Boolean,
    modifier: Modifier,
) {
    // 쪽 내용이 바뀌면 새로 그릴 때까지 옛 그림을 보여 줌
    val bitmap by produceState(thumbs.cached(id, version), thumbs, page, id, version) {
        value = thumbs.load(page, id, version) ?: value
    }
    val image = remember(bitmap) { bitmap?.asImageBitmap() }
    Column(modifier.alpha(if (faded) FADED else 1f), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .fillMaxWidth()
                .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(3.dp)) else Modifier)
                .padding(4.dp)
                .aspectRatio(ratio)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(2.dp))
                .background(colors.paper),
        ) {
            image?.let {
                Image(
                    it,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.FillBounds,
                    colorFilter = colors.filter,
                )
            }
            if (checked) {
                Icon(
                    painterResource(R.drawable.ic_check),
                    contentDescription = null,
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(24.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape)
                        .padding(4.dp),
                    tint = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
        Text("${page + 1}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 쪽을 넣을 자리의 세로 선 */
private val GAP_LINE = 4.dp

/** 칸의 좌우 끝에서 쪽 사이로 치는 폭 */
private val GAP_EDGE = 12.dp

/** 끌 때 저절로 밀리는 위아래 끝의 높이와, 한 화면 갱신마다 미는 가장 큰 거리 */
private val SCROLL_BAND = 72.dp
private val SCROLL_STEP = 12.dp

/** 잘라냈거나 끌고 있는 쪽의 진하기 */
private const val FADED = 0.35f

// 시안 S27의 흐린 정도
internal const val LOCKED_ALPHA = 0.45f
