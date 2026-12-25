package kr.hossam.lecturestudio.android.feature.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kr.hossam.lecturestudio.android.core.data.Kept
import kr.hossam.lecturestudio.android.core.data.settings.Settings
import kr.hossam.lecturestudio.android.core.model.PageLayout
import kr.hossam.lecturestudio.android.core.model.ReadTheme
import kr.hossam.lecturestudio.android.core.model.ToolPresets
import kr.hossam.lecturestudio.android.core.ui.DangerButton
import kr.hossam.lecturestudio.android.core.ui.Note
import kr.hossam.lecturestudio.android.core.ui.Pill
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.core.ui.SwitchRow
import kr.hossam.lecturestudio.android.core.ui.label
import kr.hossam.lecturestudio.android.core.ui.sizeText
import kotlin.math.roundToInt

internal typealias Update = ((Settings) -> Settings) -> Unit

@Composable
internal fun OpeningItems(
    settings: Settings,
    update: Update,
) {
    Item(R.string.set_layout, stringResource(R.string.set_layout_note)) {
        for (layout in PageLayout.entries) {
            Pill(layout.label, settings.layout == layout) { update { it.copy(layout = layout) } }
        }
    }
    Item(R.string.set_theme, stringResource(R.string.set_theme_note)) {
        for (theme in ReadTheme.entries) {
            Pill(theme.label, settings.readTheme == theme) { update { it.copy(readTheme = theme) } }
        }
    }
    SwitchRow(R.string.set_tabs, settings.tabs, R.string.set_tabs_note) { on -> update { it.copy(tabs = on) } }
    if (settings.tabs) {
        CountItem(R.string.set_max_tabs, R.string.set_max_tabs_count, settings.maxTabs, Settings.MAX_TABS) { count ->
            update { it.copy(maxTabs = count) }
        }
    }
}

@Composable
internal fun PenItems(
    settings: Settings,
    update: Update,
) {
    // 하나를 켜면 다른 하나가 꺼지는 짝
    SwitchRow(R.string.set_stylus_only, !settings.fingerDraws, R.string.set_stylus_only_note) { on ->
        update { it.copy(fingerDraws = !on) }
    }
    SwitchRow(R.string.ink_finger_draws, settings.fingerDraws, R.string.set_finger_note) { on ->
        update { it.copy(fingerDraws = on) }
    }
    SwitchRow(R.string.set_side_button, settings.sideButton, R.string.set_side_button_note) { on ->
        update { it.copy(sideButton = on) }
    }
    SwitchRow(R.string.set_remember, settings.rememberTools, R.string.set_remember_note) { on ->
        update { it.copy(rememberTools = on) }
    }
    CountItem(R.string.set_fade, R.string.set_seconds, settings.fadeSeconds, Settings.FADE_SECONDS) { seconds ->
        update { it.copy(fadeSeconds = seconds) }
    }
    WidthItems(settings.presets, update)
}

/** 밀개로 정하는 정수 하나. [text]는 미는 동안의 값을 보이는 글이고, 손을 떼면 [onPick] */
@Composable
private fun CountItem(
    @StringRes label: Int,
    @StringRes text: Int,
    value: Int,
    range: IntRange,
    onPick: (Int) -> Unit,
) {
    var count by remember(value) { mutableFloatStateOf(value.toFloat()) }
    Column {
        Text(stringResource(label))
        Note(stringResource(text, count.roundToInt()))
        StepSlider(label, count, range, onChange = { count = it }) { onPick(count.roundToInt()) }
    }
}

@Composable
private fun WidthItems(
    presets: ToolPresets,
    update: Update,
) {
    // 고치는 중인 도구와 그 안의 자리
    var editing by remember { mutableStateOf<Pair<WidthList, Int>?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.set_widths))
        Note(stringResource(R.string.set_widths_note))
        for (list in WidthList.entries) {
            ChipRow {
                Text(stringResource(list.label))
                list.of(presets).forEachIndexed { i, width ->
                    AssistChip(
                        onClick = { editing = list to i },
                        label = { Text(stringResource(R.string.ink_size, width.roundToInt())) },
                        enabled = list.range(presets, i).let { it.first < it.last },
                    )
                }
            }
        }
    }
    editing?.let { (list, i) ->
        WidthDialog(list, list.of(presets)[i], list.range(presets, i), onDismiss = { editing = null }) { width ->
            update { it.copy(presets = list.put(it.presets, i, width)) }
            editing = null
        }
    }
}

