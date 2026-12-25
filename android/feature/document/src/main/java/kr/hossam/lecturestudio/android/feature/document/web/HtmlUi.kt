package kr.hossam.lecturestudio.android.feature.document.web

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kr.hossam.lecturestudio.android.core.ui.ActionButton
import kr.hossam.lecturestudio.android.core.ui.R

/** 원래 모양과 다르게 보이는 까닭을 알리는 띠. 옆 파일이 있어야 하면 폴더를 고르게 함 */
@Composable
internal fun HtmlBanners(
    viewModel: WebDocumentViewModel,
    site: HtmlSite,
) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { if (it != null) viewModel.pickFolder(it) }
    if (viewModel.needsFolder(site)) {
        Banner(R.string.html_needs_folder, onClose = { viewModel.folderHidden = true }) {
            // 고르기 창을 문서가 있는 폴더에서 엶
            TextButton(onClick = { picker.launch(viewModel.uri) }) { Text(stringResource(R.string.html_pick_folder)) }
        }
    }
    if (viewModel.tellsBlocked) Banner(R.string.html_blocked, onClose = { viewModel.blockedHidden = true })
}

private fun WebDocumentViewModel.needsFolder(site: HtmlSite) = site.needsFolder && !folderHidden

private val WebDocumentViewModel.tellsBlocked get() = page.blocked && !blockedHidden

internal fun WebDocumentViewModel.hasBanner(site: HtmlSite) = needsFolder(site) || tellsBlocked

@Composable
private fun Banner(
    text: Int,
    onClose: () -> Unit,
    action: @Composable () -> Unit = {},
) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.tertiaryContainer)
            .heightIn(min = 48.dp)
            .padding(start = 16.dp),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically,
    ) {
        Text(stringResource(text), Modifier.weight(1f), color = MaterialTheme.colorScheme.onTertiaryContainer, fontSize = 13.sp)
        action()
        ActionButton(R.drawable.ic_close, R.string.action_close, onClick = onClose)
    }
}

/** 「← 3 / 12 →」. 전체 수를 모르면 「← 3 →」 */
@Composable
internal fun SlideButtons(
    slide: WebSlide,
    onTurn: (Boolean) -> Unit,
) {
    ActionButton(R.drawable.ic_back, R.string.ink_prev_page) { onTurn(false) }
    // 슬라이드 모아 보기처럼 쪽 번호가 없는 화면이면 비움
    if (slide.number > 0) Text(listOfNotNull(slide.number, slide.total).joinToString(" / "), fontSize = 13.sp)
    ActionButton(R.drawable.ic_back, R.string.ink_next_page, modifier = Modifier.rotate(180f)) { onTurn(true) }
}
