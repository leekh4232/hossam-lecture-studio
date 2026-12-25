package kr.hossam.lecturestudio.android

import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kr.hossam.lecturestudio.android.core.model.DocumentKind
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.feature.document.DocumentHost
import kr.hossam.lecturestudio.android.feature.document.DocumentScreen
import kr.hossam.lecturestudio.android.feature.document.DocumentViewModel
import kr.hossam.lecturestudio.android.feature.document.TabDocument
import kr.hossam.lecturestudio.android.feature.document.lesson.DraftScreen
import kr.hossam.lecturestudio.android.feature.document.lesson.DraftViewModel
import kr.hossam.lecturestudio.android.feature.document.lesson.LessonScreen
import kr.hossam.lecturestudio.android.feature.document.lesson.LessonViewModel
import kr.hossam.lecturestudio.android.feature.document.web.WebDocumentScreen
import kr.hossam.lecturestudio.android.feature.document.web.WebDocumentViewModel

/** [tab]의 문서 화면. 문서 종류를 알아낸 뒤에 그림 */
@Composable
internal fun TabContent(
    container: AppContainer,
    tabs: OpenTabs,
    tab: DocumentTab,
    host: DocumentHost,
) {
    val uri = Uri.parse(tab.uri)
    val openUris = { tabs.list.map { it.uri } }
    val context = LocalContext.current
    LaunchedEffect(tab) {
        if (tab.kind == null) tab.kind = withContext(Dispatchers.IO) { container.files.kind(uri) }
    }
    when (val kind = tab.kind) {
        null -> Unit
        DocumentKind.PDF -> {
            val document =
                viewModel(tab) {
                    DocumentViewModel(
                        uri,
                        container.files,
                        container.storage,
                        container.recent,
                        container.thumbnails,
                        container.engine,
                        container.saver,
                        container.workFiles,
                        container.captures,
                        container.drafts,
                        container.bookmarks,
                        container.settings,
                        container.signatures,
                        openUris,
                        container.closeScope,
                        startsWriting = tabs.takeFresh(tab.uri),
                    )
                }
            tab.Follow(document, tabs)
            DocumentScreen(document, host)
        }
        DocumentKind.MARKDOWN, DocumentKind.NOTEBOOK, DocumentKind.HTML -> {
            val document =
                viewModel(tab) {
                    WebDocumentViewModel(
                        context,
                        uri,
                        kind,
                        container.files,
                        container.recent,
                        container.saver,
                        container.workFiles,
                        container.settings,
                        openUris,
                        container.closeScope,
                    )
                }
            tab.Follow(document, tabs)
            WebDocumentScreen(document, host)
        }
        DocumentKind.LESSON -> {
            val document =
                viewModel(tab) {
                    LessonViewModel(
                        context,
                        uri,
                        container.files,
                        container.recent,
                        container.lessons,
                        container.lessonSaving,
                        container.videoMaker,
                        container.settings,
                        openUris,
                        container.closeScope,
                    )
                }
            tab.Follow(document, tabs)
            LessonScreen(document, host)
        }
        DocumentKind.DRAFT -> {
            val document =
                viewModel(tab) {
                    DraftViewModel(
                        uri,
                        container.files,
                        container.storage,
                        container.recent,
                        container.lessons,
                        container.lessonSaving,
                        container.approvals,
                        container.closeScope,
                    )
                }
            tab.Follow(document, tabs)
            DraftScreen(document, host)
        }
    }
}

@Composable
private fun DocumentTab.Follow(
    opened: TabDocument,
    tabs: OpenTabs,
) {
    SideEffect { document = opened }
    LaunchedEffect(opened) { opened.names.collect { if (it.isNotEmpty()) name = it } }
    LaunchedEffect(opened) { opened.addresses.collect { tabs.move(this@Follow, it) } }
}

/** 탭 때문에 뜨는 알림 창 */
internal enum class TabNotice(
    @param:StringRes val title: Int,
    @param:StringRes val text: Int,
) {
    /** 최대 탭 수에 닿아 열지 않음 */
    FULL(R.string.tabs_full_title, R.string.tabs_full),

    /** 앱이 꺼지면서 되살리지 못한 판서가 있음 */
    LOST(R.string.tabs_lost_title, R.string.tabs_lost),
}

@Composable
internal fun NoticeDialog(
    @StringRes title: Int,
    text: String,
    onClose: () -> Unit,
) = AlertDialog(
    onDismissRequest = onClose,
    title = { Text(stringResource(title)) },
    text = { Text(text) },
    confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.action_close)) } },
)
