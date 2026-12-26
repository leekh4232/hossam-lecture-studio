package kr.hossam.lecturestudio.android

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kr.hossam.lecturestudio.android.core.data.files.COPY_FOLDER
import kr.hossam.lecturestudio.android.core.data.files.DocumentFiles
import kr.hossam.lecturestudio.android.core.data.settings.Settings
import kr.hossam.lecturestudio.android.core.data.settings.SettingsTrouble
import kr.hossam.lecturestudio.android.core.model.DocumentKind
import kr.hossam.lecturestudio.android.core.ui.MessageHost
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.feature.document.DocumentHost
import kr.hossam.lecturestudio.android.feature.document.look.OpenTab
import kr.hossam.lecturestudio.android.feature.explorer.ExplorerScreen
import kr.hossam.lecturestudio.android.feature.explorer.ExplorerViewModel
import kr.hossam.lecturestudio.android.feature.feedback.FeedbackScreen
import kr.hossam.lecturestudio.android.feature.home.HomeScreen
import kr.hossam.lecturestudio.android.feature.home.HomeViewModel
import kr.hossam.lecturestudio.android.feature.settings.SettingsScreen
import kr.hossam.lecturestudio.android.feature.settings.SettingsViewModel

/**
 * 첫 화면, 문서 화면, 설정 사이 이동(Navigation 3). 목적지마다 ViewModel을 따로 두고 목적지를 빼면 버림.
 * 문서의 ViewModel만 탭([OpenTabs])이 들고 있음. [record]는 첫 화면과 문서 화면의 막대에 둘 녹화 단추, [recordItem]은 문서의 「더 보기」에 넣을 항목
 */
