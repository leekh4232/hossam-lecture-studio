package kr.hossam.lecturestudio.android.core.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kr.hossam.lecturestudio.android.core.model.PageLayout
import kr.hossam.lecturestudio.android.core.model.ReadTheme
import java.util.Locale

// 문서 화면과 설정 화면이 함께 쓰는 부품과 이름

/** 단추를 늘어놓는 막대가 세로인지. 막대 안의 부품이 이 방향을 따름 */
val LocalBarUpright = staticCompositionLocalOf { false }

/** 켜고 끄는 한 줄. [note]는 이름 아래 작은 설명 */
@Composable
fun SwitchRow(
    @StringRes label: Int,
    on: Boolean,
    @StringRes note: Int? = null,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(label))
            if (note != null) Note(stringResource(note))
        }
        Switch(on, onCheckedChange = null)
    }
}

/** 항목 아래 작은 설명 */
@Composable
fun Note(text: String) = Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)

@Composable
fun Pill(
    @StringRes label: Int,
    selected: Boolean,
    onClick: () -> Unit,
) = FilterChip(selected, onClick, label = { Text(stringResource(label)) })

/** 아이콘 단추. [modifier]는 아이콘에 붙음 */
@Composable
fun ActionButton(
    @DrawableRes icon: Int,
    @StringRes label: Int,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) = KeyButton(stringResource(label), enabled = enabled, onClick = onClick) {
    Icon(painterResource(icon), contentDescription = null, modifier)
}

/** 도구와 단추를 두는 막대의 한 칸. 누르는 자리는 48dp보다 작지 않고, 고른 칸은 모양의 강조색으로 채움. [selected]가 null이면 고르는 것이 아닌 단추 */
@Composable
fun KeyButton(
    label: String,
    modifier: Modifier = Modifier,
    selected: Boolean? = null,
    enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val color = if (selected == true) colors.onSecondaryContainer else LocalContentColor.current
    Row(
        modifier
            .defaultMinSize(KEY_SIZE, KEY_SIZE)
            .clip(MaterialTheme.shapes.small)
            .then(if (selected == true) Modifier.background(colors.secondaryContainer) else Modifier)
            .combinedClickable(enabled, role = Role.Button, onLongClick = onLongClick, onClick = onClick)
            .semantics {
                contentDescription = label
                if (selected != null) this.selected = selected
            },
        Arrangement.Center,
        Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides if (enabled) color else color.copy(alpha = DISABLED)) { content() }
    }
}

/** 막대의 단추 한 칸 */
val KEY_SIZE = 48.dp

/** 누를 수 없는 단추의 진하기 */
const val DISABLED = 0.38f

/** 300ms 안에 끝나면 보이지 않는 얇은 진행 줄(ARCHITECTURE 「진행 표시」). 쪽 판을 밀지 않게 위에 겹침. 얼마나 됐는지 모르면 [progress]가 null */
@Composable
fun DelayedProgressLine(progress: Float?) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(PROGRESS_DELAY_MS)
        shown = true
    }
    if (!shown) return
    CoversDocument()
    if (progress == null) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
    } else {
        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
    }
}

/** 지우기처럼 되돌릴 수 없는 일의 단추 */
@Composable
fun DangerButton(
    @StringRes label: Int,
    onClick: () -> Unit,
) {
    TextButton(onClick = onClick, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
        Text(stringResource(label))
    }
}

val PageLayout.label: Int
    @StringRes get() =
        when (this) {
            PageLayout.CONTINUOUS -> R.string.s12_continuous
            PageLayout.SINGLE -> R.string.s12_single
            PageLayout.SINGLE_VERTICAL -> R.string.s12_single_vertical
            PageLayout.TWO -> R.string.s12_two
        }

val ReadTheme.label: Int
    @StringRes get() =
        when (this) {
            ReadTheme.LIGHT -> R.string.s12_light
            ReadTheme.SEPIA -> R.string.s12_sepia
            ReadTheme.DARK -> R.string.s12_dark
        }

/** 파일 크기 글: 「1.2GB」, 「340MB」, 「12KB」 */
fun sizeText(bytes: Long): String =
    when {
        bytes >= GB -> String.format(Locale.ROOT, "%.1fGB", bytes.toDouble() / GB)
        bytes >= MB -> "${bytes / MB}MB"
        else -> "${(bytes / KB).coerceAtLeast(1)}KB"
    }

private const val PROGRESS_DELAY_MS = 300L
private const val KB = 1024L
private const val MB = KB * 1024
private const val GB = MB * 1024
