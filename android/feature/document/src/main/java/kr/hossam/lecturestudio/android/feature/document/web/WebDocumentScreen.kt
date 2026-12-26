package kr.hossam.lecturestudio.android.feature.document.web

import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import kotlinx.coroutines.launch
import kr.hossam.lecturestudio.android.core.data.settings.Settings
import kr.hossam.lecturestudio.android.core.model.BodyWidth
import kr.hossam.lecturestudio.android.core.model.DocumentKind
import kr.hossam.lecturestudio.android.core.model.ReadTheme
import kr.hossam.lecturestudio.android.core.ui.ActionButton
import kr.hossam.lecturestudio.android.core.ui.DelayedProgressLine
import kr.hossam.lecturestudio.android.core.ui.LocalRecordStage
import kr.hossam.lecturestudio.android.core.ui.MessageHost
import kr.hossam.lecturestudio.android.core.ui.Pill
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.core.ui.ShownForClass
import kr.hossam.lecturestudio.android.core.ui.SideLayout
import kr.hossam.lecturestudio.android.core.ui.isWide
import kr.hossam.lecturestudio.android.core.ui.openLink
import kr.hossam.lecturestudio.android.core.ui.shareDocument
import kr.hossam.lecturestudio.android.feature.document.BehindStatusBar
import kr.hossam.lecturestudio.android.feature.document.DocumentFrame
import kr.hossam.lecturestudio.android.feature.document.DocumentHost
import kr.hossam.lecturestudio.android.feature.document.LookFloats
import kr.hossam.lecturestudio.android.feature.document.MenuTitle
import kr.hossam.lecturestudio.android.feature.document.OpenFailedPane
import kr.hossam.lecturestudio.android.feature.document.ThemeRow
import kr.hossam.lecturestudio.android.feature.document.ink.InkLayer
import kr.hossam.lecturestudio.android.feature.document.ink.looseToolKit
import kr.hossam.lecturestudio.android.feature.document.isLight
import kr.hossam.lecturestudio.android.feature.document.look.DocumentBars
import kr.hossam.lecturestudio.android.feature.document.look.Floats
import kr.hossam.lecturestudio.android.feature.document.look.SideItem
import kr.hossam.lecturestudio.android.feature.document.look.clearOf
import kr.hossam.lecturestudio.android.feature.document.look.lowers
import kr.hossam.lecturestudio.android.feature.document.organize.HelpItem
import kr.hossam.lecturestudio.android.feature.document.organize.MenuItem
import kr.hossam.lecturestudio.android.feature.document.present.HideSystemBars
import kr.hossam.lecturestudio.android.feature.document.present.StageBar
import kr.hossam.lecturestudio.android.feature.document.present.roomRatio
import kr.hossam.lecturestudio.android.feature.document.present.stageModifier
import kr.hossam.lecturestudio.android.feature.document.save.DocumentEvent
import kr.hossam.lecturestudio.android.feature.document.search.FIND_SPACE
import kr.hossam.lecturestudio.android.feature.document.search.FindBar
import kr.hossam.lecturestudio.android.feature.document.side.DEEPEST_INDENT
import kr.hossam.lecturestudio.android.feature.document.side.EmptyList
import kr.hossam.lecturestudio.android.feature.document.side.LIST_PADDING
import kr.hossam.lecturestudio.android.feature.document.side.SideRow
import kotlin.math.roundToInt

