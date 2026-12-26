package kr.hossam.lecturestudio.android.feature.document.lesson

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kr.hossam.lecturestudio.android.core.ui.ActionButton
import kr.hossam.lecturestudio.android.core.ui.KeyButton
import kr.hossam.lecturestudio.android.core.ui.Pill
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.core.ui.SplitRow

/** 문서 아래의 재생 막대. 글자가 좁은 폭에서 잘리지 않게 위치 막대는 따로 한 줄로 두고, 단추도 다음 줄로 내림 */
@Composable
internal fun PlayBar(
    viewModel: LessonViewModel,
    ready: LessonLoad.Ready,
    playing: Boolean,
    onMake: () -> Unit,
) = Surface(Modifier.fillMaxWidth()) {
    val total = ready.opened.times.total
    val warnings = ready.opened.warnings
    var warned by remember { mutableStateOf(false) }
    val place = stringResource(R.string.lesson_place)
    Column(Modifier.navigationBarsPadding().padding(horizontal = 12.dp)) {
        Slider(
            viewModel.now.toFloat(),
            { viewModel.seek(it.toDouble()) },
            Modifier.fillMaxWidth().semantics { contentDescription = place },
            valueRange = 0f..total.toFloat(),
            // 테마의 처음 색은 지난 곳과 남은 곳이 같아 보임
            colors = SliderDefaults.colors(inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant),
        )
        SplitRow(
            start = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    ActionButton(R.drawable.ic_back, R.string.lesson_previous) { viewModel.step(next = false) }
                    ActionButton(if (playing) R.drawable.ic_pause else R.drawable.ic_play, playKey(playing), onClick = viewModel::toggle)
                    ActionButton(R.drawable.ic_back, R.string.lesson_next, modifier = Modifier.rotate(180f)) { viewModel.step(next = true) }
                    // 장면 이름이 길어도 시각이 보이게 함
                    Scenes(viewModel, ready, Modifier.weight(1f, fill = false))
                    Text(
                        "${clock(viewModel.now)} / ${clock(total)}",
                        Modifier.padding(horizontal = 8.dp),
                        fontSize = 13.sp,
                        maxLines = 1,
                    )
                }
            },
            end = {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    if (warnings.isNotEmpty()) {
                        TextButton({ warned = true }) { Text(stringResource(R.string.lesson_warnings, warnings.size), maxLines = 1) }
                    }
                    Pill(R.string.lesson_captions, viewModel.captions, viewModel::toggleCaptions)
                    if (viewModel.editor == null) {
                        TextButton(viewModel::edit) { Text(stringResource(R.string.edit_start_editing), maxLines = 1) }
                    }
                    TextButton(onMake) { Text(stringResource(R.string.lesson_make), maxLines = 1) }
                }
            },
        )
    }
    if (!warned) return@Surface
    AlertDialog(
        onDismissRequest = { warned = false },
        title = { Text(stringResource(R.string.lesson_warnings_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { warnings.forEach { Text("· $it") } }
        },
        confirmButton = { TextButton({ warned = false }) { Text(stringResource(R.string.action_close)) } },
    )
}

private fun playKey(playing: Boolean) = if (playing) R.string.lesson_pause else R.string.lesson_play

/** 지금 장면의 이름을 누르면 장면을 고름 */
@Composable
private fun Scenes(
    viewModel: LessonViewModel,
    ready: LessonLoad.Ready,
    modifier: Modifier,
) = Box(modifier) {
    val scenes = ready.opened.times.scenes
    var open by remember { mutableStateOf(false) }
    val name = { index: Int -> scenes[index].scene.run { "${index + 1}. $id" + chapter?.let { " · $it" }.orEmpty() } }
    KeyButton(stringResource(R.string.lesson_scenes), onClick = { open = true }) {
        Text(name(viewModel.scene), Modifier.padding(horizontal = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    DropdownMenu(open, onDismissRequest = { open = false }) {
        for (index in scenes.indices) {
            DropdownMenuItem(
                text = { Text(name(index)) },
                onClick = {
                    open = false
                    viewModel.goTo(index)
                },
            )
        }
    }
}

/** 「3:07」 */
private fun clock(ms: Double): String {
    val seconds = (ms / 1000).toInt()
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}
