package kr.hossam.lecturestudio.android.feature.document

import android.print.PrintManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import kr.hossam.lecturestudio.android.core.model.AppError
import kr.hossam.lecturestudio.android.core.model.DocumentKind
import kr.hossam.lecturestudio.android.core.model.FloatRect
import kr.hossam.lecturestudio.android.core.model.PageLayout
import kr.hossam.lecturestudio.android.core.model.ReadTheme
import kr.hossam.lecturestudio.android.core.ui.ActionButton
import kr.hossam.lecturestudio.android.core.ui.DelayedProgressLine
import kr.hossam.lecturestudio.android.core.ui.InputDialog
import kr.hossam.lecturestudio.android.core.ui.KEY_SIZE
import kr.hossam.lecturestudio.android.core.ui.LocalRecordStage
import kr.hossam.lecturestudio.android.core.ui.MessageHost
import kr.hossam.lecturestudio.android.core.ui.Pill
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.core.ui.ShownForClass
import kr.hossam.lecturestudio.android.core.ui.SideLayout
import kr.hossam.lecturestudio.android.core.ui.isWide
import kr.hossam.lecturestudio.android.core.ui.label
import kr.hossam.lecturestudio.android.core.ui.maskedPassword
import kr.hossam.lecturestudio.android.core.ui.openLink
import kr.hossam.lecturestudio.android.core.ui.shareDocument
import kr.hossam.lecturestudio.android.core.ui.sizeText
import kr.hossam.lecturestudio.android.engine.api.OpenDocument
import kr.hossam.lecturestudio.android.engine.api.Permission
import kr.hossam.lecturestudio.android.feature.document.ink.HistoryButtons
import kr.hossam.lecturestudio.android.feature.document.ink.InkMessages
import kr.hossam.lecturestudio.android.feature.document.ink.InkOverlay
import kr.hossam.lecturestudio.android.feature.document.ink.InkSession
import kr.hossam.lecturestudio.android.feature.document.ink.PresentBar
import kr.hossam.lecturestudio.android.feature.document.ink.TAP_TOLERANCE
import kr.hossam.lecturestudio.android.feature.document.ink.inkToolKit
import kr.hossam.lecturestudio.android.feature.document.ink.onKey
import kr.hossam.lecturestudio.android.feature.document.lock.LimitsBanner
import kr.hossam.lecturestudio.android.feature.document.lock.deniedText
import kr.hossam.lecturestudio.android.feature.document.lock.limitNames
import kr.hossam.lecturestudio.android.feature.document.look.DocumentBars
import kr.hossam.lecturestudio.android.feature.document.look.FloatingKeys
import kr.hossam.lecturestudio.android.feature.document.look.Floats
import kr.hossam.lecturestudio.android.feature.document.look.PageFilm
import kr.hossam.lecturestudio.android.feature.document.look.PageKey
import kr.hossam.lecturestudio.android.feature.document.look.SideItem
import kr.hossam.lecturestudio.android.feature.document.look.lowers
import kr.hossam.lecturestudio.android.feature.document.organize.HelpItem
import kr.hossam.lecturestudio.android.feature.document.organize.InsertRequest
import kr.hossam.lecturestudio.android.feature.document.organize.MenuItem
import kr.hossam.lecturestudio.android.feature.document.organize.OrganizePane
import kr.hossam.lecturestudio.android.feature.document.organize.onBlankPageKey
import kr.hossam.lecturestudio.android.feature.document.output.CaptureOverlay
import kr.hossam.lecturestudio.android.feature.document.output.PrintFile
import kr.hossam.lecturestudio.android.feature.document.output.onCaptureKey
import kr.hossam.lecturestudio.android.feature.document.present.HideSystemBars
import kr.hossam.lecturestudio.android.feature.document.present.PresentBarState
import kr.hossam.lecturestudio.android.feature.document.present.PresentOverlay
import kr.hossam.lecturestudio.android.feature.document.present.StageBar
import kr.hossam.lecturestudio.android.feature.document.present.onPresentKey
import kr.hossam.lecturestudio.android.feature.document.present.showBarFromEdge
import kr.hossam.lecturestudio.android.feature.document.present.stageModifier
import kr.hossam.lecturestudio.android.feature.document.reader.KeptZoom
import kr.hossam.lecturestudio.android.feature.document.reader.PageCanvas
import kr.hossam.lecturestudio.android.feature.document.reader.PageCanvasState
import kr.hossam.lecturestudio.android.feature.document.reader.on
import kr.hossam.lecturestudio.android.feature.document.save.DocumentEvent
import kr.hossam.lecturestudio.android.feature.document.save.DraftDialog
import kr.hossam.lecturestudio.android.feature.document.save.ReadOnlyBanner
import kr.hossam.lecturestudio.android.feature.document.save.SaveDialogs
import kr.hossam.lecturestudio.android.feature.document.save.extractName
import kr.hossam.lecturestudio.android.feature.document.save.onSaveKey
import kr.hossam.lecturestudio.android.feature.document.search.FIND_SPACE
import kr.hossam.lecturestudio.android.feature.document.search.SearchBar
import kr.hossam.lecturestudio.android.feature.document.search.SearchHighlights
import kr.hossam.lecturestudio.android.feature.document.side.SideContent
import kr.hossam.lecturestudio.android.feature.document.side.SidePanel