/** 굵기를 바꿀 수 있는 도구. [widest]는 가장 굵은 값(pt) */
private enum class WidthList(
    @param:StringRes val label: Int,
    val widest: Int,
) {
    PEN(R.string.ink_pen, 20),
    MARKER(R.string.ink_marker, 40),
    ERASER(R.string.ink_eraser, 60),
    FADING(R.string.ink_fading, 20),
    ;

    fun of(presets: ToolPresets): List<Float> =
        when (this) {
            PEN -> presets.penWidths
            MARKER -> presets.markerWidths
            ERASER -> presets.eraserWidths
            FADING -> presets.fadingWidths
        }

    fun put(
        presets: ToolPresets,
        i: Int,
        width: Float,
    ): ToolPresets {
        val widths = of(presets).toMutableList().also { it[i] = width }
        return when (this) {
            PEN -> presets.copy(penWidths = widths)
            MARKER -> presets.copy(markerWidths = widths)
            ERASER -> presets.copy(eraserWidths = widths)
            FADING -> presets.copy(fadingWidths = widths)
        }
    }

    /** 가는 것부터라는 차례를 지키고 같은 굵기가 둘이 되지 않게 앞뒤 굵기 사이에서만 고름 */
    fun range(
        presets: ToolPresets,
        i: Int,
    ): IntRange {
        val widths = of(presets).map { it.roundToInt() }
        return (widths.getOrElse(i - 1) { 0 } + 1)..(widths.getOrElse(i + 1) { widest + 1 } - 1)
    }
}

@Composable
private fun WidthDialog(
    list: WidthList,
    first: Float,
    range: IntRange,
    onDismiss: () -> Unit,
    onDone: (Float) -> Unit,
) {
    var width by remember { mutableFloatStateOf(first) }
    val name = stringResource(list.label)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.set_width_title, name)) },
        text = {
            Column {
                Text(stringResource(R.string.ink_size, width.roundToInt()))
                // 고른 굵기의 점
                Box(Modifier.fillMaxWidth().height(72.dp), Alignment.Center) {
                    Box(Modifier.size(width.dp).background(MaterialTheme.colorScheme.onSurface, CircleShape))
                }
                StepSlider(R.string.set_widths, width, range, onChange = { width = it })
            }
        },
        confirmButton = { TextButton(onClick = { onDone(width.roundToInt().toFloat()) }) { Text(stringResource(R.string.action_done)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
internal fun DraftItems(
    settings: Settings,
    update: Update,
) = SwitchRow(R.string.set_keep_drafts, settings.drafts, R.string.set_keep_drafts_note) { on -> update { it.copy(drafts = on) } }

@Composable
internal fun KeptItems(
    kept: Map<KeptKind, Kept>,
    onDelete: (KeptKind) -> Unit,
) {
    var asking by remember { mutableStateOf<KeptKind?>(null) }
    for ((kind, amount) in kept) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(kind.label))
                val empty = amount.count == 0
                Note(
                    if (empty) {
                        stringResource(R.string.set_kept_none)
                    } else {
                        stringResource(R.string.set_kept_amount, amount.count, sizeText(amount.bytes))
                    },
                )
            }
            if (amount.count > 0) DangerButton(R.string.set_delete_all) { asking = kind }
        }
    }
    asking?.let { kind ->
        AlertDialog(
            onDismissRequest = { asking = null },
            icon = { Icon(painterResource(R.drawable.ic_delete), contentDescription = null) },
            title = { Text(stringResource(R.string.set_delete_title, stringResource(kind.label))) },
            text = { Text(stringResource(kind.warning)) },
            confirmButton = {
                DangerButton(R.string.set_delete_all) {
                    asking = null
                    onDelete(kind)
                }
            },
            dismissButton = { TextButton(onClick = { asking = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

// ---------- 부품 ----------

/** 이름과 설명 아래 고르는 단추들 */
@Composable
private fun Item(
    @StringRes label: Int,
    note: String? = null,
    choices: @Composable RowScope.() -> Unit,
) {
    Column {
        Text(stringResource(label))
        if (note != null) Note(note)
        ChipRow(choices)
    }
}

/** 좁은 화면에서는 옆으로 밀어 봄 */
@Composable
internal fun ChipRow(content: @Composable RowScope.() -> Unit) =
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically,
        content,
    )

/** 정수에서 멈추는 밀개. 값이 많으면 눈금이 빽빽하므로 눈금 없이 밀고, 받는 쪽이 반올림함. [onDone]은 손을 뗐을 때 */
@Composable
internal fun StepSlider(
    @StringRes label: Int,
    value: Float,
    range: IntRange,
    onChange: (Float) -> Unit,
    onDone: () -> Unit = {},
) {
    val name = stringResource(label)
    Slider(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.semantics { contentDescription = name },
        valueRange = range.first.toFloat()..range.last.toFloat(),
        steps = (range.last - range.first - 1).takeIf { it < MAX_STEPS } ?: 0,
        onValueChangeFinished = onDone,
    )
}

private const val MAX_STEPS = 60
