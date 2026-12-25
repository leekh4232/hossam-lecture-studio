package kr.hossam.lecturestudio.android.feature.document.lesson

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kr.hossam.lecturestudio.android.core.media.VIDEO_TYPE
import kr.hossam.lecturestudio.android.core.ui.CoversDocument
import kr.hossam.lecturestudio.android.core.ui.Note
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.core.ui.SwitchRow
import kr.hossam.lecturestudio.android.engine.lesson.MakeState
import kr.hossam.lecturestudio.android.engine.lesson.VideoMaker

/** 영상 만들기 전의 창. [onMake]는 자막을 영상 안에 넣을지를 받음 */
@Composable
internal fun MakeDialog(
    onClose: () -> Unit,
    onMake: (Boolean) -> Unit,
) {
    var captions by rememberSaveable { mutableStateOf(false) }
    val make = {
        onClose()
        onMake(captions)
    }
    val asks = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    // 허락하지 않아도 알림이 보이지 않을 뿐 영상은 만듦
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { make() }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.make_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.make_what))
                SwitchRow(R.string.make_captions, captions, R.string.make_captions_note) { captions = it }
                Note(stringResource(R.string.record_where))
            }
        },
        confirmButton = {
            TextButton({ if (asks) permission.launch(Manifest.permission.POST_NOTIFICATIONS) else make() }) {
                Text(stringResource(R.string.make_begin))
            }
        },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** 만드는 동안과 끝난 뒤에 앱 어느 화면에나 겹쳐 뜨는 작은 판. 다른 일을 막지 않음 */
@Composable
fun MakePanel(maker: VideoMaker) {
    val state by maker.state.collectAsStateWithLifecycle()
    when (val now = state) {
        MakeState.Idle -> Unit
        is MakeState.Making ->
            Panel(R.string.make_running, actions = { TextButton(maker::cancel) { Text(stringResource(R.string.action_cancel)) } }) {
                val percent = now.percent
                if (percent == null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Note(stringResource(R.string.make_checking))
                } else {
                    LinearProgressIndicator(progress = { percent / 100f }, Modifier.fillMaxWidth())
                    Note(stringResource(R.string.make_progress, now.title, percent, now.scenesLeft ?: 0))
                }
            }
        is MakeState.Done -> {
            val context = LocalContext.current
            Panel(
                R.string.make_done,
                actions = {
                    TextButton({ context.play(now.video) }) { Text(stringResource(R.string.record_open)) }
                    CloseButton(maker)
                },
            ) {
                Text(now.name)
                Note(stringResource(R.string.record_where))
                now.chapters?.let { Note(stringResource(R.string.make_chapters, it)) }
            }
        }
        is MakeState.Failed -> Panel(R.string.make_failed, actions = { CloseButton(maker) }) { Text(now.reason) }
        MakeState.Cancelled -> Panel(R.string.make_cancelled, actions = { CloseButton(maker) }) {}
    }
}

@Composable
private fun CloseButton(maker: VideoMaker) = TextButton(maker::forget) { Text(stringResource(R.string.action_close)) }

@Composable
private fun Panel(
    title: Int,
    actions: @Composable () -> Unit,
    content: @Composable () -> Unit,
) = Box(
    Modifier
        .fillMaxSize()
        .safeDrawingPadding()
        .padding(16.dp)
        .padding(bottom = 112.dp),
    Alignment.BottomEnd,
) {
    CoversDocument()
    Surface(Modifier.width(340.dp), MaterialTheme.shapes.medium, shadowElevation = 6.dp, tonalElevation = 3.dp) {
        Column(Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 4.dp), Arrangement.spacedBy(8.dp)) {
            Text(stringResource(title), fontWeight = FontWeight.SemiBold)
            Column(Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { content() }
            Row(Modifier.align(Alignment.End)) { actions() }
        }
    }
}

private fun Context.play(video: Uri) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(video, VIDEO_TYPE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    } catch (_: ActivityNotFoundException) {
        // 영상을 열 앱이 없음. 파일은 저장돼 있으므로 판을 그대로 둠
    }
}