/** 문서 화면 */
@Composable
fun DocumentScreen(
    viewModel: DocumentViewModel,
    host: DocumentHost,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // 다른 탭이나 첫 화면으로 갈 때도 앱이 뒤로 갈 때와 같음
    LifecycleStartEffect(viewModel) {
        viewModel.checkOutside()
        onStopOrDispose { viewModel.onStop() }
    }
    val close = { viewModel.leave(null) }
    val onBack = host.onHome ?: close
    // 문서를 닫기 전에 저장하지 않은 변경을 묻거나 저장이 끝나기를 기다릴 때만 뒤로 가기를 가로챔
    val unsaved = state.unsaved > 0 || (state.load as? DocumentLoad.Ready)?.ink?.isWriting == true
    BackHandler(host.onHome == null && (unsaved || state.saving != null), close)
    val snackbar = remember { SnackbarHostState() }
    DocumentEvents(viewModel, snackbar, host)
    val load = state.load
    val ready = load as? DocumentLoad.Ready
    if (ready != null) ShownForClass(viewModel.classroom)
    val presenting = ready?.ink?.presenting != null
    var fullPage by rememberSaveable { mutableStateOf(false) }
    val full = fullPage && ready != null && !viewModel.organizer.on && !presenting
    val recording = LocalRecordStage.current.ratio != null
    // 녹화하는 동안에는 발표 모드를 끝내지 않음
    BackHandler(presenting) { if (!recording) viewModel.present(false) }
    val name = state.file?.displayName.orEmpty()
    val size = state.file?.size ?: 0L
    // 엔진이 읽는 동안과, 연 뒤 첫 쪽 그림이 끝날 때까지
    val opening = load is DocumentLoad.Opening || (ready != null && !ready.reopened && !ready.canvas.drawn)
    val large = size >= LARGE_FILE_BYTES
    val progress = (load as? DocumentLoad.Opening)?.let { it.percent / 100f } ?: 1f
    val organizing = viewModel.organizer.on
    val save = @Composable { ActionButton(R.drawable.ic_save, R.string.save_action, state.saving == null && unsaved) { viewModel.save() } }
    val thumbWidth = with(LocalDensity.current) { THUMB_WIDTH.roundToPx() }
    val sideContent = remember(ready?.document, thumbWidth) { ready?.let { SideContent(it.document, thumbWidth) } }
    var goTo by rememberSaveable { mutableStateOf(false) }
    // 무대의 작은 쪽 줄을 폈는지
    var film by rememberSaveable { mutableStateOf(false) }
    val floats = remember { Floats() }
    val bars =
        DocumentBars(
            host,
            name,
            note = null,
            onHome = onBack,
            kit = ready?.let { inkToolKit(it.ink, !state.access.allows(Permission.ANNOTATE)) },
            sideOpen = state.sideOpen,
            onSide = viewModel::toggleSide,
            onFind = ready?.search?.let { it::open },
            save = save,
            more = ready?.let { { MoreMenu(it, name, state, viewModel, host, onFull = { fullPage = true }) } },
            pages = ready?.let { { PageKey(it.canvas, it.document.pageCount) { goTo = true } } },
            filmKey = ready?.let { { PageKey(it.canvas, it.document.pageCount, open = film) { film = !film } } },
            film =
                if (film && ready != null && sideContent != null) {
                    { PageFilm(ready.document, sideContent.thumbs, ready.canvas, ready.ink, state.theme) { goTo = true } }
                } else {
                    null
                },
            onEndFull = { fullPage = false },
        )
    val readOnly = state.file?.writable == false
    val limited = !state.limitsHidden && limitNames(state.access).isNotEmpty()
    DocumentFrame(
        bars,
        floats,
        full,
        bare = presenting || organizing,
        topBar = { if (organizing && ready != null) OrganizeBar(ready.ink, save) { viewModel.organize(false) } },
        hasBanner = ready != null && !presenting && (readOnly || limited),
        banners = {
            if (readOnly) ReadOnlyBanner({ viewModel.accessSettings }, onSaveAs = { viewModel.askSaveAs() })
            if (limited) LimitsBanner(state.access, viewModel::askOwner, viewModel::hideLimits)
        },
        behind = if (presenting) Color.Black else null,
    ) {
        when (load) {
            is DocumentLoad.Opening -> if (large) OpeningPane(size, pageCount = null, progress, onCancel = close)
            is DocumentLoad.NeedsPassword ->
                PasswordDialog(
                    title = stringResource(R.string.s24_title),
                    body = stringResource(R.string.s24_body, name),
                    action = stringResource(R.string.s24_open),
                    load.wrong,
                    load.checking,
                    viewModel::submitPassword,
                    onCancel = close,
                )
            is DocumentLoad.DraftFound -> DraftDialog(load, close, viewModel::dropDraft, viewModel::restoreDraft)
            is DocumentLoad.Failed ->
                OpenFailedPane(
                    floats,
                    load.error,
                    onRemove = {
                        viewModel.removeFromRecent()
                        close()
                    },
                    onFindAgain = host.onPickFile,
                    onRepair = if (load.repairable) viewModel::openRepaired else null,
                )
            is DocumentLoad.Ready -> {
                if (sideContent != null) ReadyContent(load, state, viewModel, bars, floats, sideContent, full, onGoTo = { goTo = true })
                if (opening && large) OpeningPane(size, load.document.pageCount, progress, onCancel = close)
            }
        }
        if (opening && !large) DelayedProgressLine(progress)
        if (state.saving != null) DelayedProgressLine(progress = null)
        // 도구나 「쪽 넣기」 단추가 있으면 그 위로 올림
        val lift = if (presenting || organizing) BAR_SPACE else floats.lift()
        MessageHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = lift))
    }
    SaveDialogs(state, viewModel)
    state.insert?.let { InsertPasswordDialog(it, checking = state.saving != null, viewModel) }
    if (goTo && ready != null) {
        GoToPageDialog(
            ready.document.pageCount,
            onGo = {
                ready.canvas.jumpTo(it)
                goTo = false
            },
            onDismiss = { goTo = false },
        )
    }
}

