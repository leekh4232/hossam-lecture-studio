package kr.hossam.lecturestudio.android.feature.document.ink

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kr.hossam.lecturestudio.android.core.model.InkPresets
import kr.hossam.lecturestudio.android.core.model.InkTool
import kr.hossam.lecturestudio.android.core.model.InkTools
import kr.hossam.lecturestudio.android.core.model.Look
import kr.hossam.lecturestudio.android.core.model.PenChoice
import kr.hossam.lecturestudio.android.core.model.PenKind
import kr.hossam.lecturestudio.android.core.model.ShapeKind
import kr.hossam.lecturestudio.android.core.ui.ActionButton
import kr.hossam.lecturestudio.android.core.ui.DISABLED
import kr.hossam.lecturestudio.android.core.ui.KEY_SIZE
import kr.hossam.lecturestudio.android.core.ui.KeyButton
import kr.hossam.lecturestudio.android.core.ui.LocalBarUpright
import kr.hossam.lecturestudio.android.core.ui.LocalLook
import kr.hossam.lecturestudio.android.core.ui.MessageHost
import kr.hossam.lecturestudio.android.core.ui.Pill
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.engine.api.AnnotKind
import kr.hossam.lecturestudio.android.feature.document.look.ToolKit
import kr.hossam.lecturestudio.android.feature.document.look.palette
import kr.hossam.lecturestudio.android.feature.document.organize.MenuItem
import java.text.DecimalFormat
import kotlin.math.roundToInt

internal enum class ToolButton(
    val tool: InkTool,
    @DrawableRes val icon: Int,
    @StringRes val label: Int,
) {
    PEN(InkTool.PEN, R.drawable.ic_pen, R.string.ink_pen),
    MARKER(InkTool.MARKER, R.drawable.ic_marker, R.string.ink_marker),
    ERASER(InkTool.ERASER, R.drawable.ic_eraser, R.string.ink_eraser),
    SELECT(InkTool.SELECT, R.drawable.ic_text_select, R.string.ink_select),
    TEXT(InkTool.TEXT, R.drawable.ic_text, R.string.ink_text),
    NOTE(InkTool.NOTE, R.drawable.ic_note, R.string.ink_note),
    SHAPE(InkTool.SHAPE, R.drawable.ic_shape, R.string.ink_shape),
}

/** 판서가 알리는 말. 새 말이 오면 앞의 것을 바로 바꿈 */
@Composable
internal fun InkMessages(
    session: InkSession,
    modifier: Modifier,
) {
    val host = remember { SnackbarHostState() }
    val resources = LocalResources.current
    LaunchedEffect(session, resources) {
        session.messages.receiveAsFlow().collectLatest { host.showSnackbar(resources.getString(it)) }
    }
    val context = LocalContext.current
    LaunchedEffect(session, context) {
        session.takenTexts.receiveAsFlow().collect { context.send(it) }
    }
    MessageHost(host, modifier)
}

private fun Context.send(taken: TakenText) {
    if (taken.share) {
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, taken.text)
        startActivity(Intent.createChooser(intent, null))
    } else {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, taken.text))
    }
}

@Composable
internal fun HistoryButtons(session: InkSession) {
    val history by session.history.collectAsStateWithLifecycle()
    HistoryButtons(history.canUndo, history.canRedo, session::undo, session::redo)
}

@Composable
internal fun HistoryButtons(
    canUndo: Boolean,
    canRedo: Boolean,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
) {
    ActionButton(R.drawable.ic_undo, R.string.ink_undo, enabled = canUndo, onClick = onUndo)
    ActionButton(R.drawable.ic_redo, R.string.ink_redo, enabled = canRedo, onClick = onRedo)
}

