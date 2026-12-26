package kr.hossam.lecturestudio.android.feature.home

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kr.hossam.lecturestudio.android.core.model.BarEdge
import kr.hossam.lecturestudio.android.core.model.Look
import kr.hossam.lecturestudio.android.core.ui.CaseTray
import kr.hossam.lecturestudio.android.core.ui.KeyButton
import kr.hossam.lecturestudio.android.core.ui.LocalLook
import kr.hossam.lecturestudio.android.core.ui.dots
import kr.hossam.lecturestudio.android.core.ui.trayShape

/** 첫 화면 메뉴의 단추 하나. [selected]는 목록을 고르는 단추에만 있음 */
internal class MenuKey(
    @param:DrawableRes val icon: Int,
    @param:StringRes val label: Int,
    val selected: Boolean? = null,
    val onClick: () -> Unit,
)

/** 메뉴와 목록 [content]의 자리: 한 줄 정리는 메뉴가 왼쪽, 무대는 아래, 필통은 아래에 겹친 필통. [content]는 아래에 비울 높이를 받음 */
@Composable
internal fun HomeFrame(
    menu: List<MenuKey>,
    enabled: Boolean,
    modifier: Modifier,
    content: @Composable (below: Dp) -> Unit,
) {
    val sides = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
    val under = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    when (LocalLook.current) {
        Look.LINE ->
            Row(modifier.then(sides)) {
                Column(
                    Modifier
                        .width(104.dp)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                        .padding(top = 8.dp, bottom = under),
                ) { for (key in menu) MenuButton(key, enabled, 104.dp, 68.dp) }
                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Box(Modifier.weight(1f).fillMaxHeight()) { content(under) }
            }
        Look.STAGE ->
            Column(modifier.then(sides)) {
                Box(Modifier.weight(1f).fillMaxWidth()) { content(0.dp) }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                val room = Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp, bottom = 8.dp + under)
                MenuRow(menu, enabled, DpSize(104.dp, 68.dp), gap = 14.dp, room)
            }
        Look.CASE ->
            Box(modifier.dots().then(sides).fillMaxSize()) {
                // 글자가 크면 단추가 높아져 필통도 높아짐
                var tray by remember { mutableIntStateOf(0) }
                content(with(LocalDensity.current) { tray.toDp() })
                CaseTray(trayShape(BarEdge.BOTTOM), Modifier.align(Alignment.BottomCenter).onSizeChanged { tray = it.height }) {
                    val room = Modifier.padding(start = 30.dp, top = 14.dp, end = 30.dp, bottom = 14.dp + under)
                    MenuRow(menu, enabled, DpSize(112.dp, 80.dp), gap = 10.dp, room, icon = 30.dp)
                }
            }
    }
}

/** 좁은 창에서는 단추 사이를 없애고 폭을 줄여 모두 보이게 함. [size]의 높이는 글자가 크면 늘어남 */
@Composable
private fun MenuRow(
    menu: List<MenuKey>,
    enabled: Boolean,
    size: DpSize,
    gap: Dp,
    modifier: Modifier,
    icon: Dp = 24.dp,
) = BoxWithConstraints(modifier) {
    val fits = size.width * menu.size + gap * (menu.size - 1) <= maxWidth
    val width = minOf(size.width, maxWidth / menu.size)
    Row(horizontalArrangement = Arrangement.spacedBy(if (fits) gap else 0.dp), verticalAlignment = Alignment.CenterVertically) {
        for (key in menu) MenuButton(key, enabled, width, size.height, icon)
    }
}

@Composable
private fun MenuButton(
    key: MenuKey,
    enabled: Boolean,
    width: Dp,
    height: Dp,
    icon: Dp = 24.dp,
) = KeyButton(stringResource(key.label), Modifier.width(width).heightIn(min = height), key.selected, enabled, onClick = key.onClick) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(painterResource(key.icon), contentDescription = null, Modifier.size(icon))
        Text(stringResource(key.label), fontSize = 13.sp, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
