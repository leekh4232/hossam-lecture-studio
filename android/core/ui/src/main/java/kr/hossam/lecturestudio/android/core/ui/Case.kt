package kr.hossam.lecturestudio.android.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.unit.dp
import kr.hossam.lecturestudio.android.core.model.BarEdge

// 필통 모양의 꾸밈. 문서 화면과 첫 화면이 함께 씀

/** 마스킹테이프: 비치는 [color] 위에 비스듬한 흰 줄 */
fun Modifier.tape(color: Color): Modifier =
    drawBehind {
        val step = 11.3.dp.toPx()
        val stripes =
            Brush.linearGradient(
                0f to Color.Transparent,
                0.5f to Color.Transparent,
                0.5f to Color.White.copy(alpha = 0.3f),
                1f to Color.White.copy(alpha = 0.3f),
                start = Offset(0f, step),
                end = Offset(step, 0f),
                tileMode = TileMode.Repeated,
            )
        drawRect(color)
        drawRect(stripes)
    }

/** 물방울무늬 바탕 */
@Composable
fun Modifier.dots(): Modifier {
    val back = MaterialTheme.colorScheme.surfaceDim
    val dot = LocalCaseColors.current.dot
    return drawWithCache {
        val step = 22.dp.roundToPx()
        val tile = ImageBitmap(step, step)
        val paint =
            Paint().apply {
                color = dot
                isAntiAlias = true
            }
        Canvas(tile).drawCircle(Offset(step / 2f, step / 2f), 1.6.dp.toPx(), paint)
        val brush = ShaderBrush(ImageShader(tile, TileMode.Repeated, TileMode.Repeated))
        onDrawBehind {
            drawRect(back)
            drawRect(brush)
        }
    }
}

/** 필통. 안의 단추는 필통 색에 맞춤. [shape]는 화면 끝에 붙은 쪽을 곧게 둔 모양([trayShape]) */
@Composable
fun CaseTray(
    shape: Shape,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val case = LocalCaseColors.current
    val colors =
        MaterialTheme.colorScheme.copy(
            secondaryContainer = Color.White,
            onSecondaryContainer = PLUM,
            outlineVariant = case.onTray.copy(alpha = 0.25f),
        )
    MaterialTheme(colors, shapes = MaterialTheme.shapes) {
        CompositionLocalProvider(LocalContentColor provides case.onTray) {
            // 펜이 필통 밖으로 나오므로 자르지 않음
            Box(modifier.background(case.tray, shape)) { content() }
        }
    }
}

/** [edge]에 붙은 필통의 모양 */
fun trayShape(edge: BarEdge): Shape {
    val round = 26.dp
    return when (edge) {
        BarEdge.BOTTOM -> RoundedCornerShape(topStart = round, topEnd = round)
        BarEdge.TOP -> RoundedCornerShape(bottomStart = round, bottomEnd = round)
        BarEdge.LEFT -> RoundedCornerShape(topEnd = round, bottomEnd = round)
        BarEdge.RIGHT -> RoundedCornerShape(topStart = round, bottomStart = round)
        BarEdge.FLOAT -> RoundedCornerShape(round)
    }
}

private val PLUM = Color(0xFF43375C)