@Composable
private fun DocumentEvents(
    viewModel: DocumentViewModel,
    snackbar: SnackbarHostState,
    host: DocumentHost,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val currentHost by rememberUpdatedState(host)
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is DocumentEvent.Say -> launch { snackbar.showSnackbar(resources.getString(event.text)) }
                is DocumentEvent.Denied ->
                    launch {
                        // 거듭 누르면 앞 알림을 기다리지 않고 바로 바꿈
                        snackbar.currentSnackbarData?.dismiss()
                        val text = resources.getString(deniedText(event.permission))
                        val action = resources.getString(R.string.lock_lift)
                        val result = snackbar.showSnackbar(text, action, duration = SnackbarDuration.Long)
                        if (result == SnackbarResult.ActionPerformed) viewModel.askOwner()
                    }
                is DocumentEvent.PagesDeleted ->
                    launch {
                        val text = resources.getString(R.string.pages_deleted, event.count)
                        val action = resources.getString(R.string.ink_undo)
                        val result = snackbar.showSnackbar(text, action, duration = SnackbarDuration.Short)
                        if (result == SnackbarResult.ActionPerformed) viewModel.undoDelete()
                    }
                DocumentEvent.ChangedOutside ->
                    launch {
                        val text = resources.getString(R.string.save_changed_title)
                        val action = resources.getString(R.string.save_changed_reload)
                        if (snackbar.showSnackbar(text, action) == SnackbarResult.ActionPerformed) viewModel.reload()
                    }
                is DocumentEvent.OpenLink ->
                    if (!context.openLink(event.uri)) launch { snackbar.showSnackbar(resources.getString(R.string.link_no_app)) }
                is DocumentEvent.Print -> {
                    // 인쇄 화면은 이 화면 위에 뜨고, 다 쓴 파일은 PrintFile이 지움
                    val manager = context.getSystemService(PrintManager::class.java)
                    if (manager == null) {
                        event.file.delete()
                        launch { snackbar.showSnackbar(resources.getString(R.string.print_unavailable)) }
                    } else {
                        manager.print(event.name, PrintFile(event.file, event.name, event.pages), null)
                    }
                }
                is DocumentEvent.Share ->
                    if (!context.shareDocument(event.uri, DocumentKind.PDF)) {
                        launch { snackbar.showSnackbar(resources.getString(R.string.share_failed)) }
                    }
                is DocumentEvent.Leave -> {
                    event.notice?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
                    currentHost.onLeave(event.to)
                }
                is DocumentEvent.Copied -> currentHost.onCopied(event.name)
            }
        }
    }
}

