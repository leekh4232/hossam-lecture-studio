package kr.hossam.lecturestudio.android.feature.home

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kr.hossam.lecturestudio.android.core.model.DocumentKind
import kr.hossam.lecturestudio.android.core.model.Look
import kr.hossam.lecturestudio.android.core.ui.KEY_SIZE
import kr.hossam.lecturestudio.android.core.ui.KeyButton
import kr.hossam.lecturestudio.android.core.ui.LocalCaseColors
import kr.hossam.lecturestudio.android.core.ui.LocalLook
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.core.ui.isWide
import kr.hossam.lecturestudio.android.core.ui.tape
import java.time.ZoneId

// 최근 문서의 세 모양: 한 줄 정리는 줄, 무대는 넓은 그림 카드, 필통은 테이프로 붙인 메모지

/** 최근 문서 하나와 그것으로 할 수 있는 일. [picked]는 체크했는지이고, 체크 모드가 아니면 null */
private class RecentEntry(
    val item: RecentItem,
    val now: Long,
    val picked: Boolean?,
    val onOpen: () -> Unit,
    val onPick: () -> Unit,
    val onShare: () -> Unit,
    val onRemove: () -> Unit,
)

/** [picks]는 체크한 문서의 주소. 체크 모드가 아니면 null. [room]은 목록 둘레의 여백 */
@Composable
internal fun RecentList(
    items: List<RecentItem>,
    room: PaddingValues,
    picks: List<String>?,
    onOpen: (String) -> Unit,
    onPick: (String) -> Unit,
    onShare: (RecentItem) -> Unit,
    onRemove: (String) -> Unit,
) {
    val now = remember { System.currentTimeMillis() }
    val entry = { item: RecentItem ->
        RecentEntry(
            item,
            now,
            picks?.contains(item.uri),
            onOpen = { onOpen(item.uri) },
            onPick = { onPick(item.uri) },
            onShare = { onShare(item) },
            onRemove = { onRemove(item.uri) },
        )
    }
    val wide = isWide()
    when (LocalLook.current) {
        Look.LINE ->
            LazyColumn(Modifier.fillMaxSize(), contentPadding = room) {
                items(items, key = { it.uri }) { RecentRow(entry(it), wide) }
            }
        Look.STAGE ->
            Column {
                Text(
                    stringResource(R.string.s1_recent_title),
                    Modifier.padding(start = 28.dp, top = 14.dp),
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                )
                LazyVerticalGrid(
                    GridCells.Fixed(if (wide) 3 else 2),
                    contentPadding = room,
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalArrangement = Arrangement.spacedBy(26.dp),
                ) { items(items, key = { it.uri }) { RecentStill(entry(it)) } }
            }
        Look.CASE ->
            LazyVerticalGrid(
                GridCells.Adaptive(180.dp),
                contentPadding = room,
                horizontalArrangement = Arrangement.spacedBy(34.dp),
                verticalArrangement = Arrangement.spacedBy(34.dp),
            ) { itemsIndexed(items, key = { _, item -> item.uri }) { i, item -> RecentMemo(entry(item), odd = i % 2 == 0) } }
    }
}

/** 종류, 이름, 읽던 쪽과 연 날. 세로 화면은 읽던 쪽을 이름 아래에 둠 */
@Composable
private fun RecentRow(
    entry: RecentEntry,
    wide: Boolean,
) = RecentTarget(entry) { modifier, menu ->
    val colors = MaterialTheme.colorScheme
    Column(modifier) {
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Box(Modifier.width(62.dp)) {
                if (entry.picked == null) Text(entry.item.kind.tag, color = colors.onSurfaceVariant) else PickMark(entry.picked, Modifier)
            }
            Column(Modifier.weight(1f)) {
                Name(entry.item)
                if (!wide) Subtitle(entry)
            }
            if (wide) Subtitle(entry)
            menu()
        }
        HorizontalDivider(color = colors.outlineVariant)
    }
}

private val DocumentKind.tag
    get() =
        when (this) {
            DocumentKind.PDF -> "PDF"
            DocumentKind.MARKDOWN -> "md"
            DocumentKind.NOTEBOOK -> "ipynb"
            DocumentKind.HTML -> "html"
            DocumentKind.LESSON -> "강의"
            DocumentKind.DRAFT -> "초안"
        }

@Composable
private fun RecentStill(entry: RecentEntry) =
    RecentTarget(entry) { modifier, menu ->
        Column(modifier) {
            Box {
                Cover(entry.item, Modifier.fillMaxWidth().aspectRatio(16f / 9))
                if (entry.picked != null) PickMark(entry.picked, Modifier.padding(10.dp))
            }
            Caption(entry, menu)
        }
    }

@Composable
private fun RecentMemo(
    entry: RecentEntry,
    odd: Boolean,
) = RecentTarget(entry) { modifier, menu ->
    val case = LocalCaseColors.current
    Box(Modifier.rotate(if (odd) -1.6f else 1.2f)) {
        Column(
            Modifier
                .shadow(2.dp, MEMO)
                .background(MaterialTheme.colorScheme.surface, MEMO)
                .then(modifier)
                .padding(start = 12.dp, top = 12.dp),
        ) {
            Box(Modifier.padding(end = 12.dp)) {
                Cover(entry.item, Modifier.fillMaxWidth().aspectRatio(3f / 4).clip(RoundedCornerShape(3.dp)))
                if (entry.picked != null) PickMark(entry.picked, Modifier.padding(10.dp))
            }
            Caption(entry, menu)
        }
        Spacer(
            Modifier
                .align(Alignment.TopCenter)
                .offset(y = (-9).dp)
                .size(64.dp, 20.dp)
                .tape(if (odd) case.tape else case.tape2),
        )
    }
}

