package kr.hossam.lecturestudio.android.feature.settings

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kr.hossam.lecturestudio.android.core.data.settings.Settings
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.core.ui.ScreenTopBar

private enum class SettingsGroup(
    @param:DrawableRes val icon: Int,
    @param:StringRes val label: Int,
) {
    LOOK(R.drawable.ic_view, R.string.set_look),
    OPENING(R.drawable.ic_open, R.string.set_opening),
    PEN(R.drawable.ic_pen, R.string.set_pen),
    COLORS(R.drawable.ic_marker, R.string.set_colors),
    DRAFTS(R.drawable.ic_save, R.string.set_drafts),
    KEYS(R.drawable.ic_keyboard, R.string.set_keys),
    KEPT(R.drawable.ic_bookmark, R.string.set_kept),
    ABOUT(R.drawable.ic_info, R.string.set_about),
}

/** 설정(S31~S32). 가로는 묶음 목록과 항목을 나란히, 세로는 차례로 보임 */
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    onCheckUpdate: () -> Unit,
    onFeedback: () -> Unit,
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val wide = LocalWindowInfo.current.containerSize.let { it.width > it.height }
    // 세로에서 묶음 목록이 보이면 null
    var picked by rememberSaveable { mutableStateOf<SettingsGroup?>(null) }
    val toList = { picked = null }
    val inGroup = !wide && picked != null
    BackHandler(enabled = inGroup, onBack = toList)
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize()) {
            ScreenTopBar(R.string.action_settings, onBack = if (inGroup) toList else onBack)
            Row(
                Modifier
                    .weight(1f)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)),
            ) {
                val shown = picked ?: SettingsGroup.LOOK.takeIf { wide }
                if (wide || shown == null) {
                    GroupList(shown, if (wide) Modifier.width(300.dp) else Modifier.weight(1f), onPick = { picked = it })
                }
                val values = settings
                if (shown != null && values != null) {
                    // 묶음을 바꾸면 스크롤을 위에서 다시 시작함
                    key(shown) { GroupPage(shown, values, viewModel, onCheckUpdate, onFeedback, Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun GroupList(
    shown: SettingsGroup?,
    modifier: Modifier,
    onPick: (SettingsGroup) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier
            .fillMaxHeight()
            .background(colors.surfaceContainerLow)
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
    ) {
        for (group in SettingsGroup.entries) {
            val selected = group == shown
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .background(if (selected) colors.secondaryContainer else Color.Transparent)
                    .selectable(selected, role = Role.Tab) { onPick(group) }
                    .padding(16.dp),
                Arrangement.spacedBy(12.dp),
                Alignment.CenterVertically,
            ) {
                val color = if (selected) colors.onSecondaryContainer else colors.onSurface
                Icon(painterResource(group.icon), contentDescription = null, tint = color)
                Text(stringResource(group.label), color = color)
            }
        }
    }
}

@Composable
private fun GroupPage(
    group: SettingsGroup,
    settings: Settings,
    viewModel: SettingsViewModel,
    onCheckUpdate: () -> Unit,
    onFeedback: () -> Unit,
    modifier: Modifier,
) {
    Column(
        modifier
            .fillMaxHeight()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp)
            .widthIn(max = 720.dp),
        Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(group.label), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
        GroupItems(group, settings, viewModel, onCheckUpdate, onFeedback)
    }
}

@Composable
private fun GroupItems(
    group: SettingsGroup,
    settings: Settings,
    viewModel: SettingsViewModel,
    onCheckUpdate: () -> Unit,
    onFeedback: () -> Unit,
) = when (group) {
    SettingsGroup.LOOK -> LookItems(settings.look, viewModel::update)
    SettingsGroup.OPENING -> OpeningItems(settings, viewModel::update)
    SettingsGroup.PEN -> PenItems(settings, viewModel::update)
    SettingsGroup.COLORS -> ColorItems(settings.presets, viewModel::update)
    SettingsGroup.DRAFTS -> DraftItems(settings, viewModel::update)
    SettingsGroup.KEYS -> ShortcutItems(settings.shortcuts, viewModel::update)
    SettingsGroup.KEPT -> {
        val kept by viewModel.kept.collectAsStateWithLifecycle()
        KeptItems(kept, viewModel::delete)
    }
    SettingsGroup.ABOUT -> AboutItems(settings, viewModel::update, onCheckUpdate, onFeedback)
}