/** 웹뷰로 보는 문서(md, ipynb, html)의 화면. 판서는 저장하지 않으므로 떠날 때 묻지 않음 */
@Composable
fun WebDocumentScreen(
    viewModel: WebDocumentViewModel,
    host: DocumentHost,
) {
    LifecycleStartEffect(viewModel) { onStopOrDispose { viewModel.onStop() } }
    val snackbar = remember { SnackbarHostState() }
    WebEvents(viewModel, snackbar, host.onLeave)
    val close = { viewModel.leave(null) }
    val error = viewModel.error
    val html = viewModel.html
    var fullPage by rememberSaveable { mutableStateOf(false) }
    val ready = viewModel.shown && error == null
    val recording = ready && LocalRecordStage.current.ratio != null
    val full = fullPage && ready && !recording
    LaunchedEffect(viewModel, recording) { viewModel.record(recording) }
    if (ready && viewModel.page.slide != null) viewModel.classroom?.let { ShownForClass(it) }
    if (recording) {
        // 녹화를 끝내야 문서를 떠남
        BackHandler {}
        HideSystemBars(recording = true)
    }
    val floats = remember { Floats() }
    val slide = viewModel.page.slide
    val bars =
        DocumentBars(
            host,
            viewModel.name,
            note = if (viewModel.shown) stringResource(viewModel.notSaved) else null,
            onHome = host.onHome ?: close,
            kit = if (ready) looseToolKit(viewModel.ink) else null,
            sideOpen = viewModel.sideOpen,
            // html은 목차를 만들지 않음
            onSide = if (html == null) viewModel::toggleSide else null,
            // Slidev는 지금 쪽의 글만 화면에 있어 찾기가 맞지 않음
            onFind = if (slide == null) viewModel::openFind else null,
            save = null,
            more = { MoreMenu(viewModel, host, onFull = { fullPage = true }) },
            pages = slide?.let { { SlideButtons(it, viewModel.page::turn) } },
            onEndFull = { fullPage = false },
        )
    Box(Modifier.fillMaxSize()) {
        DocumentFrame(
            bars,
            floats,
            full,
            bare = recording,
            hasBanner = html != null && error == null && !recording && viewModel.hasBanner(html),
            banners = { if (html != null) HtmlBanners(viewModel, html) },
            behind = if (recording) Color.Black else null,
        ) {
            if (error == null) {
                WebContent(viewModel, bars, floats, full)
                if (!viewModel.shown) DelayedProgressLine(progress = null)
            } else {
                OpenFailedPane(
                    floats,
                    error,
                    onRemove = {
                        viewModel.removeFromRecent()
                        close()
                    },
                    onFindAgain = host.onPickFile,
                )
            }
            MessageHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = floats.lift()))
        }
        if (viewModel.exporting) {
            // PDF를 만드는 동안 글과 판서가 바뀌지 않게 화면 전체의 입력을 막음
            BackHandler {}
            Box(Modifier.fillMaxSize().clickable(interactionSource = null, indication = null) {}) { DelayedProgressLine(progress = null) }
        }
    }
}

@Composable
private fun WebEvents(
    viewModel: WebDocumentViewModel,
    snackbar: SnackbarHostState,
    onLeave: (String?) -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val currentOnLeave by rememberUpdatedState(onLeave)
    LaunchedEffect(viewModel) {
        val say = { text: Int -> launch { snackbar.showSnackbar(resources.getString(text)) } }
        viewModel.events.collect { event ->
            when (event) {
                is DocumentEvent.Say -> say(event.text)
                is DocumentEvent.OpenLink -> if (!context.openLink(event.uri)) say(R.string.link_no_app)
                is DocumentEvent.Share -> if (!context.shareDocument(event.uri, viewModel.kind)) say(R.string.share_failed)
                is DocumentEvent.Leave -> currentOnLeave(event.to)
                // 나머지는 PDF에서만 옴
                else -> Unit
            }
        }
    }
}

/** 글과 판서, 도구 막대, 찾기 막대, 목차. 녹화하는 동안에는 글과 판서만 문서 자리에 두고 도구 막대를 그 밖에 둠 */
@Composable
private fun WebContent(
    viewModel: WebDocumentViewModel,
    bars: DocumentBars,
    floats: Floats,
    full: Boolean,
) {
    val wide = isWide()
    val stageRatio = LocalRecordStage.current.ratio.takeIf { viewModel.shown }
    val roomRatio = roomRatio()
    val find = viewModel.find
    val focus = remember { FocusRequester() }
    // 찾기를 닫으면 단축키를 다시 받음
    LaunchedEffect(find == null) { if (find == null) focus.requestFocus() }
    // 문서가 다 그려진 뒤에만 녹화할 수 있음
    val stageSlot = if (viewModel.shown) stageModifier { if (viewModel.page.slide != null) SLIDE_RATIO else roomRatio } else Modifier
    val sideOpen = viewModel.sideOpen && !full && stageRatio == null
    BehindStatusBar(floats, webLights(viewModel, floats, finding = find != null), sideOpen)
    SideLayout(
        sideOpen,
        viewModel::toggleSide,
        side = { Headings(viewModel, onMoved = { if (!wide) viewModel.toggleSide() }, top = floats.topInset(), it) },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                // 슬라이드는 만지지 않고 오래 볼 수 있음
                .then(if (viewModel.page.slide != null) Modifier.keepScreenOn() else Modifier)
                .onPreviewKeyEvent { viewModel.onKey(it) }
                .focusRequester(focus)
                .focusable(),
        ) {
            // 찾기 막대가 위에 뜬 도구를 가리지 않게 함
            val below = Modifier.padding(top = if (find != null) FIND_SPACE + floats.topInset() else 0.dp)
            WebReader(viewModel, below.webRoom(viewModel, floats).lowers(floats).then(stageSlot))
            if (viewModel.shown && stageRatio == null) LookFloats(bars, floats, full, finding = find != null, below)
        }
        if (stageRatio != null) StageBar(stageRatio) { WebStageBar(viewModel, bars.host.record) }
        if (find != null) {
            FindBar(
                viewModel,
                find.query,
                hasPlace = find.count > 0,
                viewModel::search,
                onMove = { viewModel.page.findNext(it > 0) },
                viewModel::closeFind,
                Modifier.align(Alignment.TopCenter).padding(top = floats.topInset()),
            ) { FindCount(find) }
        }
    }
}

