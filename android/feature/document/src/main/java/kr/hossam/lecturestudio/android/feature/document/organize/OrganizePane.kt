package kr.hossam.lecturestudio.android.feature.document.organize

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kr.hossam.lecturestudio.android.core.data.settings.ShortcutAction
import kr.hossam.lecturestudio.android.core.model.ReadTheme
import kr.hossam.lecturestudio.android.core.ui.ActionButton
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.core.ui.hasModifier
import kr.hossam.lecturestudio.android.feature.document.DocumentLoad
import kr.hossam.lecturestudio.android.feature.document.DocumentViewModel
import kr.hossam.lecturestudio.android.feature.document.ink.InkSession
import kr.hossam.lecturestudio.android.feature.document.ink.actionOf
import kr.hossam.lecturestudio.android.feature.document.reader.PageThumbs
import kr.hossam.lecturestudio.android.feature.document.save.extractName
import kr.hossam.lecturestudio.android.feature.document.save.onSaveKey

/**
 * S28~S29 쪽 정리 화면. 문서 자리를 덮음. 누르면 그 쪽을 「보기」로 열고, 길게 누르면 고름.
 * 고른 쪽이 있는 동안은 누르기가 고르기와 빼기임.
 * [locked]는 문서가 쪽 바꾸기를 막아 두었는지, [onInsert]는 그 자리에 넣을 PDF를 고르게 함
 */
@Composable
internal fun OrganizePane(
    ready: DocumentLoad.Ready,
    name: String,
    locked: Boolean,
    thumbs: PageThumbs,
    viewModel: DocumentViewModel,
    theme: ReadTheme,
    focus: FocusRequester,
    onInsert: (Int) -> Unit,
) {
    val organizer = viewModel.organizer
    BackHandler { if (organizer.hasPicked) organizer.unpick() else viewModel.organize(false) }
    val grid = rememberLazyGridState(initialFirstVisibleItemIndex = Snapshot.withoutReadObservation { ready.canvas.page })
    Surface(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { viewModel.onSaveKey(it) || viewModel.onOrganizeKey(it, ready.ink) }
            .focusRequester(focus)
            .focusable(),
        color = MaterialTheme.colorScheme.surfaceDim,
    ) {
        Column {
            PickedStrip(viewModel, name, locked)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                PageGrid(thumbs, ready.document, ready.ink, viewModel, theme, grid, PANE_GRID, picks = true, onInsert) { page, id, thumb ->
                    val picked = organizer.isPicked(id)
                    val onClick = {
                        if (organizer.hasPicked) {
                            organizer.toggle(id)
                        } else {
                            viewModel.organize(false)
                            ready.canvas.jumpTo(page)
                        }
                    }
                    thumb(picked, picked, Modifier.clickable(onClick = onClick))
                }
                InsertButton(viewModel, onInsert, Modifier.align(Alignment.BottomEnd).padding(24.dp))
            }
        }
    }
}

/** 고른 쪽 수와 그 쪽에 할 일. 고른 쪽이 없으면 쓰는 법을, 문서가 쪽 바꾸기를 막으면 그 까닭을 보임 */
@Composable
private fun PickedStrip(
    viewModel: DocumentViewModel,
    name: String,
    locked: Boolean,
) {
    val organizer = viewModel.organizer
    val picked = organizer.picked
    val extract =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
            if (uri != null) viewModel.extractPages(uri)
        }
    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.tertiaryContainer) {
        Row(Modifier.heightIn(min = 48.dp).padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                when {
                    picked.isNotEmpty() -> stringResource(R.string.pages_picked, picked.size)
                    locked -> stringResource(R.string.pages_denied)
                    else -> stringResource(R.string.pages_hint)
                },
                Modifier.weight(1f),
                fontSize = 13.sp,
            )
            if (picked.isEmpty()) return@Row
            ActionButton(R.drawable.ic_rotate, R.string.pages_rotate) { viewModel.rotatePages(picked) }
            ActionButton(R.drawable.ic_cut, R.string.pages_cut) { organizer.cut(picked) }
            ActionButton(R.drawable.ic_delete, R.string.pages_delete) { viewModel.deletePages(picked) }
            ActionButton(R.drawable.ic_save_as, R.string.pages_extract) { extract.launch(extractName(name)) }
            ActionButton(R.drawable.ic_close, R.string.pages_unpick, onClick = organizer::unpick)
        }
    }
}

@Composable
private fun InsertButton(
    viewModel: DocumentViewModel,
    onInsert: (Int) -> Unit,
    modifier: Modifier,
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        ExtendedFloatingActionButton(
            text = { Text(stringResource(R.string.pages_add)) },
            icon = { Icon(painterResource(R.drawable.ic_add), contentDescription = null) },
            onClick = { open = true },
        )
        val close = { open = false }
        DropdownMenu(open, onDismissRequest = close) {
            InsertMenuItems(viewModel, viewModel.organizer.end, onInsert, close)
        }
    }
}

/** 쪽 정리 화면의 단축키. 받아 쓴 키면 참 */
private fun DocumentViewModel.onOrganizeKey(
    event: KeyEvent,
    ink: InkSession,
): Boolean {
    if (event.type != KeyEventType.KeyDown || event.isAltPressed || event.nativeKeyEvent.repeatCount > 0) return false
    val picked = organizer.picked
    if (event.isCtrlPressed || event.isMetaPressed) {
        when {
            event.key == Key.Z && event.isShiftPressed -> ink.redo()
            event.key == Key.Z -> ink.undo()
            event.key == Key.Y -> ink.redo()
            event.key == Key.X && picked.isNotEmpty() -> organizer.cut(picked)
            event.key == Key.V && organizer.cut.isNotEmpty() -> movePages(organizer.cut, organizer.end)
            else -> return false
        }
        return true
    }
    when {
        ink.actionOf(event) == ShortcutAction.BLANK -> addBlankPage(organizer.end)
        event.key == Key.Delete && picked.isNotEmpty() -> deletePages(picked)
        event.key == Key.Escape -> if (picked.isEmpty()) organize(false) else organizer.unpick()
        else -> return false
    }
    return true
}

/** 「보기」와 「메모·펜」의 빈 쪽 추가 키: 지금 쪽 뒤에 빈 쪽을 넣고 그 쪽으로 감. 글을 쓰는 동안은 받지 않음 */
internal fun DocumentViewModel.onBlankPageKey(
    event: KeyEvent,
    ready: DocumentLoad.Ready,
): Boolean {
    if (event.type != KeyEventType.KeyDown || event.hasModifier || ready.ink.isWriting) return false
    if (ready.ink.actionOf(event) != ShortcutAction.BLANK) return false
    if (event.nativeKeyEvent.repeatCount == 0) addBlankPage(ready.canvas.page + 1, show = true)
    return true
}

private val PANE_GRID = GridShape(GridCells.Adaptive(120.dp), padding = 24.dp, across = 28.dp, down = 24.dp)
