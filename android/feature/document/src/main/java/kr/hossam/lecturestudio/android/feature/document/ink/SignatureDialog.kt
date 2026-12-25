package kr.hossam.lecturestudio.android.feature.document.ink

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kr.hossam.lecturestudio.android.core.data.signature.Signature
import kr.hossam.lecturestudio.android.core.model.InkMath
import kr.hossam.lecturestudio.android.core.model.Pt
import kr.hossam.lecturestudio.android.core.ui.R

/** 손글씨 서명(S17): 저장한 서명을 고르거나 새로 써서 저장하고 넣음 */
@Composable
internal fun SignatureDialog(session: InkSession) {
    if (!session.signing) return
    val saved by session.signatures.all.collectAsStateWithLifecycle(emptyList())
    val lines = remember { mutableStateListOf<List<Pt>>() }
    AlertDialog(
        onDismissRequest = session::closeSigning,
        // 칸 밖으로 나간 선이 창을 닫지 않게 함
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text(stringResource(R.string.ink_signature)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (saved.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(saved, key = { it.id }) { SavedSignature(session, it) }
                    }
                }
                SignaturePad(lines)
                Text(stringResource(R.string.sign_hint), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            Button(onClick = { session.saveSignature(lines.toList()) }, enabled = lines.isNotEmpty()) {
                Text(stringResource(R.string.sign_save))
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = lines::clear, enabled = lines.isNotEmpty()) { Text(stringResource(R.string.sign_again)) }
                TextButton(onClick = session::closeSigning) { Text(stringResource(R.string.action_cancel)) }
            }
        },
    )
}

@Composable
private fun SavedSignature(
    session: InkSession,
    signature: Signature,
) {
    val label = stringResource(R.string.sign_use)
    Row(
        Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, CORNER).background(Color.White, CORNER),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(
            Modifier
                .clickable(onClickLabel = label) { session.putSignature(signature) }
                .padding(8.dp)
                .size(width = 110.dp, height = 54.dp),
        ) {
            val scale = minOf(size.width / signature.width, size.height / signature.height)
            val corner = Offset(size.width - signature.width * scale, size.height - signature.height * scale) / 2f
            drawSignature(signature.lines, corner, scale)
        }
        IconButton(onClick = { session.deleteSignature(signature) }) {
            Icon(painterResource(R.drawable.ic_close), stringResource(R.string.sign_delete), tint = Color.DarkGray)
        }
    }
}

/** 쓴 선을 [lines]에 더함. 좌표는 폭 [PAD_WIDTH]인 칸 기준 */
@Composable
private fun SignaturePad(lines: SnapshotStateList<List<Pt>>) {
    var live by remember { mutableStateOf(emptyList<Pt>()) }
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(PAD_WIDTH / PAD_HEIGHT)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CORNER)
            .background(Color.White, CORNER),
    ) {
        Canvas(
            Modifier.fillMaxSize().pointerInput(lines) {
                val unit = size.width / PAD_WIDTH
                val at = { p: Offset -> Pt((p.x / unit).coerceIn(0f, PAD_WIDTH), (p.y / unit).coerceIn(0f, PAD_HEIGHT)) }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    val line = mutableListOf(at(down.position))
                    do {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        change.historical.mapTo(line) { at(it.position) }
                        line += at(change.position)
                        live = line.toList()
                        change.consume()
                    } while (change.pressed)
                    lines += InkMath.smooth(line, JITTER)
                    live = emptyList()
                }
            },
        ) {
            val unit = size.width / PAD_WIDTH
            val base = PAD_HEIGHT * 0.82f * unit
            drawLine(Color.LightGray, Offset(30 * unit, base), Offset(size.width - 30 * unit, base))
            drawSignature(lines + listOf(live), Offset.Zero, unit)
        }
    }
}

private fun DrawScope.drawSignature(
    lines: List<List<Pt>>,
    corner: Offset,
    scale: Float,
) = drawPath(pathOf(lines, corner, scale), inkColor(SIGNATURE_STYLE.color), style = roundStroke(SIGNATURE_STYLE.width * scale))

private const val PAD_WIDTH = 360f
private const val PAD_HEIGHT = 110f
private const val JITTER = 1.5f
private val CORNER = RoundedCornerShape(12.dp)
