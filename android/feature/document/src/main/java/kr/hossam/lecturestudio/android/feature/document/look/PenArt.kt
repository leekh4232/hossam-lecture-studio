package kr.hossam.lecturestudio.android.feature.document.look

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import kr.hossam.lecturestudio.android.core.model.InkTool
import kr.hossam.lecturestudio.android.core.ui.LocalCaseColors

// 시안(android.html)의 PEN_ART. 촉이 위로 오고 촉과 몸통이 고른 색을 따라감. 얼굴은 색이 바뀌어도 보이게 흰 이름표 위에 그림

/** 펜, 형광펜, 지우개의 그림. [ink]는 그 도구에 고른 색이고 지우개는 쓰지 않음. 펜이 [turn]도 돌아가 있으면 얼굴만 거꾸로 돌려 바로 보이게 함 */
internal fun Modifier.penArt(
    tool: InkTool,
    ink: Color,
    turn: Int = 0,
) = drawBehind {
    scale(size.width / ART_WIDTH, Offset.Zero) {
        when (tool) {
            InkTool.MARKER -> drawMarker(ink, turn)
            InkTool.ERASER -> drawRubber(turn)
            else -> drawPen(ink, turn)
        }
    }
}

private fun DrawScope.drawPen(
    ink: Color,
    turn: Int,
) {
    drawPath(PEN_WOOD, WOOD)
    drawPath(PEN_TIP, ink)
    drawPath(PEN_BODY, ink)
    drawFace(46f, PEN_FACE, turn)
}

private fun DrawScope.drawMarker(
    ink: Color,
    turn: Int,
) {
    drawPath(MARKER_TIP, ink)
    drawRoundRect(Color.White, Offset(19f, 24f), Size(28f, 13f), CornerRadius(5f))
    drawRoundRect(ink, Offset(13f, 34f), Size(40f, 126f), CornerRadius(13f))
    drawFace(48f, MARKER_FACE, turn) { drawPath(MARKER_MOUTH, TONGUE) }
}

private fun DrawScope.drawRubber(turn: Int) {
    drawRoundRect(RUBBER, Offset(13f, 14f), Size(40f, 70f), CornerRadius(14f))
    drawFace(27f, RUBBER_FACE, turn)
    drawRect(SLEEVE, Offset(11f, 62f), Size(44f, 98f))
    drawRect(Color.White, Offset(11f, 70f), Size(44f, 8f))
}

/** 흰 이름표 위의 눈과 입([lines])과 볼 */
private fun DrawScope.drawFace(
    y: Float,
    lines: Path,
    turn: Int,
    fill: DrawScope.() -> Unit = {},
) = withTransform({
    translate(top = y)
    rotate(-turn.toFloat(), Offset(33f, 12.5f))
}) {
    drawRoundRect(Color.White, Offset(19f, 0f), Size(28f, 25f), CornerRadius(10f))
    fill()
    drawPath(lines, FACE, style = Stroke(2f, cap = StrokeCap.Round))
    for (x in listOf(23.5f, 42.5f)) drawOval(CHEEK, Offset(x - 2.6f, 13.2f), Size(5.2f, 3.6f))
}

/** 펜 아래쪽을 덮는 주머니와 바느질 선 */
@Composable
internal fun PenPocket(modifier: Modifier) {
    val colors = LocalCaseColors.current
    Spacer(
        modifier.drawWithCache {
            val top = size.height - 36.dp.toPx()
            val stitch = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))
            val radius = CornerRadius(14.dp.toPx())
            onDrawBehind {
                // 아래 모서리의 둥근 곳은 잘려 보이지 않음
                drawRoundRect(colors.pocket, Offset(0f, top), Size(size.width, size.height - top + radius.y), radius)
                val y = top + 7.dp.toPx()
                drawLine(colors.stitch, Offset(8.dp.toPx(), y), Offset(size.width - 8.dp.toPx(), y), 2.dp.toPx(), pathEffect = stitch)
            }
        },
    )
}

private fun path(text: String) = PathParser().parsePathString(text).toPath()

private const val ART_WIDTH = 66f
private val WOOD = Color(0xFFF7D9AE)
private val FACE = Color(0xFF43375C)
private val CHEEK = Color(0xFFFFB3C9)
private val TONGUE = Color(0xFFFF8FAB)
private val RUBBER = Color(0xFFFFC2D3)
private val SLEEVE = Color(0xFF8ED6C8)

private val PEN_WOOD = path("M22 28L33 4l11 24z")
private val PEN_TIP = path("M28.4 14L33 4l4.6 10q-4.6 3-9.2 0z")
private val PEN_BODY = path("M16 34q0-7 6-7 3 5 5.5 0 5.5 5 11 0 2.5 5 5.5 0 6 0 6 7v114H16z")
private val PEN_FACE = path("M28 9v2M38 9v2M30 15.5q3 3.5 6 0")
private val MARKER_TIP = path("M24 14q9-11 18 0v14H24z")
private val MARKER_FACE = path("M26 10q2-2.5 4 0M38 9v2M30 15q3 4.5 6 0z")
private val MARKER_MOUTH = path("M30 15q3 4.5 6 0z")
private val RUBBER_FACE = path("M26 10q2 2 4 0M36 10q2 2 4 0M31.5 16h3")
