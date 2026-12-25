package kr.hossam.lecturestudio.android.core.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties

/**
 * 글을 넣는 칸이 있는 창. 화면 자판이 뜨면 자판 위 자리로 줄고 안을 밀 수 있음.
 * 보통 창은 자판이 떠도 높이가 줄지 않아 아래쪽 칸이 가려짐.
 * 창이 화면 전체를 차지하므로 바깥을 눌러 닫지 않고 단추나 뒤로 가기로 닫음
 */
@Composable
fun InputDialog(
    title: String,
    onDismiss: () -> Unit,
    confirm: @Composable () -> Unit,
    dismiss: @Composable () -> Unit = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    @DrawableRes icon: Int? = null,
    spacing: Dp = 0.dp,
    content: @Composable ColumnScope.() -> Unit,
) = AlertDialog(
    onDismissRequest = onDismiss,
    confirmButton = confirm,
    // safeDrawing에는 화면 자판이 들어 있음
    modifier =
        Modifier
            .fillMaxHeight()
            .safeDrawingPadding()
            .padding(horizontal = 24.dp, vertical = 8.dp)
            .wrapContentHeight(),
    dismissButton = dismiss,
    icon = icon?.let { { Icon(painterResource(it), contentDescription = null) } },
    title = { Text(title) },
    text = { Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(spacing), content = content) },
    properties =
        DialogProperties(
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
)