/** S26 큰 파일 여는 중. 쪽 모양 종이 위에 크기·쪽 수와 진행 막대. [pageCount]는 엔진이 쪽 수를 읽은 뒤에 옴 */
@Composable
private fun OpeningPane(
    size: Long,
    pageCount: Int?,
    progress: Float,
    onCancel: () -> Unit,
) {
    val label =
        if (pageCount == null) {
            stringResource(R.string.s26_opening, sizeText(size))
        } else {
            stringResource(R.string.s26_opening_pages, sizeText(size), pageCount)
        }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceDim).padding(top = 20.dp), Alignment.TopCenter) {
        Column(
            modifier =
                Modifier
                    .widthIn(max = 600.dp)
                    .fillMaxWidth()
                    .aspectRatio(PAPER_RATIO)
                    .shadow(1.dp)
                    .background(PAPER)
                    .padding(top = 200.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CircularProgressIndicator(Modifier.size(48.dp))
            Text(label, color = PAPER_TEXT)
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.width(320.dp))
            TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) }
        }
    }
}

/** 끼워 넣을 PDF의 암호. 소유자 암호를 새로 물을 때는 앞서 넣은 것을 비움 */
@Composable
private fun InsertPasswordDialog(
    request: InsertRequest,
    checking: Boolean,
    viewModel: DocumentViewModel,
) = key(request.owner) {
    PasswordDialog(
        title = stringResource(if (request.owner) R.string.pages_insert_owner_title else R.string.s24_title),
        body = stringResource(if (request.owner) R.string.pages_insert_owner else R.string.pages_insert_locked, request.name),
        action = stringResource(R.string.pages_insert_action),
        request.wrong,
        checking,
        viewModel::submitInsertPassword,
        onCancel = viewModel::cancelInsert,
    )
}