/** PDF의 도구(S13~S14)와 거기 딸린 띠. [locked]는 문서가 메모·주석을 막아 두었는지 */
@Composable
internal fun inkToolKit(
    session: InkSession,
    locked: Boolean,
): ToolKit {
    val history by session.history.collectAsStateWithLifecycle()
    val tools = session.tools
    val look = LocalLook.current
    return ToolKit(
        pens = PRESENT_TOOLS,
        inserts = INSERT_TOOLS,
        pictures = { PictureButton(session) },
        held = tools.tool.takeIf { session.markup },
        fading = null,
        locked = locked,
        tools = tools,
        palette = tools.palette(tools.tool),
        canUndo = history.canUndo,
        canRedo = history.canRedo,
        drawing = { session.drawing },
        strip = if (session.hasOptions) ({ ToolOptions(session) }) else null,
        onView = { session.showMarkup(false) },
        onTool = { if (session.markup) session.pressTool(it) else session.pickTool(it) },
        onFading = {},
        onColor = { color -> session.withTool { session.pickColor(color) } },
        onWidth = { width -> session.withTool { session.setTools(session.tools.withWidth(tools.tool, width)) } },
        onUndo = session::undo,
        onRedo = session::redo,
        place = session.options.bars.getValue(look),
        onPlace = { session.moveBar(look, it) },
    )
}

/** 「보기」에서 색이나 굵기를 고르면 마지막에 쓰던 도구를 쥠 */
private fun InkSession.withTool(act: () -> Unit) {
    if (!markup) pickTool(tools.tool)
    if (markup) act()
}

/** 발표 모드(S30)에서 잠깐 나오는 도구 막대. [onEnd]가 null이면 녹화하는 동안의 막대라, 녹화 단추를 밀리지 않는 맨 앞에 두고 끝내는 단추는 없음 */
@Composable
internal fun PresentBar(
    session: InkSession,
    onBlankPage: () -> Unit,
    onEnd: (() -> Unit)?,
    record: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val presenting = session.presenting ?: return
    val tools = session.tools
    Bar(modifier, lead = { if (onEnd == null) record() }) {
        ToolIcon(R.drawable.ic_fading_pen, R.string.ink_fading, presenting.fading, onClick = session::pickFading)
        for (button in PRESENT_TOOLS) {
            val held = !presenting.fading && tools.tool == button.tool
            Box {
                ToolIcon(button, held) { if (button == ToolButton.PEN) session.pressTool(button.tool) else session.pickTool(button.tool) }
                if (button == ToolButton.PEN) PenMenu(session, open = held && session.moreOptions)
            }
        }
        PenChoices(tools, session.held, presenting.pen.takeIf { presenting.fading }, { session.pickColor(it) }) {
            if (presenting.fading) session.widenFading(it) else session.setTools(tools.withWidth(tools.tool, it))
        }
        Separator()
        HistoryButtons(session)
        ActionButton(R.drawable.ic_add, R.string.present_blank, onClick = onBlankPage)
        ActionButton(R.drawable.ic_back, R.string.ink_prev_page) { session.canvas.turn(forward = false) }
        ActionButton(R.drawable.ic_back, R.string.ink_next_page, modifier = Modifier.rotate(180f)) { session.canvas.turn(forward = true) }
        if (onEnd == null) return@Bar
        record()
        ActionButton(R.drawable.ic_close, R.string.present_end, onClick = onEnd)
    }
}

/** 발표 모드에서 쥔 펜을 한 번 더 누르면 뜨는 펜 종류 */
@Composable
private fun PenMenu(
    session: InkSession,
    open: Boolean,
) {
    DropdownMenu(open, onDismissRequest = session::closeOptions) {
        PenKinds(session.tools) {
            session.pickPen(it)
            session.closeOptions()
        }
    }
}

/** 쥔 도구 [held]의 색과 굵기. [fadingPen]은 지워지는 펜을 쥐었을 때만 있음 */
@Composable
internal fun PenChoices(
    tools: InkTools,
    held: InkTool,
    fadingPen: PenChoice?,
    onColor: (Int) -> Unit,
    onWidth: (Float) -> Unit,
) {
    val presets = if (fadingPen != null) tools.presets.fading else tools.presetsOf(held)
    val color = if (fadingPen != null) fadingPen.color else tools.color(held)
    if (color != null) {
        Separator()
        Swatches(presets.colors, color, onColor)
    }
    Separator()
    WidthBars(presets.widths, fadingPen?.width ?: tools.width(held), onWidth)
}

