package kr.hossam.lecturestudio.android.feature.document.look

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kr.hossam.lecturestudio.android.core.ui.DISABLED
import kr.hossam.lecturestudio.android.core.ui.KEY_SIZE
import kr.hossam.lecturestudio.android.core.ui.KeyButton
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.feature.document.ink.HistoryButtons
import kr.hossam.lecturestudio.android.feature.document.ink.Separator
import kr.hossam.lecturestudio.android.feature.document.ink.Swatches
import kr.hossam.lecturestudio.android.feature.document.ink.ToolButton
import kr.hossam.lecturestudio.android.feature.document.ink.ToolIcon
import kr.hossam.lecturestudio.android.feature.document.ink.WidthBar
import kr.hossam.lecturestudio.android.feature.document.ink.WidthBars
import kr.hossam.lecturestudio.android.feature.document.ink.inkColor
import kr.hossam.lecturestudio.android.feature.document.ink.swatchEdge
import kr.hossam.lecturestudio.android.feature.document.organize.LOCKED_ALPHA

// 세 모양이 함께 쓰는 도구 단추

@Composable
internal fun ViewKey(kit: ToolKit) = ToolIcon(R.drawable.ic_view, R.string.ink_mode_view, kit.held == null, onClick = kit.onView)

@Composable
internal fun ToolKeys(
    kit: ToolKit,
    buttons: List<ToolButton>,
) {
    for (button in buttons) {
        ToolIcon(button.icon, button.label, kit.holds(button), kit.lockedLook()) { kit.onTool(button.tool) }
    }
}

@Composable
internal fun FadingKey(kit: ToolKit) {
    val fading = kit.fading ?: return
    ToolIcon(R.drawable.ic_fading_pen, R.string.ink_fading, fading && kit.held != null, onClick = kit.onFading)
}

@Composable
internal fun PictureKey(kit: ToolKit) {
    val pictures = kit.pictures ?: return
    Box(kit.lockedLook()) { pictures() }
}

@Composable
internal fun StepKeys(kit: ToolKit) = HistoryButtons(kit.canUndo, kit.canRedo, kit.onUndo, kit.onRedo)

private fun ToolKit.lockedLook() = if (locked) Modifier.alpha(LOCKED_ALPHA) else Modifier

/** 「보기」부터 그림까지 단추의 수 */
internal val ToolKit.toolCount
    get() = 1 + pens.size + (if (fading == null) 0 else 1) + inserts.size + if (pictures == null) 0 else 1

/** 색과 굵기를 줄에 놓는 방식. 자리가 모자란 만큼 단추 하나로 접음 */
internal enum class InkFit {
    ALL,

    /** 굵기만 단추 하나 */
    WIDTH_MENU,

    /** 색과 굵기가 단추 하나 */
    ONE_MENU,
}

internal fun ToolKit.inkWidth(fit: InkFit): Dp =
    when (fit) {
        InkFit.ALL -> KEY_SIZE * (palette.colors.size + palette.widths.size) + SEPARATOR
        InkFit.WIDTH_MENU -> KEY_SIZE * (palette.colors.size + 1) + SEPARATOR
        InkFit.ONE_MENU -> KEY_SIZE
    }

/** [room]에 들어가는 가장 넓은 방식 */
internal fun ToolKit.fitInk(room: Dp): InkFit = InkFit.entries.firstOrNull { inkWidth(it) <= room } ?: InkFit.ONE_MENU

/** 색과 굵기. [apart]면 둘 사이에 구분선을 둠 */
@Composable
internal fun InkKeys(
    kit: ToolKit,
    fit: InkFit,
    apart: Boolean = true,
) {
    if (fit == InkFit.ONE_MENU) return InkMenuKey(kit, colorsToo = true)
    Swatches(kit.palette.colors, kit.palette.color, kit.onColor)
    if (apart) Separator()
    if (fit == InkFit.ALL) WidthBars(kit.palette.widths, kit.palette.width, kit.onWidth) else InkMenuKey(kit, colorsToo = false)
}

/** 지금 굵기(와 색)를 보이고, 누르면 고르는 판이 뜨는 단추 */
@Composable
private fun InkMenuKey(
    kit: ToolKit,
    colorsToo: Boolean,
) {
    var open by remember { mutableStateOf(false) }
    val palette = kit.palette
    val usable = palette.width != null || colorsToo && palette.color != null
    Box {
        KeyButton(stringResource(if (colorsToo) R.string.ink_color_width else R.string.ink_widths), enabled = usable, onClick = {
            open =
                true
        }) {
            val color = palette.color?.takeIf { colorsToo }
            Column(
                Modifier.alpha(if (usable) 1f else DISABLED),
                Arrangement.spacedBy(5.dp),
                Alignment.CenterHorizontally,
            ) {
                if (color != null) {
                    Box(
                        Modifier
                            .size(
                                18.dp,
                            ).background(inkColor(palette.colors[color]), CircleShape)
                            .border(1.dp, swatchEdge(), CircleShape),
                    )
                }
                WidthBar(palette.widths.indexOf(palette.width).coerceAtLeast(0))
            }
            Icon(painterResource(R.drawable.ic_down), contentDescription = null, Modifier.padding(start = 2.dp).size(12.dp))
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            // 색이 많아도 판이 화면보다 넓어지지 않게 줄을 나눔
            if (colorsToo && palette.color != null) {
                for ((line, colors) in palette.colors.chunked(COLORS_IN_ROW).withIndex()) {
                    val first = line * COLORS_IN_ROW
                    Row(Modifier.padding(horizontal = 8.dp)) { Swatches(colors, palette.color - first, { kit.onColor(first + it) }, first) }
                }
            }
            if (palette.width != null) {
                Row(Modifier.padding(horizontal = 8.dp)) {
                    WidthBars(palette.widths, palette.width) {
                        kit.onWidth(it)
                        open = false
                    }
                }
            }
        }
    }
}

/** 구분선이 양옆 여백까지 차지하는 폭 */
internal val SEPARATOR = 13.dp

private const val COLORS_IN_ROW = 5
