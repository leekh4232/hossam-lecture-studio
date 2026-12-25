package kr.hossam.lecturestudio.android.feature.document.look

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kr.hossam.lecturestudio.android.core.model.Look
import kr.hossam.lecturestudio.android.core.ui.ActionButton
import kr.hossam.lecturestudio.android.core.ui.KeyButton
import kr.hossam.lecturestudio.android.core.ui.LocalLook
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.feature.document.DocumentHost
import kr.hossam.lecturestudio.android.feature.document.ink.ToolIcon
import kr.hossam.lecturestudio.android.feature.document.organize.MenuItem

/** 문서 화면의 막대와 도구에 놓을 것. PDF와 웹뷰 문서가 채우고, 화면 모양마다 자리만 다르게 놓음. 없는 것은 null */
internal class DocumentBars(
    val host: DocumentHost,
    val name: String,
    /** 이름 아래 작은 글(웹뷰 문서의 「판서는 저장되지 않음」) */
    val note: String?,
    val onHome: () -> Unit,
    /** 문서가 다 열리기 전에는 null */
    val kit: ToolKit?,
    val sideOpen: Boolean,
    val onSide: (() -> Unit)?,
    val onFind: (() -> Unit)?,
    val save: (@Composable () -> Unit)?,
    val more: (@Composable () -> Unit)?,
    /** 오른쪽 아래 칩에 넣는 쪽 번호나 슬라이드 넘기기 */
    val pages: (@Composable () -> Unit)?,
    /** 무대의 도구 맨 앞에 두는 쪽 단추. null이면 [pages]를 그대로 둠 */
    val filmKey: (@Composable () -> Unit)? = null,
    /** 무대의 도구 위에 편 작은 쪽 줄 */
    val film: (@Composable () -> Unit)? = null,
    /** 전체 페이지 모드를 끝냄 */
    val onEndFull: () -> Unit,
)

@Composable
internal fun HomeKey(bars: DocumentBars) = ActionButton(R.drawable.ic_home, R.string.home_go, onClick = bars.onHome)

@Composable
internal fun SideKey(bars: DocumentBars) {
    val onSide = bars.onSide ?: return
    ToolIcon(R.drawable.ic_side, R.string.action_side_panel, bars.sideOpen, onClick = onSide)
}

/** 막대에 옆 칸 단추가 없는 무대에서 「더 보기」에 두는 항목 */
@Composable
internal fun SideItem(
    close: () -> Unit,
    onSide: () -> Unit,
) {
    if (LocalLook.current == Look.STAGE) MenuItem(R.drawable.ic_side, stringResource(R.string.action_side_panel), close, onClick = onSide)
}

@Composable
internal fun FindKey(bars: DocumentBars) {
    ActionButton(R.drawable.ic_search, R.string.action_search, onClick = bars.onFind ?: return)
}

/** 전체 페이지 모드의 단추: 끝내기, 펜 쥐고 놓기, 저장, 녹화 */
@Composable
internal fun FullKeys(bars: DocumentBars) {
    val kit = bars.kit ?: return
    ActionButton(R.drawable.ic_fullscreen_exit, R.string.full_end, onClick = bars.onEndFull)
    ToolIcon(R.drawable.ic_pen, R.string.ink_mode_markup, kit.held != null) {
        if (kit.held == null) kit.onTool(kit.tools.tool) else kit.onView()
    }
    bars.save?.invoke()
    bars.host.record()
    bars.note?.let {
        Text(
            stringResource(R.string.full_not_saved),
            Modifier.padding(horizontal = 8.dp).semantics { contentDescription = it },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            textAlign = TextAlign.Center,
        )
    }
}

/** 문서 이름과 [DocumentBars.note]. 탭 줄이 없는 모양([listsTabs])에서는 문서가 여럿이면 눌러 바꿔 봄 */
@Composable
internal fun DocumentName(
    bars: DocumentBars,
    modifier: Modifier = Modifier,
    listsTabs: Boolean = false,
    centered: Boolean = false,
) {
    val tabs = bars.host.tabs
    if (!listsTabs || tabs.size < 2) return NameText(bars, modifier, centered)
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        KeyButton(stringResource(R.string.tabs_list, bars.name, tabs.size), onClick = { open = true }) {
            NameText(bars, Modifier.weight(1f, fill = false), centered)
            Icon(painterResource(R.drawable.ic_down), contentDescription = null, Modifier.padding(start = 6.dp).size(14.dp))
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            for (tab in tabs) TabLine(tab) { open = false }
        }
    }
}

@Composable
private fun TabLine(
    tab: OpenTab,
    close: () -> Unit,
) = Row(verticalAlignment = Alignment.CenterVertically) {
    val act = {
        close()
        tab.onShow()
    }
    KeyButton(tab.label(), Modifier.widthIn(min = 260.dp, max = 420.dp).weight(1f, fill = false), tab.shown, onClick = act) {
        Text(tab.label(), Modifier.weight(1f).padding(horizontal = 14.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    TabCloseKey(tab, close)
}

@Composable
private fun NameText(
    bars: DocumentBars,
    modifier: Modifier,
    centered: Boolean,
) {
    val align = if (centered) Alignment.CenterHorizontally else Alignment.Start
    Column(modifier, horizontalAlignment = align) {
        Text(
            bars.name,
            fontSize = 15.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        bars.note?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 11.sp,
                lineHeight = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
