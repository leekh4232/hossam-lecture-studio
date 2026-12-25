package kr.hossam.lecturestudio.android.feature.document.ink

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kr.hossam.lecturestudio.android.core.model.InkStyle
import kr.hossam.lecturestudio.android.core.model.InkTool
import kr.hossam.lecturestudio.android.core.model.InkTools
import kr.hossam.lecturestudio.android.core.model.PenKind
import kr.hossam.lecturestudio.android.core.model.PenLook
import kr.hossam.lecturestudio.android.core.model.Pt
import kr.hossam.lecturestudio.android.core.ui.LocalBarUpright
import kr.hossam.lecturestudio.android.core.ui.R
import kotlin.math.PI
import kotlin.math.sin

/** 펜 종류를 고르는 칸. 종류마다 고른 색과 굵기로 그은 견본을 보임 */
@Composable
internal fun PenKinds(
    tools: InkTools,
    onPick: (PenKind) -> Unit,
) {
    val cells =
        @Composable {
            for (kind in PenKind.entries) {
                val style = tools.copy(penKind = kind).style(InkTool.PEN) ?: continue
                PenCell(kind, style, selected = kind == tools.penKind) { onPick(kind) }
            }
        }
    if (LocalBarUpright.current) Column { cells() } else Row { cells() }
}

@Composable
private fun PenCell(
    kind: PenKind,
    style: InkStyle,
    selected: Boolean,
    onPick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(8.dp)
    Column(
        Modifier.selectable(selected, role = Role.RadioButton, onClick = onPick).padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        PenSample(
            // 굵은 펜도 칸을 넘지 않게 함
            style.copy(width = style.width.coerceAtMost(SAMPLE_WIDTH)),
            Modifier
                .size(SAMPLE_WIDE.dp, SAMPLE_HIGH.dp)
                .background(Color.White, shape)
                .border(if (selected) 2.dp else 1.dp, if (selected) colors.primary else colors.outlineVariant, shape),
        )
        Text(stringResource(kind.label), fontSize = 12.sp)
    }
}

/** 약하게 시작해 세게 끝나는 물결. 연필 같은 펜은 문서에 긋는 것과 같은 셈으로 그림 */
@Composable
private fun PenSample(
    style: InkStyle,
    modifier: Modifier,
) {
    // 종이의 결을 처음 만들 때는 시간이 걸리므로 메인 스레드에서 그리지 않음
    val drawing by produceState<PenDrawing?>(null, style) {
        value =
            withContext(Dispatchers.Default) {
                PenDrawing.of(style, gap = 0f, Offset.Zero, scale = 1f)?.also {
                    SAMPLE.forEach(it::add)
                    it.finish()
                    it.update(done = true)
                }
            }
    }
    Canvas(modifier) {
        scale(density, Offset.Zero) {
            val shown = drawing
            if (shown != null) {
                shown.draw(drawContext.canvas.nativeCanvas)
            } else if (style.pen.look == PenLook.Line) {
                drawPath(pathOf(listOf(SAMPLE), Offset.Zero, 1f), inkColor(style.color, style.opacity), style = roundStroke(style.width))
            }
        }
    }
}

private val PenKind.label: Int
    @StringRes get() =
        when (this) {
            PenKind.BALL -> R.string.ink_pen_ball
            PenKind.PENCIL -> R.string.ink_pen_pencil
            PenKind.FOUNTAIN -> R.string.ink_pen_fountain
            PenKind.SIGN -> R.string.ink_pen_sign
            PenKind.CRAYON -> R.string.ink_pen_crayon
        }

// 견본 칸의 크기(dp). 견본에서는 1pt를 1dp로 봄
private const val SAMPLE_WIDE = 60
private const val SAMPLE_HIGH = 34
private const val SAMPLE_WIDTH = 10f

private val SAMPLE =
    List(25) {
        val t = it / 24f
        Pt(SAMPLE_WIDE * (0.16f + 0.68f * t), SAMPLE_HIGH * (0.5f - 0.2f * sin(2 * PI.toFloat() * t)), pressure = 0.15f + 0.75f * t)
    }