/** S24. 넣은 암호는 화면 안에만 두고 저장하지 않음(회전하면 비움) */
@Composable
internal fun PasswordDialog(
    title: String,
    body: String,
    action: String,
    wrong: Boolean,
    checking: Boolean,
    onSubmit: (String) -> Unit,
    onCancel: () -> Unit,
    @StringRes label: Int = R.string.s24_field,
) {
    // rememberTextFieldState는 회전 때 글을 저장하므로 쓰지 않음
    val password = remember { TextFieldState() }
    val canSubmit = password.text.isNotEmpty() && !checking
    val submit = { if (canSubmit) onSubmit(password.text.toString()) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    InputDialog(
        title = title,
        onDismiss = onCancel,
        confirm = { Button(onClick = submit, enabled = canSubmit) { Text(action) } },
        icon = R.drawable.ic_lock,
    ) {
        Text(body)
        Spacer(Modifier.height(20.dp))
        OutlinedSecureTextField(
            state = password,
            modifier = Modifier.fillMaxWidth().focusRequester(focus).maskedPassword(password),
            enabled = !checking,
            label = { Text(stringResource(label)) },
            supportingText =
                if (wrong) {
                    { Text(stringResource(R.string.s24_wrong)) }
                } else {
                    null
                },
            isError = wrong,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            onKeyboardAction = { submit() },
        )
    }
}

/** S25. 고쳐서 연 문서가 있으면 「고쳐서 열기」를 채운 단추로 둠 */
@Composable
internal fun OpenFailedPane(
    floats: Floats,
    error: AppError,
    onRemove: () -> Unit,
    onFindAgain: () -> Unit,
    onRepair: (() -> Unit)? = null,
) {
    val back = MaterialTheme.colorScheme.surface
    BehindStatusBar(floats, setOf(back.isLight), sideOpen = false)
    Column(
        modifier = Modifier.fillMaxSize().background(back).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(96.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_error),
                contentDescription = null,
                modifier = Modifier.size(48.dp),
                tint = MaterialTheme.colorScheme.error,
            )
        }
        Text(
            text = stringResource(R.string.s25_title),
            modifier = Modifier.padding(top = 8.dp),
            fontSize = 22.sp,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = stringResource(failureMessage(error, repairable = onRepair != null)),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onRemove) { Text(stringResource(R.string.s1_remove)) }
            if (onRepair != null) {
                OutlinedButton(onClick = onFindAgain) { FindAgainLabel() }
                Button(onClick = onRepair) { Text(stringResource(R.string.s25_repair)) }
            } else {
                Button(onClick = onFindAgain) { FindAgainLabel() }
            }
        }
    }
}

@Composable
private fun FindAgainLabel() {
    Icon(painterResource(R.drawable.ic_folder), contentDescription = null, modifier = Modifier.size(18.dp))
    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
    Text(stringResource(R.string.s25_find_again))
}

