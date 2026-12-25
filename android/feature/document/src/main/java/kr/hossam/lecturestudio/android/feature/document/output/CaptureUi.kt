package kr.hossam.lecturestudio.android.feature.document.output

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kr.hossam.lecturestudio.android.core.model.FloatRect
import kr.hossam.lecturestudio.android.core.model.InkMath
import kr.hossam.lecturestudio.android.core.model.Pt
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.core.ui.shareFile
import kr.hossam.lecturestudio.android.core.ui.sharedUri
import kr.hossam.lecturestudio.android.feature.document.DocumentViewModel
import kr.hossam.lecturestudio.android.feature.document.ink.Bar
import kr.hossam.lecturestudio.android.feature.document.ink.onScreen
import kr.hossam.lecturestudio.android.feature.document.reader.PageCanvasState
import java.io.File

/** 영역 캡처에서 쪽 위에 사각형을 끌어 고르게 함. 쪽 판과 같은 자리에 겹치고, 입력을 모두 받음. [onPick]은 쪽과 쪽 좌표를 받음 */
@Composable
internal fun CaptureOverlay(
    canvas: PageCanvasState,
    onPick: (Int, FloatRect) -> Unit,
    onCancel: () -> Unit,
) {
    var picked by remember(canvas) { mutableStateOf<Pair<Int, FloatRect>?>(null) }
    val color = MaterialTheme.colorScheme.primary
    BackHandler(onBack = onCancel)
    Box(Modifier.fillMaxSize()) {
        Canvas(
            Modifier.matchParentSize().pointerInput(canvas) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    val g = canvas.geometry ?: return@awaitEachGesture
                    val from = g.screenToPage(down.position.x, down.position.y, canvas.view) ?: return@awaitEachGesture
                    val finished =
                        drag(down.id) {
                            it.consume()
                            val to = g.screenOntoPage(from.page, it.position.x, it.position.y, canvas.view)
                            picked = from.page to InkMath.bounds(listOf(Pt(from.x, from.y), to))
                        }
                    val area = picked?.second
                    picked = null
                    // 아주 작게 끈 것은 잘못 누른 것으로 보고 계속 기다림
                    if (finished && area != null && minOf(area.width, area.height) >= SMALLEST) onPick(from.page, area)
                }
            },
        ) {
            val (page, area) = picked ?: return@Canvas
            val box = canvas.geometry?.onScreen(page, area, canvas.view) ?: return@Canvas
            drawRect(color.copy(alpha = 0.15f), box.topLeft, box.size)
            drawRect(color, box.topLeft, box.size, style = Stroke(2.dp.toPx()))
        }
        Bar(Modifier.align(Alignment.TopCenter).padding(16.dp)) {
            Text(stringResource(R.string.capture_hint), Modifier.padding(start = 14.dp))
            TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) }
        }
    }
}

/** 영역을 고르는 동안의 Esc: 그만둠 */
internal fun DocumentViewModel.onCaptureKey(event: KeyEvent): Boolean {
    if (!state.value.capturing || event.type != KeyEventType.KeyDown || event.key != Key.Escape) return false
    capture(false)
    return true
}

/** 캡처한 그림 [file]을 어디로 보낼지. 고를 때만 다른 앱에 넘어감 */
@Composable
internal fun CapturedDialog(
    file: File,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onClose,
        icon = { Icon(painterResource(R.drawable.ic_crop), contentDescription = null) },
        title = { Text(stringResource(R.string.capture_menu)) },
        text = { Text(stringResource(R.string.capture_done)) },
        confirmButton = {
            Button(
                onClick = {
                    onClose()
                    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(context.pictureClip(file))
                },
            ) { Text(stringResource(R.string.capture_copy)) }
        },
        dismissButton = {
            TextButton(onClick = onClose) { Text(stringResource(R.string.action_cancel)) }
            TextButton(
                onClick = {
                    onClose()
                    context.shareFile(context.pictureClip(file), "image/png")
                },
            ) { Text(stringResource(R.string.action_share)) }
        },
    )
}

private fun Context.pictureClip(file: File): ClipData = ClipData.newUri(contentResolver, null, sharedUri(file))

private const val SMALLEST = 3f