/** 발표 모드에서 쥔 도구의 그림과 이름 */
internal fun InkSession.heldTool(): Pair<Int, Int> {
    if (fading) return R.drawable.ic_fading_pen to R.string.ink_fading
    val button = ToolButton.entries.first { it.tool == tools.tool }
    return button.icon to button.label
}

/** 그림과 서명을 넣는 단추. 그림은 사진 고르기 창에서 고름 */
@Composable
private fun PictureButton(session: InkSession) {
    val scope = rememberCoroutineScope()
    val resolver = LocalContext.current.contentResolver
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) {
                scope.launch {
                    val picture = readPicture(resolver, uri)
                    if (picture == null) session.messages.trySend(R.string.picture_failed) else session.putPicture(picture)
                }
            }
        }
    var open by remember { mutableStateOf(false) }
    Box {
        ActionButton(R.drawable.ic_image, R.string.ink_picture_sign) { open = true }
        val close = { open = false }
        DropdownMenu(open, onDismissRequest = close) {
            MenuItem(R.drawable.ic_image, stringResource(R.string.ink_picture), close) {
                session.letGo()
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
            MenuItem(R.drawable.ic_sign, stringResource(R.string.ink_signature), close) { session.openSigning() }
        }
    }
}

/** 방식 띠에 보일 것이 있는지. 쓰는 동안에는 쓰는 칸과 그 옆 막대를 가리지 않게 숨김. 글자 크기도 그 막대에 있음 */
private val InkSession.hasOptions
    get() =
        markup &&
            editor == null &&
            when (tools.tool) {
                InkTool.PEN, InkTool.SELECT -> moreOptions
                InkTool.NOTE -> false
                else -> true
            }

/** 도구에 딸린 띠: 형광펜, 지우개, 도형은 방식을, 글 상자는 글자 크기를 늘 보이고, 고른 도구를 한 번 더 누르면 펜 종류, 투명도, 손가락 그리기를 더함 */
@Composable
private fun ToolOptions(session: InkSession) {
    val tools = session.tools
    Bar(spacing = 6.dp) {
        when (tools.tool) {
            InkTool.PEN -> PenKinds(tools, session::pickPen)
            InkTool.MARKER -> {
                Pill(R.string.ink_marker_text, !tools.markerFree) { session.setTools(tools.copy(markerFree = false)) }
                Pill(R.string.ink_marker_free, tools.markerFree) { session.setTools(tools.copy(markerFree = true)) }
            }
            InkTool.ERASER -> {
                EraseWays(tools, session::setTools)
                TextButton(onClick = session::clearPage) { Text(stringResource(R.string.ink_clear_page)) }
            }
            InkTool.TEXT -> return@Bar TextSizes(tools.textSize, session::setTextSize)
            InkTool.SHAPE -> {
                for ((kind, label) in SHAPES) {
                    Pill(label, tools.shape == kind) { session.setTools(tools.copy(shape = kind)) }
                }
            }
            InkTool.SELECT, InkTool.NOTE -> Unit
        }
        if (!session.moreOptions) return@Bar
        Opacities(tools, tools.tool, session::setTools)
        Pill(R.string.ink_finger_draws, session.options.fingerDraws, session::toggleFingerDraws)
    }
}

@Composable
internal fun EraseWays(
    tools: InkTools,
    onPick: (InkTools) -> Unit,
) {
    Pill(R.string.ink_erase_whole, !tools.erasePart) { onPick(tools.copy(erasePart = false)) }
    Pill(R.string.ink_erase_part, tools.erasePart) { onPick(tools.copy(erasePart = true)) }
}

/** 도구 [held]의 투명도. 고를 것이 없는 도구면 아무것도 보이지 않음 */
@Composable
internal fun Opacities(
    tools: InkTools,
    held: InkTool,
    onPick: (InkTools) -> Unit,
) {
    val choice = tools.choice(held) ?: return
    val opacities = tools.presetsOf(held).opacities
    if (opacities.size < 2) return
    Text(stringResource(R.string.ink_opacity), fontSize = 13.sp)
    for (opacity in opacities) {
        val pick = { onPick(tools.withChoice(held, choice.copy(opacity = opacity))) }
        FilterChip(opacity == choice.opacity, onClick = pick, label = { Text("${(opacity * 100).roundToInt()}") })
    }
}

