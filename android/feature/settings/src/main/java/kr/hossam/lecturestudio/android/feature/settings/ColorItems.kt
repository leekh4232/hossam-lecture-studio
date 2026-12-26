package kr.hossam.lecturestudio.android.feature.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kr.hossam.lecturestudio.android.core.model.ToolPresets
import kr.hossam.lecturestudio.android.core.ui.DangerButton
import kr.hossam.lecturestudio.android.core.ui.Note
import kr.hossam.lecturestudio.android.core.ui.R
import kotlin.math.roundToInt

@Composable
internal fun ColorItems(
    presets: ToolPresets,
    update: Update,
) {
    Note(stringResource(R.string.set_colors_note, ToolPresets.MAX_COLORS))
    ColorList(R.string.set_pen_colors, presets.penColors) { colors ->
        update { it.copy(presets = it.presets.copy(penColors = colors)) }
    }
    ColorList(R.string.set_marker_colors, presets.markerColors) { colors ->
        update { it.copy(presets = it.presets.copy(markerColors = colors)) }
    }
}

@Composable
private fun ColorList(
    @StringRes label: Int,
    colors: List<Int>,
    onChange: (List<Int>) -> Unit,
) {
    // 고치는 색의 자리. 목록 끝이면 새 색
    var editing by remember { mutableStateOf<Int?>(null) }
    Column {
        Text(stringResource(label))
        ChipRow {
            colors.forEachIndexed { i, color ->
                val name = stringResource(R.string.ink_color, i + 1)
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button) { editing = i }
                        .semantics { contentDescription = name }
                        .padding(8.dp)
                        .background(opaque(color), CircleShape)
                        .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
                )
            }
            if (colors.size < ToolPresets.MAX_COLORS) {
                IconButton(onClick = { editing = colors.size }) {
                    Icon(painterResource(R.drawable.ic_add), contentDescription = stringResource(R.string.set_add_color))
                }
            }
        }
    }
    editing?.let { at ->
        val done = { next: List<Int> ->
            editing = null
            onChange(next)
        }
        val others = colors.filterIndexed { i, _ -> i != at }
        ColorDialog(
            first = colors.getOrNull(at) ?: NEW_COLOR,
            others = others,
            // 색이 하나는 남아야 함
            onDelete = if (at < colors.size && colors.size > 1) ({ done(others) }) else null,
            onDismiss = { editing = null },
            onDone = { done(colors.take(at) + it + colors.drop(at + 1)) },
        )
    }
}

/** 빨강·초록·파랑을 밀어 색을 만듦. [others]에 이미 있는 색은 넣지 못함 */
@Composable
private fun ColorDialog(
    first: Int,
    others: List<Int>,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
    onDone: (Int) -> Unit,
) {
    var color by remember { mutableIntStateOf(first) }
    val taken = color in others
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.set_color_title)) },
        text = {
            Column {
                val shape = RoundedCornerShape(8.dp)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .background(opaque(color), shape)
                        .border(1.dp, MaterialTheme.colorScheme.outline, shape),
                )
                Note(if (taken) stringResource(R.string.set_color_taken) else "#%06X".format(color))
                for ((shift, label) in CHANNELS) {
                    Text(stringResource(label), Modifier.padding(top = 8.dp))
                    StepSlider(label, (color shr shift and 0xFF).toFloat(), 0..0xFF, onChange = {
                        color = color and (0xFF shl shift).inv() or (it.roundToInt() shl shift)
                    })
                }
            }
        },
        confirmButton = { TextButton(onClick = { onDone(color) }, enabled = !taken) { Text(stringResource(R.string.action_done)) } },
        dismissButton = {
            if (onDelete != null) DangerButton(R.string.set_delete_color, onDelete)
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

private fun opaque(rgb: Int) = Color(rgb).copy(alpha = 1f)

/** 색 값(0xRRGGBB) 안에서 빨강, 초록, 파랑의 자리 */
private val CHANNELS = listOf(16 to R.string.set_red, 8 to R.string.set_green, 0 to R.string.set_blue)

private const val NEW_COLOR = 0x8E44AD