/** 쪽 판과 판서, 쪽 번호 칩, 옆 칸. 가로는 옆 칸이 문서를 밀어내고 세로는 가림막과 함께 문서 위에 겹침 */
@Composable
private fun ReadyContent(
    ready: DocumentLoad.Ready,
    state: DocumentUiState,
    viewModel: DocumentViewModel,
    bars: DocumentBars,
    floats: Floats,
    sideContent: SideContent,
    full: Boolean,
    onGoTo: () -> Unit,
) {
    val (document, canvas, ink, search) = ready
    val record = bars.host.record
    val wide = isWide()
    val organizing = viewModel.organizer.on
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) viewModel.insertPages(uri)
        }
    val onInsert = { at: Int ->
        if (viewModel.permit(Permission.ASSEMBLE)) {
            viewModel.organizer.insertAt = at
            picker.launch(arrayOf("application/pdf"))
        }
    }
    // 쪽 정리 화면에 두면 고르는 동안 앱이 다시 켜졌을 때 받을 곳이 없음
    val extract =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
            if (uri != null) viewModel.extractPages(uri)
        }
    val side = @Composable { modifier: Modifier ->
        SidePanel(
            sideContent,
            canvas,
            ink,
            viewModel,
            state.sideTab,
            state.outline,
            state.bookmarks,
            state.theme,
            onInsert,
            onMoved = { if (!wide) viewModel.toggleSide() },
            top = floats.topInset(),
            modifier,
        )
    }
    val tolerance = with(LocalDensity.current) { TAP_TOLERANCE.toPx() }
    val focus = remember { FocusRequester() }
    // 글을 다 쓰거나 찾기를 닫으면 단축키를 다시 받음
    val typing = ink.isWriting || search.query != null
    val paneFocus = remember { FocusRequester() }
    val presenting = ink.presenting != null
    val presentBar = remember { PresentBarState() }
    val stage = LocalRecordStage.current
    val recording = stage.ratio != null
    LaunchedEffect(ink, recording, presenting) {
        if (recording) {
            viewModel.present(true, forRecord = true)
        } else if (ink.presenting?.forRecord == true) {
            viewModel.present(false)
        }
    }
    if (presenting) {
        // 빈 쪽을 넣으면 쪽 판이 새로 생기므로 그 밖에 둠
        HideSystemBars(recording)
        presentBar.HideLater()
    }
    LaunchedEffect(ink, typing, organizing, presenting) { if (!typing) (if (organizing) paneFocus else focus).requestFocus() }
    val goToPage by rememberUpdatedState(onGoTo)
    // 창 비율이 바뀌어 가로·세로 배치가 갈려도 쪽 판을 새로 만들지 않고 옮겨 씀(그린 그림을 지킴)
    val reader =
        remember(document, canvas, stage) {
            movableContentOf { modifier: Modifier, theme: ReadTheme ->
                // 메모는 따로 뜨는 창이라 쪽 판을 줄이지 않음
                val keyboard = if (ink.isWritingOnPage) Modifier.imePadding() else Modifier
                val presents = ink.presenting != null
                val records = stage.ratio != null
                Box(
                    modifier
                        .then(keyboard)
                        .then(if (presents) Modifier.showBarFromEdge(presentBar).keepScreenOn() else Modifier)
                        .onPreviewKeyEvent {
                            viewModel.onSaveKey(it) ||
                                viewModel.onCaptureKey(it) ||
                                viewModel.onPresentKey(it, ready, records) ||
                                viewModel.onBlankPageKey(it, ready) ||
                                ink.onKey(it)
                        }.focusRequester(focus)
                        .focusable(),
                ) {
                    PageCanvas(document, Modifier.fillMaxSize(), canvas, theme, { ink.tap(it, tolerance) }, ink::openPanel)
                    SearchHighlights(search, canvas, Modifier.matchParentSize())
                    InkOverlay(ink)
                    // 녹화하는 동안에는 문서 위에 아무것도 두지 않음
                    if (presents && !records) {
                        FloatingKeys(Modifier.align(Alignment.BottomEnd).padding(16.dp)) {
                            PageKey(canvas, document.pageCount, onClick = { goToPage() })
                        }
                        PresentOverlay(
                            ink,
                            presentBar,
                            onBlankPage = { viewModel.addBlankPage(canvas.page + 1, show = true) },
                            onEnd = { viewModel.present(false) },
                            record = record,
                        )
                    }
                    val lift = if (presents) BAR_SPACE else floats.lift()
                    InkMessages(ink, Modifier.align(Alignment.BottomCenter).padding(bottom = lift))
                }
            }
        }
    // 덮인 쪽 판을 TalkBack이 읽지 않게 함
    val readerModifier = if (organizing) Modifier.fillMaxSize().clearAndSetSemantics {} else Modifier.fillMaxSize()
    val sideOpen = state.sideOpen && !organizing && !presenting && !full
    // 찾기 막대가 찾은 곳과 위에 뜬 도구를 가리지 않게 함
    val finding = search.query != null
    val belowSearch = Modifier.padding(top = if (finding) FIND_SPACE + floats.topInset() else 0.dp)
    val room = floats.room()
    SideEffect { canvas.room = room }
    // 찾는 동안에는 쪽이 찾기 막대 아래로 내려가 바탕만 보임
    val lights = if (finding) setOf(MaterialTheme.colorScheme.surfaceDim.isLight) else canvas.lightsOnTop(document, state.theme)
    BehindStatusBar(floats, lights, sideOpen)
    val stageSlot = stageModifier { document.pageSize(canvas.page).let { it.width / it.height } }
    SideLayout(sideOpen, viewModel::toggleSide, side) {
        reader(belowSearch.then(readerModifier).lowers(floats).then(stageSlot), state.theme)
        if (!presenting && !organizing && !recording) LookFloats(bars, floats, full, finding, belowSearch)
        if (state.capturing) {
            Box(belowSearch) { CaptureOverlay(canvas, viewModel::takeCapture, onCancel = { viewModel.capture(false) }) }
        }
        SearchBar(search, Modifier.align(Alignment.TopCenter).padding(top = floats.topInset()))
    }
    stage.ratio?.let {
        StageBar(it) {
            PresentBar(ink, onBlankPage = { viewModel.addBlankPage(canvas.page + 1, show = true) }, onEnd = null, record)
        }
    }
    if (organizing) {
        val locked = !state.access.allows(Permission.ASSEMBLE)
        OrganizePane(ready, locked, sideContent.thumbs, viewModel, state.theme, paneFocus, onInsert) {
            extract.launch(extractName(state.file?.displayName.orEmpty()))
        }
    }
}

