package kr.hossam.lecturestudio.android.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.areAnyPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kr.hossam.lecturestudio.android.core.ui.ActionButton
import kr.hossam.lecturestudio.android.core.ui.DISABLED
import kr.hossam.lecturestudio.android.core.ui.R

// 최근 문서의 체크 모드

/** 체크 모드의 위 막대. 좁으면 단추에 아이콘만 보임 */
@Composable
internal fun PickingBar(
    count: Int,
    allPicked: Boolean,
    onEnd: () -> Unit,
    onPickAll: () -> Unit,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onRemove: () -> Unit,
) = BoxWithConstraints(
    Modifier
        .fillMaxWidth()
        .background(MaterialTheme.colorScheme.secondaryContainer)
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
) {
    val color = MaterialTheme.colorScheme.onSecondaryContainer
    val named = maxWidth >= NAMED_WIDTH * LocalDensity.current.fontScale
    CompositionLocalProvider(LocalContentColor provides color) {
        Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            ActionButton(R.drawable.ic_close, R.string.s1_pick_end, onClick = onEnd)
            Text(
                stringResource(R.string.s1_picked, count),
                // 수가 바뀌면 화면 읽기 기능이 읽음
                Modifier.weight(1f).padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            BarAction(R.drawable.ic_select_all, R.string.s1_pick_all, named, enabled = !allPicked, onPickAll)
            BarAction(R.drawable.ic_open, R.string.s1_open, named, onClick = onOpen)
            BarAction(R.drawable.ic_share, R.string.action_share, named, onClick = onShare)
            BarAction(R.drawable.ic_list_remove, R.string.s1_remove, named, onClick = onRemove)
        }
    }
}

@Composable
private fun BarAction(
    icon: Int,
    label: Int,
    named: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    if (!named) return ActionButton(icon, label, enabled, onClick = onClick)
    val color = LocalContentColor.current
    val colors = ButtonDefaults.textButtonColors(contentColor = color, disabledContentColor = color.copy(alpha = DISABLED))
    TextButton(onClick, enabled = enabled, colors = colors) {
        Icon(painterResource(icon), contentDescription = null, Modifier.size(20.dp))
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        Text(stringResource(label), maxLines = 1)
    }
}

/** 카드 왼쪽 위의 체크 표시. 상태는 카드가 화면 읽기 기능에 알림 */
@Composable
internal fun PickMark(
    picked: Boolean,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier
            .size(28.dp)
            .background(if (picked) colors.primary else colors.surface, CircleShape)
            .border(2.dp, if (picked) colors.primary else colors.outline, CircleShape),
        Alignment.Center,
    ) {
        if (picked) Icon(painterResource(R.drawable.ic_check), contentDescription = null, Modifier.size(20.dp), colors.onPrimary)
    }
}

@Composable
internal fun AskTabsDialog(
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) = AlertDialog(
    onDismissRequest = onCancel,
    title = { Text(stringResource(R.string.s1_open_tabs_title)) },
    text = { Text(stringResource(R.string.s1_open_tabs)) },
    confirmButton = { TextButton(onConfirm) { Text(stringResource(R.string.s1_open_tabs_confirm)) } },
    dismissButton = { TextButton(onCancel) { Text(stringResource(R.string.action_cancel)) } },
)

/** 마우스 오른쪽 단추로 누르거나 S펜 옆 단추를 누른 채 댐. 누르기와 길게 누르기로 이어지지 않게 가로챔 */
@Composable
internal fun Modifier.onSideButton(onPress: () -> Unit): Modifier {
    val press by rememberUpdatedState(onPress)
    return pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.type != PointerEventType.Press) continue
                // 펜은 그냥 대면 눌린 단추가 없음
                val pen = event.changes.any { it.type == PointerType.Stylus } && event.buttons.areAnyPressed
                if (!pen && !event.buttons.isSecondaryPressed) continue
                event.changes.forEach { it.consume() }
                press()
            }
        }
    }
}

/** 글자 크기 100%에서 단추 이름까지 들어가는 폭 */
private val NAMED_WIDTH = 640.dp
