package kr.hossam.lecturestudio.android.feature.document.look

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kr.hossam.lecturestudio.android.core.ui.KEY_SIZE
import kr.hossam.lecturestudio.android.core.ui.KeyButton
import kr.hossam.lecturestudio.android.core.ui.R

/** 열린 문서 하나. [name]은 읽기 전이면 빈 글 */
class OpenTab(
    val key: String,
    val name: String,
    val shown: Boolean,
    val onShow: () -> Unit,
    val onClose: () -> Unit,
)

@Composable
internal fun OpenTab.label() = name.ifEmpty { stringResource(R.string.tabs_unnamed) }

/** 한 줄 정리의 탭 줄. 넘치면 옆으로 밀어 봄. [state]는 탭을 바꿔도 민 자리를 지키게 밖에서 받음 */
@Composable
internal fun TabStrip(
    tabs: List<OpenTab>,
    state: LazyListState,
    modifier: Modifier,
) {
    val at = tabs.indexOfFirst { it.shown }
    LaunchedEffect(at) {
        val row = state.layoutInfo
        val whole = row.visibleItemsInfo.any { it.index == at && it.offset >= 0 && it.offset + it.size <= row.viewportEndOffset }
        if (at >= 0 && !whole) state.animateScrollToItem(at)
    }
    LazyRow(modifier, state) { items(tabs, key = { it.key }) { TabItem(it) } }
}

@Composable
private fun TabItem(tab: OpenTab) {
    val colors = MaterialTheme.colorScheme
    val line = colors.secondaryContainer
    // 고른 탭은 아래 도구 줄과 한 판으로 이어 보이고 위에 줄이 있음
    val shown =
        Modifier
            .background(colors.surface)
            .drawBehind { drawRect(line, size = Size(size.width, 2.dp.toPx())) }
    Row(
        Modifier
            .height(KEY_SIZE)
            .then(if (tab.shown) shown else Modifier)
            .selectable(tab.shown, role = Role.Tab, onClick = tab.onShow)
            .padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            tab.label(),
            Modifier.widthIn(max = 172.dp),
            color = if (tab.shown) colors.onSurface else colors.onSurfaceVariant,
            fontSize = 14.sp,
            fontWeight = if (tab.shown) FontWeight.SemiBold else null,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        TabCloseKey(tab)
        VerticalDivider(color = colors.outlineVariant)
    }
}

@Composable
internal fun TabCloseKey(
    tab: OpenTab,
    before: () -> Unit = {},
) {
    val act = {
        before()
        tab.onClose()
    }
    KeyButton(stringResource(R.string.tabs_close, tab.label()), onClick = act) {
        Icon(painterResource(R.drawable.ic_close), contentDescription = null, Modifier.size(18.dp))
    }
}