/** 쪽 정리 화면의 위 막대 */
@Composable
private fun OrganizeBar(
    ink: InkSession,
    save: @Composable () -> Unit,
    onEnd: () -> Unit,
) {
    val back = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).belowStatusBar()
    Row(back.height(KEY_SIZE), verticalAlignment = Alignment.CenterVertically) {
        ActionButton(R.drawable.ic_back, R.string.pages_end, onClick = onEnd)
        Text(stringResource(R.string.pages_title), Modifier.weight(1f).padding(horizontal = 8.dp), fontWeight = FontWeight.SemiBold)
        HistoryButtons(ink)
        save()
    }
}

/** 상태 표시줄의 시계와 아이콘 밑에 보이는 쪽과 바탕이 밝은지. 어두운 것과 밝은 것이 함께 보이면 둘 다 */
@Composable
private fun PageCanvasState.lightsOnTop(
    document: OpenDocument,
    theme: ReadTheme,
): Set<Boolean> {
    val behind = MaterialTheme.colorScheme.surfaceDim.isLight
    val density = LocalDensity.current
    val height = WindowInsets.statusBars.getTop(density).toFloat()
    val corner = with(density) { STATUS_CORNER.toPx() }
    val lights by remember(this, document, theme, behind, height, corner) {
        derivedStateOf {
            val g = geometry ?: return@derivedStateOf setOf(behind)
            val width = g.viewportWidth
            val corners = listOf(FloatRect(0f, 0f, corner, height), FloatRect(width - corner, 0f, width, height))
            corners
                .flatMap { g.pagesIn(it, view) }
                .map { page -> if (page == null) behind else theme.on(document, page) != ReadTheme.DARK }
                .toSet()
        }
    }
    return lights
}