/** 길게 누른 자리에 뜨는 판(PC판의 우클릭 도구 판): 도구, 색, 펜이면 종류·굵기·투명도, 실행 취소·다시 실행·쪽 넘기기. 하나를 누르면 닫힘 */
@Composable
internal fun InkPanelPopup(session: InkSession) {
    val panel = session.panel ?: return
    val position = remember(panel) { AtPoint(panel.at.round()) }
    val close = { act: () -> Unit ->
        session.closePanel()
        act()
    }
    Popup(position, onDismissRequest = session::closePanel, properties = PopupProperties(focusable = true)) {
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 6.dp,
        ) {
            Column(Modifier.padding(6.dp)) {
                if (panel.forPicked) PickedMenu(session, close) else ToolPanel(session, panel, close)
            }
        }
    }
}

@Composable
private fun PickedMenu(
    session: InkSession,
    close: (() -> Unit) -> Unit,
) {
    Row {
        if (session.canCopy) {
            TextButton(onClick = { close(session::cutPicked) }) { Text(stringResource(R.string.ink_cut)) }
            TextButton(onClick = { close(session::copyPicked) }) { Text(stringResource(R.string.ink_copy)) }
        }
        TextButton(onClick = { close { session.paste() } }, enabled = session.clip != null) {
            Text(stringResource(R.string.ink_paste))
        }
    }
}

@Composable
private fun ToolPanel(
    session: InkSession,
    panel: InkPanel,
    close: (() -> Unit) -> Unit,
) {
    val tools = session.tools
    Row(verticalAlignment = Alignment.CenterVertically) {
        for (button in ToolButton.entries) {
            ToolIcon(button, selected = session.markup && tools.tool == button.tool) {
                // 글 고르기는 도구로 바꾸지 않고 누른 자리의 낱말을 바로 고름
                close { if (button.tool == InkTool.SELECT) session.pickWord(panel.at) else session.pickTool(button.tool) }
            }
        }
        TextButton(onClick = { close { session.showMarkup(false) } }, enabled = session.markup) {
            Text(stringResource(R.string.ink_mode_view))
        }
    }
    tools.color(tools.tool)?.let { color ->
        Row {
            val pick = { at: Int ->
                close {
                    session.pickTool(tools.tool)
                    session.pickColor(at)
                }
            }
            Swatches(tools.presetsOf(tools.tool).colors, color, pick)
        }
    }
    if (tools.tool == InkTool.PEN) {
        val pick = { next: InkTools ->
            close {
                session.pickTool(InkTool.PEN)
                session.setTools(next)
            }
        }
        Row { PenKinds(tools) { close { session.pickPen(it) } } }
        Row { WidthBars(tools.presetsOf(InkTool.PEN).widths, tools.pen.width) { pick(tools.withWidth(InkTool.PEN, it)) } }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Opacities(tools, InkTool.PEN, pick)
        }
    }
    Row {
        val history by session.history.collectAsStateWithLifecycle()
        ActionButton(R.drawable.ic_undo, R.string.ink_undo, history.canUndo) { close(session::undo) }
        ActionButton(R.drawable.ic_redo, R.string.ink_redo, history.canRedo) { close(session::redo) }
        ActionButton(R.drawable.ic_back, R.string.ink_prev_page) { close { session.canvas.turn(forward = false) } }
        ActionButton(R.drawable.ic_back, R.string.ink_next_page, modifier = Modifier.rotate(180f)) {
            close { session.canvas.turn(forward = true) }
        }
    }
    if (session.clip != null) {
        TextButton(onClick = { close { session.paste(panel.at) } }) { Text(stringResource(R.string.ink_paste)) }
    }
}