@Composable
fun AppNavigation(
    container: AppContainer,
    incoming: ReceiveChannel<String>,
    record: @Composable () -> Unit,
    recordItem: @Composable (close: () -> Unit) -> Unit,
) {
    val backStack = rememberSaveable(saver = BackStackSaver) { mutableStateListOf<Destination>(Destination.Home) }
    val tabs =
        viewModel {
            OpenTabs(container.recent::hold) { uri -> container.closeScope.launch { container.recent.letGo(uri) } }
                .apply { keepIn(createSavedStateHandle()) }
        }
    val settings by container.settings.all.collectAsState(null)
    // 탭을 쓰거나 탭이 여럿이면 뒤로 가도 문서를 닫지 않음
    val keepsOpen = settings?.tabs == true || tabs.list.size > 1
    val screens = rememberSaveableStateHolder()
    val strip = rememberLazyListState()
    val folded = rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val activity = LocalActivity.current
    var notice by rememberSaveable { mutableStateOf<TabNotice?>(null) }
    // 다른 앱이나 문서 고르기 창에서 받아 열려는 문서
    var next by rememberSaveable { mutableStateOf<String?>(null) }
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                // 문서 고르기 창의 결과는 URI만 오므로 읽기·쓰기·영구 권한을 모두 청함(쓰기를 못 받으면 읽기만)
                container.files.keepAccess(uri, PICKED_FLAGS)
                next = uri.toString()
            }
        }
    LaunchedEffect(incoming) {
        for (uri in incoming) {
            snapshotFlow { next }.first { it == null }
            next = uri
        }
    }
    val close = { tab: DocumentTab ->
        tabs.close(tab)
        screens.removeState(tab.key)
        if (tabs.list.isEmpty()) backStack.remove(Destination.Document)
    }
    val show = { tab: DocumentTab ->
        scope.launch {
            tabs.shown?.document?.awaitIdle()
            tabs.show(tab)
            if (tab in tabs.list) backStack.showDocument()
        }
    }
    LaunchedEffect(next) {
        val given = next ?: return@LaunchedEffect
        // 읽기만 허락하고 넘겨준 파일은 원래 자리를 찾아 바로 저장할 수 있게 엶
        val uri = withContext(Dispatchers.IO) { container.files.direct(Uri.parse(given)) }?.toString() ?: given
        if (uri != given) container.recent.letGo(given)
        if (tabs.fresh == given) tabs.fresh = uri
        val options = container.settings.all.first()
        val shown = tabs.shown?.takeIf { it in tabs.list }
        shown?.document?.awaitIdle()
        val same = tabs.find(uri) ?: if (options.tabs) tabs.sameFile(container.files, uri) else null
        // 열지 못한 문서는 그 자리에서 다시 엶(「다시 찾기」)
        val failed = (same ?: shown)?.takeIf { it.document?.failed == true }
        when {
            failed != null -> tabs.replace(failed, uri)
            same != null -> {
                tabs.show(same)
                if (same.uri != uri) container.recent.letGo(uri)
            }
            shown == null -> tabs.open(uri)
            // 저장하지 않은 변경을 물은 뒤 그 문서를 바꿈
            !options.tabs -> shown.document?.leave(uri) ?: tabs.replace(shown, uri)
            !tabs.isFull(options) -> tabs.open(uri)
            else -> {
                notice = TabNotice.FULL
                container.recent.letGo(uri)
                next = null
                return@LaunchedEffect
            }
        }
        if (Destination.Feedback in backStack) container.feedback.leave()
        backStack.showDocument()
        next = null
    }
    // 「폴더 보기」로 온 폴더. null이면 마지막으로 본 폴더
    var explorerTarget by rememberSaveable { mutableStateOf<String?>(null) }
    val pickFile = {
        explorerTarget = null
        if (container.storage.supported) backStack.showExplorer() else picker.launch(OPENABLE)
    }
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        container.settings.trouble.collect {
            val text =
                when (it) {
                    SettingsTrouble.RESET -> R.string.set_file_reset
                    SettingsTrouble.NOT_SAVED -> R.string.set_not_saved
                }
            snackbar.showSnackbar(resources.getString(text), duration = SnackbarDuration.Long)
        }
    }
    // 문서를 닫은 뒤에도 보이게 화면들 위에 둠
    val tellCopied = { name: String ->
        scope.launch {
            val text = resources.getString(R.string.save_copied, COPY_FOLDER, name)
            val action = resources.getString(R.string.save_copied_folder)
            if (snackbar.showSnackbar(text, action, duration = SnackbarDuration.Long) != SnackbarResult.ActionPerformed) return@launch
            val folder = withContext(Dispatchers.IO) { container.storage.copyFolder() }
            if (folder != null) {
                explorerTarget = folder.path
                backStack.showExplorer()
            } else if (!context.openCopyFolder()) {
                snackbar.showSnackbar(resources.getString(R.string.save_copied_no_app))
            }
        }
    }
    // 첫 화면에서 함께 고른 문서. 다 열면 비움
    var several by rememberSaveable { mutableStateOf(emptyList<String>()) }
    // 함께 열다가 빠진 문서가 있음을 한 번에 알리는 글
    var skipped by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(several) {
        val given = several.ifEmpty { return@LaunchedEffect }
        val found = withContext(Dispatchers.IO) { given.filter { container.files.reachable(Uri.parse(it)) } }
        val notes = mutableListOf<String>()
        if (found.size > 1) {
            // 탭을 꺼 두었으면 첫 화면이 켜도 되는지 물은 뒤에 여기로 옴
            container.settings.update { it.copy(tabs = true) }
            val options = container.settings.all.first()
            tabs.shown
                ?.takeIf { it in tabs.list }
                ?.document
                ?.awaitIdle()
            val wanted = tabs.wanted(container, found)
            val left = tabs.openAll(wanted, options)
            if (left > 0) notes += resources.getString(R.string.tabs_skipped_full, options.maxTabs, left, Settings.MAX_TABS.last)
            if (left < wanted.size) backStack.showDocument()
        } else {
            found.firstOrNull()?.let { next = it }
        }
        val missing = given.size - found.size
        if (missing > 0) notes += resources.getString(R.string.tabs_skipped_missing, missing)
        if (notes.isNotEmpty()) skipped = notes.joinToString("\n\n")
        several = emptyList()
    }
    val showing = tabs.shown?.name?.takeIf { Destination.Document in backStack }
    SideEffect {
        container.recorder.title = showing
        container.updater.hasUnsaved = tabs::hasUnsaved
    }
    NavDisplay(
        backStack = backStack,
        onBack = {
            val closing = tabs.shown.takeIf { backStack.lastOrNull() == Destination.Document && !keepsOpen }
            if (closing == null || tabs.mayClose(closing)) {
                backStack.removeLastOrNull()
                closing?.let(close)
            }
        },
        entryDecorators =
            listOf<NavEntryDecorator<Destination>>(
                rememberSaveableStateHolderNavEntryDecorator(),
                rememberViewModelStoreNavEntryDecorator(),
            ),
        entryProvider =
            entryProvider<Destination> {
                entry<Destination.Home> {
                    // 앱을 끝내면 열린 문서의 저장하지 않은 판서가 사라지므로 뒤로 보내기만 함
                    BackHandler(tabs.list.isNotEmpty()) { activity?.moveTaskToBack(true) }
                    val home =
                        viewModel {
                            HomeViewModel(
                                container.recent,
                                container.bookmarks,
                                container.files,
                                container.thumbnails,
                                container.settings,
                                container.closeScope,
                                container::makeNote,
                            )
                        }
                    HomeScreen(
                        viewModel = home,
                        onPickFile = pickFile,
                        onNewNote = {
                            // 만든 뒤에 열 탭이 없으면 파일만 남으므로 먼저 봄
                            if (settings?.let(tabs::isFull) == true) notice = TabNotice.FULL else home.askNote()
                        },
                        onMade = {
                            tabs.fresh = it
                            next = it
                        },
                        onOpen = { next = it },
                        usesTabs = settings?.tabs == true,
                        onOpenAll = { several = it },
                        onBookmark = { tabs.find(it.uri)?.document?.showPage(it.page) },
                        onSettings = backStack::showSettings,
                        opened = tabs.list.map { it.name },
                        onReturn = { tabs.list.getOrNull(it)?.let(show) },
                        record = record,
                        snackbar = snackbar,
                    )
                }
                entry<Destination.Document> {
                    val tab = tabs.shown ?: return@entry
                    val host =
                        DocumentHost(
                            onLeave = { to -> if (to == null) close(tab) else tabs.replace(tab, to) },
                            onCopied = { tellCopied(it) },
                            onPickFile = pickFile,
                            onSettings = backStack::showSettings,
                            onFeedback = backStack::showFeedback,
                            onHome = if (keepsOpen) ({ backStack.remove(Destination.Document) }) else null,
                            tabs =
                                tabs.list.map {
                                    OpenTab(it.key, it.name, shown = it === tab, onShow = { show(it) }) {
                                        // 물을 것이 있으면 그 탭을 보인 뒤에 물음
                                        val document = it.document
                                        if (document != null && (it === tab || document.asksOnLeave)) {
                                            show(it)
                                            document.leave(null)
                                        } else {
                                            close(it)
                                        }
                                    }
                                },
                            tabScroll = strip,
                            folded = folded,
                            record = record,
                            recordItem = recordItem,
                        )
                    // 객체로 묶으면 앱이 다시 켜졌을 때 해시가 달라져 화면 상태와 고르기 창의 결과를 이어받지 못함
                    key(tab.key) {
                        DisposableEffect(tab) {
                            tab.onScreen = true
                            onDispose { tabs.leaveScreen(tab) }
                        }
                        screens.SaveableStateProvider(tab.key) { TabContent(container, tabs, tab, host) }
                        LaunchedEffect(tab) {
                            if (tab.lost) notice = TabNotice.LOST
                            tab.lost = false
                        }
                    }
                }
                entry<Destination.Explorer> {
                    ExplorerScreen(
                        viewModel = viewModel { ExplorerViewModel(container.storage, container.settings) },
                        target = explorerTarget,
                        onBack = { backStack.remove(Destination.Explorer) },
                        onOpen = { next = it },
                        onElsewhere = { picker.launch(OPENABLE) },
                    )
                }
                entry<Destination.Settings> {
                    SettingsScreen(
                        viewModel =
                            viewModel {
                                SettingsViewModel(
                                    container.settings,
                                    container.bookmarks,
                                    container.signatures,
                                    container.drafts,
                                )
                            },
                        onBack = { backStack.remove(Destination.Settings) },
                        onCheckUpdate = container.updater::check,
                        onFeedback = backStack::showFeedback,
                    )
                }
                entry<Destination.Feedback> {
                    FeedbackScreen(container.feedback, onBack = { backStack.remove(Destination.Feedback) })
                }
            },
    )
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(bottom = 80.dp), Alignment.BottomCenter) { MessageHost(snackbar) }
    notice?.let { NoticeDialog(it.title, stringResource(it.text, settings?.maxTabs ?: Settings().maxTabs)) { notice = null } }
    skipped?.let { NoticeDialog(R.string.tabs_skipped_title, it) { skipped = null } }
}

