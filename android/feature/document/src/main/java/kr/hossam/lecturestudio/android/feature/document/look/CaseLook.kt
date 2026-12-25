package kr.hossam.lecturestudio.android.feature.document.look

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kr.hossam.lecturestudio.android.core.model.BarEdge
import kr.hossam.lecturestudio.android.core.model.Look
import kr.hossam.lecturestudio.android.core.ui.CaseTray
import kr.hossam.lecturestudio.android.core.ui.KEY_SIZE
import kr.hossam.lecturestudio.android.core.ui.LocalCaseColors
import kr.hossam.lecturestudio.android.core.ui.LocalLook
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.core.ui.tape
import kr.hossam.lecturestudio.android.core.ui.trayShape
import kr.hossam.lecturestudio.android.feature.document.belowStatusBar
import kr.hossam.lecturestudio.android.feature.document.ink.ToolButton
import kr.hossam.lecturestudio.android.feature.document.ink.inkColor
import kr.hossam.lecturestudio.android.feature.document.organize.LOCKED_ALPHA

// 필통: 필통에서 도구를 집어 씀. 문서를 만지면 펜 끝만 남기고 붙은 가장자리로 내려가고, 남은 곳을 누르면 올라옴

/** 위 한 줄: 첫 화면, 옆 칸, 찾기 / 마스킹테이프에 적은 이름 / 녹화, 저장, 더 보기 */
@Composable
internal fun CaseTop(bars: DocumentBars) {
    val back = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).belowStatusBar()
    Box(back.height(KEY_SIZE)) {
        // 이름이 양옆 단추의 폭과 상관없이 화면 가운데에 옴
        Row(Modifier.fillMaxWidth().height(KEY_SIZE), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Row {
                HomeKey(bars)
                if (bars.kit != null) {
                    SideKey(bars)
                    FindKey(bars)
                }
            }
            Row {
                if (bars.kit != null) {
                    bars.host.record()
                    bars.save?.invoke()
                    bars.more?.invoke()
                }
            }
        }
        val name =
            Modifier
                .align(
                    Alignment.Center,
                ).padding(horizontal = SIDE_KEYS)
                .widthIn(max = 320.dp)
                .rotate(-1f)
                .tape(LocalCaseColors.current.tape)
        DocumentName(bars, name.padding(horizontal = 22.dp, vertical = 3.dp), listsTabs = true, centered = true)
    }
}

/** 필통이면 문서를 밀기 시작할 때 내림. 누르기만 하면 그대로 둠. 입력은 그대로 아래로 보냄 */
@Composable
internal fun Modifier.lowers(floats: Floats): Modifier {
    if (LocalLook.current != Look.CASE) return this
    return pointerInput(floats) {
        awaitPointerEventScope {
            var from = Offset.Zero
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull() ?: continue
                if (change.pressed && !change.previousPressed) from = change.position
                if (change.pressed && (change.position - from).getDistance() > viewConfiguration.touchSlop) floats.low = true
            }
        }
    }
}

@Composable
internal fun BoxScope.CaseFloats(
    bars: DocumentBars,
    floats: Floats,
    full: Boolean,
    drawing: Boolean,
) {
    val kit = bars.kit ?: return
    val edge = kit.place.edge
    val docked = edge != BarEdge.FLOAT
    // 띄운 필통은 물러날 가장자리가 없으므로 흐려짐
    // 띄워 쓰다가 가장자리에 붙이면 올라온 채로 보임
    LaunchedEffect(edge) { floats.low = false }
    val inking = kit.drawing()
    LaunchedEffect(inking) { if (inking) floats.low = true }
    if (full) TopKeys(floats, edge) { FullKeys(bars) }
    val low = floats.low && docked
    val inset = if (edge == BarEdge.BOTTOM) bottomInset() else 0.dp
    val density = LocalDensity.current
    val depth = remember(edge) { mutableIntStateOf(0) }
    val down by animateFloatAsState(if (low) 1f else 0f, tween(DROP_MS, easing = LinearOutSlowInEasing))
    val drop = Modifier.offset { edge.outward * ((depth.intValue - (TRAY_LEFT + inset).roundToPx()).coerceAtLeast(0) * down) }
    val peek = with(density) { (TRAY_LEFT + inset).toPx() }
    DisposableEffect(floats, peek, docked) {
        floats.peek = peek.takeIf { docked }
        onDispose { floats.peek = null }
    }
    ToolBoard(
        kit,
        floats,
        margin = if (docked) 0.dp else FLOAT_MARGIN,
        gap = 6.dp,
        modifier = if (docked) Modifier else Modifier.yields(drawing),
        strip = kit.strip.takeUnless { low },
    ) {
        BoxWithConstraints {
            val (wide, tall) = maxWidth to maxHeight
            val out = PEN_OVER
            val over =
                when (edge) {
                    BarEdge.TOP -> Modifier.padding(bottom = out)
                    BarEdge.LEFT -> Modifier.padding(end = out)
                    BarEdge.RIGHT -> Modifier.padding(start = out)
                    BarEdge.BOTTOM, BarEdge.FLOAT -> Modifier.padding(top = out)
                }
            // 펜 끝이 필통 밖으로 나온 만큼도 비움
            Box(over.then(drop).onSizeChanged { depth.intValue = if (edge.isUpright) it.width else it.height }) {
                CaseTray(trayShape(edge)) {
                    if (edge.isUpright) {
                        SideTrayKeys(
                            kit,
                            floats,
                            edge,
                            tall,
                        )
                    } else {
                        TrayKeys(kit, floats, edge, trayPlan(kit, wide), inset)
                    }
                }
                if (low) RaiseKey(Modifier.matchParentSize()) { floats.low = false }
            }
        }
    }
    CornerChip(bars, floats, if (edge == BarEdge.BOTTOM) drop else Modifier)
}

