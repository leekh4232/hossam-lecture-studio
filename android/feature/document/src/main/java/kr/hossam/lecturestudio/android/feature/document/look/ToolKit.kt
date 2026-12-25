package kr.hossam.lecturestudio.android.feature.document.look

import androidx.compose.runtime.Composable
import kr.hossam.lecturestudio.android.core.model.BarPlace
import kr.hossam.lecturestudio.android.core.model.InkTool
import kr.hossam.lecturestudio.android.core.model.InkTools
import kr.hossam.lecturestudio.android.feature.document.ink.ToolButton

/**
 * 도구 단추가 보일 것과 할 일. PDF와 웹뷰 문서가 저마다 만들고, 화면 모양은 [ToolKeys]의 부품을 늘어놓기만 함.
 * 색이나 굵기가 없는 도구를 쥐어도 단추의 자리가 움직이지 않게, 펜의 것을 흐리게 보임
 */
internal class ToolKit(
    /** 긋는 도구: 펜, 형광펜, 지우개 */
    val pens: List<ToolButton>,
    /** 글 고르기와 쪽에 넣는 도구. 웹뷰 문서에는 없음 */
    val inserts: List<ToolButton>,
    /** 그림과 서명을 고르는 단추 하나. 웹뷰 문서에는 없음 */
    val pictures: (@Composable () -> Unit)?,
    /** 쥔 도구. 「보기」면 null */
    val held: InkTool?,
    /** 지워지는 펜을 쥐었는지. 이 펜이 없는 문서면 null */
    val fading: Boolean?,
    /** 문서가 메모·주석을 막아 두었는지. 단추를 흐리게 두지만, 까닭을 알리려고 누를 수 있음 */
    val locked: Boolean,
    val tools: InkTools,
    val palette: Palette,
    val canUndo: Boolean,
    val canRedo: Boolean,
    /** 긋거나 지우는 중인지. 획마다 막대를 다시 그리지 않게, 쓰는 곳에서 읽음 */
    val drawing: () -> Boolean,
    /** 쥔 도구의 방식 띠. 보일 것이 없으면 null */
    val strip: (@Composable () -> Unit)?,
    val onView: () -> Unit,
    val onTool: (InkTool) -> Unit,
    val onFading: () -> Unit,
    val onColor: (Int) -> Unit,
    val onWidth: (Float) -> Unit,
    val onUndo: () -> Unit,
    val onRedo: () -> Unit,
    /** 지금 화면 모양에서 도구 막대를 둔 자리 */
    val place: BarPlace,
    val onPlace: (BarPlace) -> Unit,
) {
    /** 지워지는 펜은 펜으로 치므로 따로 가림 */
    fun holds(button: ToolButton) = held == button.tool && fading != true
}

/** 보일 색과 굵기. 고른 것([color]는 자리)이 없으면 null이고 누를 수 없음 */
internal class Palette(
    val colors: List<Int>,
    val color: Int?,
    val widths: List<Float>,
    val width: Float?,
)

/** 도구 [held]의 색과 굵기. 없는 것은 펜의 것을 대신 보임 */
internal fun InkTools.palette(held: InkTool): Palette {
    val own = presetsOf(held)
    val pen = presetsOf(InkTool.PEN)
    return Palette(
        colors = own.colors.ifEmpty { pen.colors },
        color = color(held),
        widths = own.widths.ifEmpty { pen.widths },
        width = if (own.widths.isEmpty()) null else width(held),
    )
}
