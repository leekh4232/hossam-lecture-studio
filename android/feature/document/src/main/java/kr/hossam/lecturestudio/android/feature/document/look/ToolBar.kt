package kr.hossam.lecturestudio.android.feature.document.look

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kr.hossam.lecturestudio.android.core.ui.KEY_SIZE
import kr.hossam.lecturestudio.android.core.ui.LocalBarUpright
import kr.hossam.lecturestudio.android.feature.document.ink.Separator

/** 문서 위에 뜨는 도구 막대. 무대의 도구와, 한 줄 정리에서 옮긴 도구 줄. 자리에 다 들어가면 한 줄, 아니면 두 줄로 늘어섬. [lead]는 손잡이 다음의 쪽 단추 */
@Composable
internal fun ToolBar(
    kit: ToolKit,
    floats: Floats,
    lead: (@Composable () -> Unit)? = null,
) = BoxWithConstraints {
    val upright = LocalBarUpright.current
    val length = (if (upright) maxHeight else maxWidth) - PADDING * 2
    val leadRoom = if (lead == null) 0.dp else (if (upright) KEY_SIZE else LEAD_MAX) + SEPARATOR
    val steps = KEY_SIZE * 2 + SEPARATOR
    val rest = leadRoom + KEY_SIZE * (1 + kit.toolCount) + SEPARATOR + steps
    // 세로로 서면 폭을 아끼는 것이 먼저라 색을 접고라도 한 줄로 둠
    val least = if (upright) InkFit.ONE_MENU else InkFit.WIDTH_MENU
    val tools =
        @Composable {
            BarHandle(kit, floats)
            if (lead != null) {
                lead()
                Separator()
            }
            AllToolKeys(kit)
        }
    Surface(shape = MaterialTheme.shapes.medium, shadowElevation = 4.dp) {
        if (rest + kit.inkWidth(least) <= length) {
            BarLine {
                tools()
                Separator()
                InkKeys(kit, kit.fitInk(length - rest))
                Separator()
                StepKeys(kit)
            }
        } else {
            val inks =
                @Composable {
                    BarLine {
                        InkKeys(kit, kit.fitInk(length - steps))
                        Separator()
                        StepKeys(kit)
                    }
                }
            if (upright) {
                Row {
                    BarLine(tools)
                    inks()
                }
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    BarLine(tools)
                    inks()
                }
            }
        }
    }
}

/** 막대의 한 줄. 아주 좁은 창에서는 밀어 봄 */
@Composable
private fun BarLine(content: @Composable () -> Unit) {
    val scroll = rememberScrollState()
    if (LocalBarUpright.current) {
        Column(Modifier.verticalScroll(scroll).padding(PADDING), horizontalAlignment = Alignment.CenterHorizontally) { content() }
    } else {
        Row(Modifier.horizontalScroll(scroll).padding(PADDING), verticalAlignment = Alignment.CenterVertically) { content() }
    }
}

@Composable
internal fun AllToolKeys(kit: ToolKit) {
    ViewKey(kit)
    ToolKeys(kit, kit.pens)
    FadingKey(kit)
    ToolKeys(kit, kit.inserts)
    PictureKey(kit)
}

private val PADDING = 6.dp

/** 맨 앞 쪽 단추가 가장 넓을 때(「1234 / 1234」) */
private val LEAD_MAX = 140.dp