/** 이 가장자리 밖으로 가는 방향 */
private val BarEdge.outward
    get() =
        when (this) {
            BarEdge.BOTTOM -> IntOffset(0, 1)
            BarEdge.TOP -> IntOffset(0, -1)
            BarEdge.LEFT -> IntOffset(-1, 0)
            BarEdge.RIGHT -> IntOffset(1, 0)
            BarEdge.FLOAT -> IntOffset.Zero
        }

/** 내려간 필통 위에 덮는 누르는 자리. 펜 끝도 함께 덮음 */
@Composable
private fun RaiseKey(
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val label = stringResource(R.string.case_raise)
    Box(
        modifier
            .semantics { contentDescription = label }
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick),
    )
}

/** 가로로 놓은 필통의 줄 수와 색·굵기를 놓는 방식 */
private class TrayPlan(
    val twoLines: Boolean,
    val fit: InkFit,
)

private fun trayPlan(
    kit: ToolKit,
    width: Dp,
): TrayPlan {
    val room = width - TRAY_SIDE * 2
    val pens = kit.pensLength
    val one = room - pens - KEY_SIZE * kit.otherKeys - TRAY_GAP * 3
    if (one >= kit.inkWidth(InkFit.WIDTH_MENU)) return TrayPlan(twoLines = false, kit.fitInk(one))
    return TrayPlan(twoLines = true, kit.fitInk(room - pens - TRAY_GAP))
}

private val ToolKit.pensLength get() = PEN_WIDTH * pens.size + PEN_SIDE * 2

/** 펜과 색·굵기를 뺀 단추: 실행 취소 둘과 손잡이까지 */
private val ToolKit.otherKeys get() = toolCount - pens.size + 3

@Composable
private fun TrayKeys(
    kit: ToolKit,
    floats: Floats,
    edge: BarEdge,
    plan: TrayPlan,
    inset: Dp,
) {
    val inks = @Composable { Row(verticalAlignment = Alignment.CenterVertically) { InkKeys(kit, plan.fit) } }
    val steps = @Composable { Row { StepKeys(kit) } }
    val inserts =
        @Composable {
            Row {
                ViewKey(kit)
                FadingKey(kit)
                ToolKeys(kit, kit.inserts)
                PictureKey(kit)
            }
        }
    if (!plan.twoLines) {
        TrayLine(TRAY_DEEP, Modifier.padding(bottom = inset)) {
            BarHandle(kit, floats)
            steps()
            Pens(kit, edge)
            inks()
            inserts()
        }
        return
    }
    // 아주 좁은 창에서는 밀어 봄
    val others =
        @Composable {
            TrayLine(TRAY_SECOND, Modifier.horizontalScroll(rememberScrollState())) {
                BarHandle(kit, floats)
                steps()
                inserts()
            }
        }
    Column(Modifier.padding(bottom = inset), horizontalAlignment = Alignment.CenterHorizontally) {
        // 펜은 늘 문서 쪽에 있음
        if (edge == BarEdge.TOP) others()
        TrayLine(TRAY_DEEP) {
            Pens(kit, edge)
            inks()
        }
        if (edge != BarEdge.TOP) others()
    }
}

/** 옆에 붙은 필통. 펜은 문서 쪽으로 눕고 단추는 두 줄로 늘어섬 */
@Composable
private fun SideTrayKeys(
    kit: ToolKit,
    floats: Floats,
    edge: BarEdge,
    height: Dp,
) {
    val lines = { keys: Int -> KEY_SIZE * ((keys + 1) / 2) }
    val room = height - TRAY_SIDE * 2 - kit.pensLength - lines(kit.otherKeys) - TRAY_GAP * 2
    val colors = kit.palette.colors.size
    val fit =
        when {
            lines(colors + kit.palette.widths.size) <= room -> InkFit.ALL
            lines(colors + 1) <= room -> InkFit.WIDTH_MENU
            else -> InkFit.ONE_MENU
        }
    Column(
        Modifier.width(TRAY_DEEP).padding(vertical = TRAY_SIDE),
        Arrangement.spacedBy(TRAY_GAP),
        Alignment.CenterHorizontally,
    ) {
        Pens(kit, edge)
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            Arrangement.spacedBy(TRAY_GAP),
            Alignment.CenterHorizontally,
        ) {
            FlowRow(maxItemsInEachRow = 2) { InkKeys(kit, fit, apart = false) }
            FlowRow(maxItemsInEachRow = 2) {
                StepKeys(kit)
                ViewKey(kit)
                FadingKey(kit)
                ToolKeys(kit, kit.inserts)
                PictureKey(kit)
                BarHandle(kit, floats)
            }
        }
    }
}