/** 상태 표시줄 밑에 보이는 글과 바탕이 밝은지. html과 찾는 동안의 글은 그 아래에서 시작해 바탕만 보임([webRoom]) */
@Composable
private fun webLights(
    viewModel: WebDocumentViewModel,
    floats: Floats,
    finding: Boolean,
): Set<Boolean> {
    val behind = MaterialTheme.colorScheme.surfaceDim.isLight
    if (finding || !viewModel.shown || viewModel.html != null) return setOf(behind)
    val paper = viewModel.ink.options.readTheme != ReadTheme.DARK
    val room = floats.room()
    return if (room.left > 0f || room.right > 0f) setOf(paper, behind) else setOf(paper)
}

/**
 * 겹쳐 뜬 도구가 글을 가리지 않게 함. md와 ipynb는 글의 위아래에 여백을 두어 끝까지 밀어 보게 하고, 여백을 넣을 수 없는 html은 웹뷰를 줄임.
 * 물러나는 필통이면 남는 만큼만 줄임
 */
@Composable
private fun Modifier.webRoom(
    viewModel: WebDocumentViewModel,
    floats: Floats,
): Modifier {
    if (viewModel.html != null) return clearOf(floats)
    val room = floats.room()
    val density = LocalDensity.current
    LaunchedEffect(viewModel.page.view, room.top, room.bottom, density) {
        viewModel.page.makeRoom(room.top / density.density, room.bottom / density.density)
    }
    return clearOf(floats, sidesOnly = true)
}

/** 웹뷰와 그 위의 판서 층. 둘을 한 뷰에 겹쳐야 판서 층의 좌표가 웹뷰의 좌표와 같음 */
@Composable
private fun WebReader(
    viewModel: WebDocumentViewModel,
    modifier: Modifier,
) {
    val page = viewModel.page
    val markup = viewModel.ink.markup
    // 웹뷰가 죽어 새로 만들면 새것을 붙임
    key(page.view) {
        AndroidView(
            factory = { context ->
                FrameLayout(context).apply {
                    addView(page.attach(context), MATCH_PARENT, MATCH_PARENT)
                    addView(InkLayer(context, viewModel.ink), MATCH_PARENT, MATCH_PARENT)
                }
            },
            modifier = Modifier.fillMaxSize().then(modifier),
            onRelease = page::detach,
            update = { it.getChildAt(1).visibility = if (markup) View.VISIBLE else View.GONE },
        )
    }
}

/** 「3 / 17」 */
@Composable
private fun FindCount(find: WebFind) {
    if (find.query.isBlank()) return
    Text(
        if (find.count > 0) stringResource(R.string.s11_count, find.current + 1, find.count) else stringResource(R.string.s11_none),
        fontSize = 13.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
    )
}