/** 누른 자리 오른쪽 아래. 창 밖으로 나가면 안쪽으로 당김 */
private class AtPoint(
    private val at: IntOffset,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val wanted = anchorBounds.topLeft + at
        return IntOffset(
            wanted.x.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
            wanted.y.coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0)),
        )
    }
}

/** 고른 것 막대(S16): 색, 굵기, 돌리기, 지우기. 종류에 따라 할 수 있는 것만 보임 */
@Composable
internal fun PickedBar(
    session: InkSession,
    picked: PickedAnnot,
    modifier: Modifier,
) {
    val kind = picked.annot.kind
    val style = picked.annot.style
    // 형광펜으로 칠한 것은 형광펜의 색과 굵기에서, 펜으로 그은 것은 그 펜 종류의 것에서 고름
    val marked = kind == AnnotKind.MARK || (style.pen == PenKind.BALL && style.opacity < 1f)
    val presets = session.tools.presets.of(if (marked) InkTool.MARKER else InkTool.PEN, style.pen)
    Bar(modifier) {
        if (kind.recolors) {
            Swatches(presets.colors, presets.colors.indexOf(style.color), { session.recolorPicked(presets.colors[it]) })
            Separator()
        }
        if (kind.widens) {
            WidthBars(presets.widths, style.width, session::widenPicked)
            Separator()
        }
        if (kind.turns) ActionButton(R.drawable.ic_rotate, R.string.ink_rotate) { session.turnPicked(90f) }
        ActionButton(R.drawable.ic_delete, R.string.ink_delete, onClick = session::deletePicked)
    }
}

// ---------- 막대 부품 ----------

/** 도구를 늘어놓는 막대. [LocalBarUpright]면 세로로 늘어섬. 자리가 모자라면 안에서 밀어 보고, [lead]는 밀리지 않고 맨 앞에 남음 */
@Composable
internal fun Bar(
    modifier: Modifier = Modifier,
    spacing: Dp = 2.dp,
    lead: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) {
    val upright = LocalBarUpright.current
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 4.dp,
    ) {
        val scroll = rememberScrollState()
        if (upright) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                lead()
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(scroll).padding(vertical = 6.dp),
                    Arrangement.spacedBy(spacing),
                    Alignment.CenterHorizontally,
                ) { content() }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                lead()
                Row(
                    Modifier.weight(1f, fill = false).horizontalScroll(scroll).padding(horizontal = 6.dp),
                    Arrangement.spacedBy(spacing),
                    Alignment.CenterVertically,
                ) { content() }
            }
        }
    }
}

@Composable
internal fun Separator() {
    val color = MaterialTheme.colorScheme.outlineVariant
    if (LocalBarUpright.current) {
        HorizontalDivider(Modifier.width(28.dp).padding(vertical = 6.dp), color = color)
    } else {
        VerticalDivider(Modifier.height(28.dp).padding(horizontal = 6.dp), color = color)
    }
}

@Composable
internal fun ToolIcon(
    button: ToolButton,
    selected: Boolean,
    onClick: () -> Unit,
) = ToolIcon(button.icon, button.label, selected, onClick = onClick)

@Composable
internal fun ToolIcon(
    @DrawableRes icon: Int,
    @StringRes label: Int,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) = KeyButton(stringResource(label), modifier, selected, onClick = onClick) { Icon(painterResource(icon), contentDescription = null) }

@Composable
internal fun TextSizes(
    selected: Float,
    onPick: (Float) -> Unit,
) {
    for (size in InkPresets.TEXT_SIZES) {
        FilterChip(size == selected, onClick = { onPick(size) }, label = { Text(stringResource(R.string.ink_size, size.roundToInt())) })
    }
}

/** [selected]는 고른 색의 자리. 목록에 없으면 음수이고, null이면 흐리게 보이고 누를 수 없음. [first]는 줄을 나눴을 때 첫 색의 차례 */
@Composable
internal fun Swatches(
    colors: List<Int>,
    selected: Int?,
    onPick: (Int) -> Unit,
    first: Int = 0,
) {
    val round = LocalLook.current == Look.CASE
    colors.forEachIndexed { i, color ->
        val picked = i == selected
        Choice(stringResource(R.string.ink_color, first + i + 1), picked, selected != null, onClick = { onPick(i) }) {
            if (round) Drop(inkColor(color), picked) else Chip(inkColor(color), picked)
        }
    }
}