/** S12 「더 보기」. 막대에 자리가 없는 일이 모두 있음. 한 줄 정리에서는 이름이 막대에 안 보일 수 있어 맨 앞에 적음 */
@Composable
private fun MoreMenu(
    ready: DocumentLoad.Ready,
    name: String,
    state: DocumentUiState,
    viewModel: DocumentViewModel,
    host: DocumentHost,
    onFull: () -> Unit,
) {
    val canvas = ready.canvas
    var open by remember { mutableStateOf(false) }
    Box {
        ActionButton(R.drawable.ic_more, R.string.action_more) { open = true }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            val close = { open = false }
            val pick = { act: () -> Unit ->
                close()
                act()
            }
            val access = state.access
            MenuTitle(name)
            MenuItem(R.drawable.ic_save_as, stringResource(R.string.save_as_action), close) { viewModel.askSaveAs() }
            val marked = state.bookmarks.any { it.page == canvas.page }
            MenuItem(
                if (marked) R.drawable.ic_bookmark_filled else R.drawable.ic_bookmark,
                stringResource(if (marked) R.string.bookmark_remove else R.string.bookmark_add),
                close,
            ) { viewModel.toggleBookmark(canvas.page) }
            SideItem(close, viewModel::toggleSide)
            MenuItem(R.drawable.ic_pages, stringResource(R.string.pages_title), close) { viewModel.organize(true) }
            MenuItem(R.drawable.ic_fullscreen, stringResource(R.string.full_start), close, onClick = onFull)
            HorizontalDivider()
            MenuItem(R.drawable.ic_note_add, stringResource(R.string.note_insert), close, !access.allows(Permission.ASSEMBLE)) {
                viewModel.askNote(canvas.page + 1)
            }
            MenuItem(R.drawable.ic_present, stringResource(R.string.present_menu), close) { viewModel.present(true) }
            host.recordItem(close)
            MenuItem(R.drawable.ic_print, stringResource(R.string.print_menu), close, !access.allows(Permission.PRINT), viewModel::askPrint)
            MenuItem(R.drawable.ic_share, stringResource(R.string.action_share), close, onClick = viewModel::askShare)
            MenuItem(R.drawable.ic_crop, stringResource(R.string.capture_menu), close, !access.allows(Permission.COPY)) {
                viewModel.capture(true)
            }
            MenuItem(R.drawable.ic_zip, stringResource(R.string.zip_menu), close, onClick = viewModel::compress)
            MenuItem(R.drawable.ic_lock, stringResource(R.string.lock_menu), close) { viewModel.askSecurity() }
            HorizontalDivider()
            MenuItem(R.drawable.ic_close, stringResource(R.string.close_document), close) { viewModel.leave(null) }
            HorizontalDivider()
            MenuItem(R.drawable.ic_settings, stringResource(R.string.action_settings), close, onClick = host.onSettings)
            HelpItem(close)
            MenuItem(R.drawable.ic_feedback, stringResource(R.string.fb_title), close, onClick = host.onFeedback)
            for (row in PageLayout.entries.chunked(2)) {
                Row(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(6.dp)) {
                    for (layout in row) Pill(layout.label, canvas.layout == layout) { pick { viewModel.pickLayout(layout) } }
                }
            }
            Row(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(6.dp)) {
                val fitsPage = canvas.kept == KeptZoom.PAGE
                Pill(R.string.s12_fit_width, !fitsPage && canvas.position.zoom == 1f) { pick(canvas::fitWidth) }
                Pill(R.string.s12_fit_page, fitsPage) { pick(canvas::fitPage) }
            }
            ThemeRow(state.theme) { pick { viewModel.pickTheme(it) } }
            if (ready.document.isNote(canvas.page)) {
                val note = stringResource(R.string.set_theme_note)
                Text(note, Modifier.padding(horizontal = 16.dp), MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            }
        }
    }
}

/** 쪽 번호 칩을 누르면 뜨는 숫자 자판 창 */
@Composable
private fun GoToPageDialog(
    pageCount: Int,
    onGo: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by rememberSaveable { mutableStateOf("") }
    val page = parsePageNumber(text, pageCount)
    val go = { if (page != null) onGo(page) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    InputDialog(
        title = stringResource(R.string.s5_go_title),
        onDismiss = onDismiss,
        confirm = { Button(onClick = go, enabled = page != null) { Text(stringResource(R.string.s5_go_confirm)) } },
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it.filter(Char::isDigit) },
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
            label = { Text(stringResource(R.string.s5_go_field)) },
            supportingText = { Text(stringResource(R.string.s5_go_range, pageCount)) },
            isError = text.isNotEmpty() && page == null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { go() }),
            singleLine = true,
        )
    }
}

// 시안 --paper(쪽 종이는 앱 테마와 상관없이 흰색)와 S26 종이 위 글 색
private val PAPER = Color.White
private val PAPER_TEXT = Color(0xFF3F4948)
private const val PAPER_RATIO = 600f / 848f

/** 상태 표시줄 양 끝에서 시계와 아이콘이 차지하는 폭 */
private val STATUS_CORNER = 160.dp

/** 발표 모드의 막대나 쪽 정리의 단추 위로 알림을 올리는 높이 */
private val BAR_SPACE = 84.dp

// 작은 쪽 그림 폭(ARCHITECTURE 「목차, 작은 쪽, 찾기, 글 고르기」)
private val THUMB_WIDTH = 120.dp