@Composable
private fun TrayLine(
    height: Dp,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) = Row(
    modifier.height(height).padding(horizontal = TRAY_SIDE),
    Arrangement.spacedBy(TRAY_GAP),
    Alignment.CenterVertically,
    content,
)

/** 주머니에 꽂힌 펜들. 촉이 문서 쪽으로 가게 [edge]에 맞춰 돌리고, 필통 밖으로 [PEN_OVER]만큼 나옴 */
@Composable
private fun Pens(
    kit: ToolKit,
    edge: BarEdge,
) {
    val turn =
        when (edge) {
            BarEdge.BOTTOM, BarEdge.FLOAT -> 0
            BarEdge.LEFT -> 90
            BarEdge.TOP -> 180
            BarEdge.RIGHT -> 270
        }
    // 줄의 높이보다 커서 문서 쪽으로 넘침
    Box(
        Modifier
            .turned(turn)
            .height(TRAY_DEEP)
            .requiredHeight(PEN_OVER + TRAY_DEEP)
            .offset(y = -PEN_OVER / 2)
            .clipToBounds(),
    ) {
        Row(Modifier.padding(horizontal = PEN_SIDE)) {
            // 위와 오른쪽에서는 돌린 만큼 차례도 뒤집혀 거꾸로 놓음
            for (button in if (turn < 180) kit.pens else kit.pens.asReversed()) PenKey(kit, button, turn)
        }
        PenPocket(Modifier.matchParentSize())
    }
}

/** 그림과 누르는 자리를 [degrees](90의 배수)만큼 돌림. 차지하는 자리도 함께 돎 */
private fun Modifier.turned(degrees: Int) =
    layout { measurable, constraints ->
        val lies = degrees % 180 != 0
        val item =
            measurable.measure(
                if (lies) Constraints(maxWidth = constraints.maxHeight, maxHeight = constraints.maxWidth) else constraints,
            )
        val width = if (lies) item.height else item.width
        val height = if (lies) item.width else item.height
        layout(width, height) {
            item.placeWithLayer((width - item.width) / 2, (height - item.height) / 2) { rotationZ = degrees.toFloat() }
        }
    }

@Composable
private fun PenKey(
    kit: ToolKit,
    button: ToolButton,
    turn: Int,
) {
    val held = kit.holds(button)
    val up by animateFloatAsState(if (held) 1f else 0f, tween(200, easing = PEN_BOUNCE))
    val style = kit.tools.style(button.tool)
    val ink by animateColorAsState(style?.let { inkColor(it.color) } ?: Color.White)
    val label = stringResource(button.label)
    Box(
        Modifier
            .size(PEN_WIDTH, PEN_HEIGHT)
            .selectable(held, interactionSource = null, indication = null, role = Role.Button) { kit.onTool(button.tool) }
            .semantics { contentDescription = label }
            .graphicsLayer {
                translationY = (PEN_DOWN - (PEN_DOWN - PEN_UP) * up).toPx()
                rotationZ = 3f * up
                alpha = if (kit.locked) LOCKED_ALPHA else 1f
            }.penArt(button.tool, ink, turn),
    )
}

private val PEN_BOUNCE = CubicBezierEasing(0.3f, 1.5f, 0.6f, 1f)

/** 위 줄에서 이름이 비켜 갈 양옆 단추의 폭 */
private val SIDE_KEYS = 156.dp

/** 화면 끝에서 문서 쪽으로 재는 필통의 깊이와, 두 줄일 때 더하는 것 */
private val TRAY_DEEP = 108.dp
private val TRAY_SECOND = 58.dp

/** 필통을 내렸을 때 남는 높이 */
private val TRAY_LEFT = 32.dp
private val TRAY_SIDE = 16.dp
private val TRAY_GAP = 14.dp

/** 띄운 필통이 화면 끝과 띄우는 폭 */
private val FLOAT_MARGIN = 8.dp

private val PEN_WIDTH = 66.dp
private val PEN_HEIGHT = 148.dp
private val PEN_OVER = 40.dp
private val PEN_SIDE = 16.dp

/** 쥐지 않은 펜과 쥔 펜이 내려앉은 깊이 */
private val PEN_DOWN = 42.dp
private val PEN_UP = 8.dp
private const val DROP_MS = 220