/** 카드 아래의 이름과 읽던 쪽, ⋮ 단추 */
@Composable
private fun Caption(
    entry: RecentEntry,
    menu: @Composable () -> Unit,
) = Row(verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
        Name(entry.item)
        Subtitle(entry)
    }
    menu()
}

@Composable
private fun Name(item: RecentItem) = Text(item.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)

@Composable
private fun Subtitle(entry: RecentEntry) {
    val colors = MaterialTheme.colorScheme
    Text(
        subtitle(entry.item, entry.now),
        color = if (entry.item.lost) colors.error else colors.onSurfaceVariant,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** 누르기, 길게 누르기(체크), 옆 단추(메뉴)를 맡음. [content]는 누를 자리에 붙일 Modifier와 ⋮ 단추를 받음 */
@Composable
private fun RecentTarget(
    entry: RecentEntry,
    content: @Composable (Modifier, menu: @Composable () -> Unit) -> Unit,
) {
    val picked = entry.picked
    var open by remember { mutableStateOf(false) }
    val clickLabel =
        when (picked) {
            null -> R.string.s1_open
            true -> R.string.s1_unpick
            false -> R.string.s1_pick
        }
    val color = MaterialTheme.colorScheme.primary
    val modifier =
        Modifier
            .then(if (picked == true) Modifier.border(3.dp, color) else Modifier)
            .onSideButton { if (picked == null) open = true else entry.onPick() }
            .semantics { if (picked != null) toggleableState = ToggleableState(picked) }
            .combinedClickable(
                onClickLabel = stringResource(clickLabel),
                role = if (picked == null) Role.Button else Role.Checkbox,
                onLongClickLabel = stringResource(R.string.s1_pick).takeIf { picked == null },
                onLongClick = entry.onPick,
                onClick = if (picked == null) entry.onOpen else entry.onPick,
            )
    content(modifier) {
        // 체크 모드에서는 단추를 빼고 자리만 둬서 글이 움직이지 않게 함
        Box(Modifier.size(KEY_SIZE)) {
            if (picked == null) {
                KeyButton(stringResource(R.string.s1_card_menu, entry.item.name), onClick = { open = true }) {
                    Icon(painterResource(R.drawable.ic_more), contentDescription = null)
                }
            }
            CardMenu(open, onClose = { open = false }, entry.onShare.takeIf { !entry.item.lost }, entry.onRemove)
        }
    }
}

/** 카드의 ⋮ 메뉴. [onShare]가 null이면 「공유」를 뺌 */
@Composable
private fun CardMenu(
    shown: Boolean,
    onClose: () -> Unit,
    onShare: (() -> Unit)?,
    onRemove: () -> Unit,
) = DropdownMenu(expanded = shown, onDismissRequest = onClose) {
    if (onShare != null) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.action_share)) },
            onClick = {
                onClose()
                onShare()
            },
            leadingIcon = { Icon(painterResource(R.drawable.ic_share), contentDescription = null) },
        )
    }
    DropdownMenuItem(
        text = { Text(stringResource(R.string.s1_remove)) },
        onClick = {
            onClose()
            onRemove()
        },
        leadingIcon = { Icon(painterResource(R.drawable.ic_list_remove), contentDescription = null) },
    )
}

/** 작은 그림의 윗부분. 그림이 없으면 종류를 적은 종이 */
@Composable
private fun Cover(
    item: RecentItem,
    modifier: Modifier,
) {
    val image by produceState<ImageBitmap?>(null, item.thumbnail, item.thumbnailStamp) {
        value = withContext(Dispatchers.IO) { item.thumbnail?.let { BitmapFactory.decodeFile(it.path)?.asImageBitmap() } }
    }
    Box(modifier.alpha(if (item.lost) 0.4f else 1f).background(Color.White)) {
        val bitmap = image
        if (bitmap != null) {
            Image(bitmap, contentDescription = null, Modifier.fillMaxSize(), Alignment.TopStart, ContentScale.Crop)
        } else {
            Text(
                item.kind.tag,
                Modifier.align(Alignment.Center).clearAndSetSemantics {},
                PAPER_TAG,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun subtitle(
    item: RecentItem,
    now: Long,
): String =
    when {
        item.lost && !item.persisted -> stringResource(R.string.s1_lost_not_kept)
        item.lost -> stringResource(R.string.s1_lost)
        else -> {
            val day = dayLabel(openedDay(item.openedAt, now, ZoneId.systemDefault()))
            when (item.kind) {
                DocumentKind.PDF -> stringResource(R.string.s1_card_subtitle, item.page + 1, day)
                DocumentKind.MARKDOWN -> stringResource(R.string.s1_card_markdown, day)
                DocumentKind.NOTEBOOK -> stringResource(R.string.s1_card_notebook, day)
                DocumentKind.HTML -> stringResource(R.string.s1_card_html, day)
                DocumentKind.LESSON -> stringResource(R.string.s1_card_lesson, item.page + 1, day)
                DocumentKind.DRAFT -> stringResource(R.string.s1_card_draft, item.page + 1, day)
            }
        }
    }

@Composable
private fun dayLabel(day: OpenedDay): String =
    when (day) {
        OpenedDay.Today -> stringResource(R.string.s1_opened_today)
        OpenedDay.Yesterday -> stringResource(R.string.s1_opened_yesterday)
        is OpenedDay.ThisYear -> stringResource(R.string.s1_opened_date, day.month, day.day)
        is OpenedDay.Earlier -> stringResource(R.string.s1_opened_date_year, day.year, day.month, day.day)
    }

/** 흰 종이 위의 옅은 글자 */
private val PAPER_TAG = Color(0xFF8A919C)

private val MEMO = RoundedCornerShape(6.dp)
