package kr.hossam.lecturestudio.android.feature.document.web

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.res.stringResource
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.feature.document.ink.Bar
import kr.hossam.lecturestudio.android.feature.document.ink.PenChoices
import kr.hossam.lecturestudio.android.feature.document.ink.Separator
import kr.hossam.lecturestudio.android.feature.document.ink.looseToolKit
import kr.hossam.lecturestudio.android.feature.document.ink.onKey
import kr.hossam.lecturestudio.android.feature.document.ink.turnOf
import kr.hossam.lecturestudio.android.feature.document.look.FadingKey
import kr.hossam.lecturestudio.android.feature.document.look.StepKeys
import kr.hossam.lecturestudio.android.feature.document.look.ToolKeys

/** 녹화하는 동안 문서 밖에 두는 막대. 녹화 단추는 밀리지 않는 맨 앞에 둠 */
@Composable
internal fun WebStageBar(
    viewModel: WebDocumentViewModel,
    record: @Composable () -> Unit,
) {
    val ink = viewModel.ink
    val kit = looseToolKit(ink)
    Bar(lead = record) {
        TextButton(onClick = kit.onView, enabled = ink.markup) { Text(stringResource(R.string.ink_mode_view)) }
        ToolKeys(kit, kit.pens)
        FadingKey(kit)
        PenChoices(ink.tools, ink.held, ink.fadingPen.takeIf { ink.fading }, { ink.pickColor(it) }, ink::pickWidth)
        Separator()
        StepKeys(kit)
        viewModel.page.slide?.let { SlideButtons(it, viewModel.page::turn) }
    }
}

/** 블루투스 자판의 단축키. 쪽을 넘기는 키로는 한 화면씩 움직임(Slidev는 쪽을 넘김). 문서의 입력 칸에 쓰는 글은 받지 않음. 받아 쓴 키면 참 */
internal fun WebDocumentViewModel.onKey(event: KeyEvent): Boolean {
    if (page.typing) return false
    page.turn(next = ink.turnOf(event) ?: return ink.onKey(event))
    return true
}