/** 검정이나 흰 색 칸이 바탕에 묻히지 않게 하는 테두리. 바탕 위의 글자 색을 옅게 씀 */
@Composable
internal fun swatchEdge() = LocalContentColor.current.copy(alpha = 0.55f)

/** 네모난 색 칸 */
@Composable
private fun Chip(
    color: Color,
    picked: Boolean,
) {
    val outline = if (picked) Modifier.border(2.dp, LocalContentColor.current) else Modifier
    Box(
        Modifier
            .size(32.dp)
            .then(outline)
            .padding(4.dp)
            .background(color)
            .border(1.dp, swatchEdge()),
    )
}

/** 필통의 물감 방울. 고르면 조금 떠오름 */
@Composable
private fun Drop(
    color: Color,
    picked: Boolean,
) {
    val lift by animateFloatAsState(if (picked) 1f else 0f)
    val ring = if (picked) Modifier.border(2.dp, LocalContentColor.current, DROP) else Modifier
    Box(
        Modifier
            .graphicsLayer {
                translationY = -4.dp.toPx() * lift
                scaleX = 1f + 0.08f * lift
                scaleY = scaleX
            }.size(40.dp)
            .then(ring)
            .padding(4.dp)
            .background(Color.White, DROP)
            .padding(3.dp)
            .background(color, DROP),
    )
}

/** 굵기 프리셋. [selected]가 null이면 흐리게 보이고 누를 수 없음 */
@Composable
internal fun WidthBars(
    widths: List<Float>,
    selected: Float?,
    onPick: (Float) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    widths.forEachIndexed { i, width ->
        val picked = width == selected
        val label = stringResource(R.string.ink_width, DecimalFormat("0.#").format(width))
        Choice(label, picked, selected != null, if (picked) colors.secondaryContainer else Color.Transparent, { onPick(width) }) {
            val color = if (picked) colors.onSecondaryContainer else LocalContentColor.current
            CompositionLocalProvider(LocalContentColor provides color) { WidthBar(i) }
        }
    }
}

/** [level]번째 굵기를 가리키는 선. 실제 굵기가 아니라 차례를 보여 줌 */
@Composable
internal fun WidthBar(level: Int) {
    val shape = if (LocalLook.current == Look.CASE) CircleShape else RectangleShape
    Box(Modifier.size(24.dp, BARS[level.coerceAtMost(BARS.lastIndex)]).background(LocalContentColor.current, shape))
}

/** 색이나 굵기 하나를 고르는 칸 */
@Composable
private fun Choice(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    back: Color = Color.Transparent,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(
        Modifier
            .size(KEY_SIZE)
            .clip(MaterialTheme.shapes.small)
            .background(back)
            .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = label }
            .alpha(if (enabled) 1f else DISABLED),
        Alignment.Center,
    ) {
        content()
    }
}

// 굵기 프리셋 네 개의 선 높이
private val BARS = listOf(2.dp, 4.dp, 7.dp, 11.dp)

// 아래가 조금 더 둥근 물방울
private val DROP = RoundedCornerShape(topStartPercent = 50, topEndPercent = 50, bottomStartPercent = 42, bottomEndPercent = 42)

/** 지워지는 펜과 함께 두는 도구. 발표 모드와 웹뷰 문서가 씀 */
internal val PRESENT_TOOLS = listOf(ToolButton.PEN, ToolButton.MARKER, ToolButton.ERASER)

/** 글을 고르거나 쪽에 넣는 도구 */
private val INSERT_TOOLS = listOf(ToolButton.SELECT, ToolButton.TEXT, ToolButton.SHAPE, ToolButton.NOTE)

private val SHAPES =
    listOf(
        ShapeKind.SQUARE to R.string.shape_square,
        ShapeKind.CIRCLE to R.string.shape_circle,
        ShapeKind.ARROW to R.string.shape_arrow,
    )