/** 옆 칸의 목차. 지금 읽는 제목을 칠하고, 처음 열 때 그 제목이 보이게 둠 */
@Composable
private fun Headings(
    viewModel: WebDocumentViewModel,
    onMoved: () -> Unit,
    top: Dp,
    modifier: Modifier,
) {
    val page = viewModel.page
    val headings = page.headings
    Row(modifier.background(MaterialTheme.colorScheme.surfaceContainerLow).padding(top = top)) {
        Box(Modifier.weight(1f)) {
            if (headings.isEmpty()) {
                EmptyList(R.string.s8_empty)
            } else {
                LazyColumn(state = rememberLazyListState(page.heading.coerceAtLeast(0)), contentPadding = LIST_PADDING) {
                    itemsIndexed(headings) { index, heading ->
                        SideRow(
                            title = heading.title,
                            selected = index == page.heading,
                            indent = heading.depth.coerceAtMost(DEEPEST_INDENT),
                            onClick = {
                                page.goHeading(index)
                                onMoved()
                            },
                        )
                    }
                }
            }
        }
        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
private fun MoreMenu(
    viewModel: WebDocumentViewModel,
    host: DocumentHost,
    onFull: () -> Unit,
) {
    val settings = viewModel.ink.options
    var open by remember { mutableStateOf(false) }
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(DocumentKind.PDF.mime)) { target ->
            if (target != null) viewModel.export(target)
        }
    Box {
        ActionButton(R.drawable.ic_more, R.string.action_more) { open = true }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            val close = { open = false }
            val pick = { next: (Settings) -> Settings ->
                close()
                viewModel.change(next)
            }
            MenuTitle(viewModel.name, stringResource(viewModel.notSaved))
            if (viewModel.html == null) SideItem(close, viewModel::toggleSide)
            MenuItem(R.drawable.ic_fullscreen, stringResource(R.string.full_start), close, onClick = onFull)
            if (viewModel.html == null) {
                MenuItem(R.drawable.ic_save_as, stringResource(R.string.web_export), close) {
                    picker.launch(viewModel.name.substringBeforeLast('.') + ".pdf")
                }
            }
            MenuItem(R.drawable.ic_share, stringResource(R.string.action_share), close, onClick = viewModel::share)
            host.recordItem(close)
            HorizontalDivider()
            MenuItem(R.drawable.ic_close, stringResource(R.string.close_document), close) { viewModel.leave(null) }
            HorizontalDivider()
            MenuItem(R.drawable.ic_settings, stringResource(R.string.action_settings), close, onClick = host.onSettings)
            HelpItem(close)
            MenuItem(R.drawable.ic_feedback, stringResource(R.string.fb_title), close, onClick = host.onFeedback)
            // html은 문서가 적은 모양 그대로 보임
            if (viewModel.html == null) {
                Row(MENU_ROW, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    Text(stringResource(R.string.web_width), fontSize = 13.sp)
                    for (width in BodyWidth.entries) {
                        Pill(width.label, settings.bodyWidth == width) { pick { it.copy(bodyWidth = width) } }
                    }
                }
                TextScale(settings.textScale) { scale -> viewModel.change { it.copy(textScale = scale) } }
                ThemeRow(settings.readTheme) { theme -> pick { it.copy(readTheme = theme) } }
            }
        }
    }
}

/** 글자 크기 한 단계씩. 이어서 누르게 메뉴를 닫지 않음 */
@Composable
private fun TextScale(
    scale: Float,
    onPick: (Float) -> Unit,
) {
    val at = Settings.TEXT_SCALES.indexOf(scale)
    Row(MENU_ROW, verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.web_text), fontSize = 13.sp)
        ScaleButton("−", R.string.web_text_smaller, Settings.TEXT_SCALES.getOrNull(at - 1), onPick)
        Text(stringResource(R.string.web_text_scale, (scale * 100).roundToInt()))
        ScaleButton("+", R.string.web_text_larger, Settings.TEXT_SCALES.getOrNull(at + 1), onPick)
    }
}

@Composable
private fun ScaleButton(
    sign: String,
    label: Int,
    next: Float?,
    onPick: (Float) -> Unit,
) {
    val description = stringResource(label)
    TextButton(
        onClick = { if (next != null) onPick(next) },
        modifier = Modifier.semantics { contentDescription = description },
        enabled = next != null,
    ) { Text(sign, fontSize = 18.sp) }
}

private val WebDocumentViewModel.notSaved
    get() =
        when (kind) {
            DocumentKind.NOTEBOOK -> R.string.web_not_saved_notebook
            DocumentKind.HTML -> if (page.slide == null) R.string.web_not_saved_html else R.string.web_not_saved_slides
            // PDF와 강의 파일, 초안은 이 화면에 오지 않음
            DocumentKind.MARKDOWN, DocumentKind.PDF, DocumentKind.LESSON, DocumentKind.DRAFT -> R.string.web_not_saved
        }

private val BodyWidth.label
    get() =
        when (this) {
            BodyWidth.NORMAL -> R.string.web_width_normal
            BodyWidth.WIDE -> R.string.web_width_wide
            BodyWidth.FULL -> R.string.web_width_full
        }

/** Slidev의 처음 슬라이드 비율 */
private const val SLIDE_RATIO = 16f / 9
private val MENU_ROW = Modifier.padding(horizontal = 16.dp)