/** 최근 목록의 [uris]를 탭으로 열 채비. 넘겨받은 파일은 원래 자리를 찾고, 이미 열린 문서는 그 탭을 찾음 */
private suspend fun OpenTabs.wanted(
    container: AppContainer,
    uris: List<String>,
): List<WantedTab> =
    uris
        .map { given ->
            val uri = withContext(Dispatchers.IO) { container.files.direct(Uri.parse(given)) }?.toString() ?: given
            WantedTab(uri, container.recent.name(given).orEmpty(), find(uri) ?: sameFile(container.files, uri))
        }.distinctBy { it.uri }

/** 다른 주소로 왔지만 이미 열려 있는 파일의 탭. 내용이 같은 사본은 다른 파일임 */
private suspend fun OpenTabs.sameFile(
    files: DocumentFiles,
    uri: String,
): DocumentTab? {
    if (list.all { it.document?.fingerprint == null }) return null
    return withContext(Dispatchers.IO) {
        val given = Uri.parse(uri)
        val fingerprint = files.fingerprint(given) ?: return@withContext null
        list.find { it.document?.fingerprint == fingerprint && !files.isOther(given, Uri.parse(it.uri)) }
    }
}

/** 권한 없이 저장한 사본의 폴더를 시스템 파일 앱에서 엶. 열 앱이 없으면 거짓 */
private fun Context.openCopyFolder(): Boolean {
    val folder = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:$COPY_FOLDER")
    return try {
        startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(folder, DocumentsContract.Document.MIME_TYPE_DIR))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}

private val BackStackSaver =
    listSaver<SnapshotStateList<Destination>, String>(
        save = { stack -> stack.map { it.encode() } },
        restore = { saved -> saved.mapNotNull(::decodeDestination).ifEmpty { listOf(Destination.Home) }.toMutableStateList() },
    )

/** 문서 고르기 창에 보일 형식. md, ipynb, html을 다른 형식으로 알리는 파일 앱이 많아 글과 모르는 형식도 고르게 둠 */
private val OPENABLE = (DocumentKind.entries.flatMap { it.mimes } + listOf("text/plain", "application/octet-stream")).toTypedArray()
private const val PICKED_FLAGS =
    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
