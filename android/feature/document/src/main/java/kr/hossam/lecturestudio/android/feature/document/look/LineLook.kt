package kr.hossam.lecturestudio.android.feature.document.look

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kr.hossam.lecturestudio.android.core.model.BarEdge
import kr.hossam.lecturestudio.android.core.model.Look
import kr.hossam.lecturestudio.android.core.ui.ActionButton
import kr.hossam.lecturestudio.android.core.ui.KEY_SIZE
import kr.hossam.lecturestudio.android.core.ui.LocalClassStage
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.feature.document.belowStatusBar
import kr.hossam.lecturestudio.android.feature.document.ink.Separator

// 한 줄 정리: 탭과 도구를 위의 얇은 줄에 모음. 문서가 하나이면 탭 줄 없이 그 단추를 도구 줄에 함께 두어 한 줄을 아낌

/** 위의 줄들. 도구를 옮기면 그 줄이 없어지고 문서 단추만 남음. 전체 페이지 모드([full])에서는 펜을 쥔 동안만 도구 줄을 둠 */
@Composable
internal fun LineBars(
    bars: DocumentBars,
    floats: Floats,
    full: Boolean,
) {
    val kit = bars.kit
    val colors = MaterialTheme.colorScheme
    val tabbed = bars.host.tabs.size > 1
    val moved = kit?.isMoved == true
    Column(Modifier.fillMaxWidth().background(colors.surfaceContainerHighest).belowStatusBar()) {
        if (tabbed && !full) TabLine(bars, moved)
        val hidesTools = if (full) kit?.held == null || moved else bars.host.folded.value
        if (kit == null) {
            if (!tabbed) TitleLine(bars)
        } else if (moved) {
            if (!tabbed && !hidesTools) TitleLine(bars)
        } else if (!hidesTools) {
            BoxWithConstraints(Modifier.background(colors.surface)) {
                ToolLines(bars, kit, floats, maxWidth, holdsAll = !tabbed && !full)
            }
            HorizontalDivider(color = colors.outlineVariant)
        }
    }
}

@Composable
private fun Line(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().height(KEY_SIZE), verticalAlignment = Alignment.CenterVertically, content = content)

/** 이름과 문서 단추만 있는 줄 */
@Composable
private fun TitleLine(bars: DocumentBars) =
    Line {
        HomeKey(bars)
        if (bars.kit != null) SideKey(bars)
        DocumentName(bars, Modifier.weight(1f).padding(horizontal = 8.dp))
        if (bars.kit != null) {
            bars.save?.invoke()
            EndKeys(bars)
            FoldKey(bars)
        }
    }

/** 도구 막대를 위의 줄에서 떼어 옮겼는지 */
private val ToolKit.isMoved get() = place.edge != Look.LINE.firstBar.edge

@Composable
private fun TabLine(
    bars: DocumentBars,
    moved: Boolean,
) = Line {
    HomeKey(bars)
    SideKey(bars)
    TabStrip(bars.host.tabs, bars.host.tabScroll, Modifier.weight(1f))
    if (bars.kit != null) {
        // 접을 도구 줄이 없으면 그 줄에 있던 저장이 옴
        if (moved) bars.save?.invoke() else FoldKey(bars)
        EndKeys(bars)
    }
}

@Composable
private fun EndKeys(bars: DocumentBars) {
    bars.host.record()
    FindKey(bars)
    bars.more?.invoke()
}

@Composable
private fun FoldKey(bars: DocumentBars) {
    val folded = bars.host.folded
    val icon = Modifier.rotate(if (folded.value) 0f else 180f)
    ActionButton(R.drawable.ic_down, if (folded.value) R.string.line_unfold else R.string.line_fold, modifier = icon) {
        folded.value = !folded.value
    }
}

/** 도구 줄. [width]에 다 들어가면 한 줄, 아니면 두 줄. [holdsAll]이면 탭 줄에 있을 단추도 둠 */
@Composable
private fun ToolLines(
    bars: DocumentBars,
    kit: ToolKit,
    floats: Floats,
    width: Dp,
    holdsAll: Boolean,
) {
    val folded = bars.host.folded
    val handle = @Composable { BarHandle(kit, floats, onFold = { folded.value = true }.takeIf { holdsAll }) }
    val start = if (holdsAll) 1 + listOfNotNull(bars.onSide).size else 0
    val end = if (holdsAll) listOfNotNull(bars.onFind, bars.more).size else 0
    val record =
        if (!holdsAll) {
            0.dp
        } else if (LocalClassStage.current.keeping) {
            KEEPING_WIDTH
        } else {
            KEY_SIZE
        }
    val steps = 2 + listOfNotNull(bars.save).size
    val rest = KEY_SIZE * (1 + start + kit.toolCount + steps + end) + record + SEPARATOR
    if (rest + KEY_SIZE > width) return TwoToolLines(bars, kit, handle, width, holdsAll)
    val fit = kit.fitInk(width - rest)
    Line {
        if (holdsAll) {
            HomeKey(bars)
            SideKey(bars)
        }
        handle()
        AllToolKeys(kit)
        InkEnd(bars, kit, fit, hasName = holdsAll && width - rest - kit.inkWidth(fit) >= NAME_MIN, namePadding = 12.dp)
        // 단추를 접는 일은 손잡이의 메뉴에 있음. 가로 화면에서 색 여섯 개를 펴 둘 자리를 얻음
        if (holdsAll) EndKeys(bars)
    }
}

/** 도구 줄의 뒤쪽: 자리가 있으면 이름, 색과 굵기, 실행 취소, 저장 */
@Composable
private fun RowScope.InkEnd(
    bars: DocumentBars,
    kit: ToolKit,
    fit: InkFit,
    hasName: Boolean,
    namePadding: Dp,
) {
    if (hasName) DocumentName(bars, Modifier.weight(1f).padding(horizontal = namePadding)) else Spacer(Modifier.weight(1f))
    InkKeys(kit, fit)
    Separator()
    StepKeys(kit)
    bars.save?.invoke()
}

/** 첫 줄은 도구, 둘째 줄은 이름과 색, 굵기, 실행 취소, 저장. 아주 좁으면 도구만 밀어 봄 */
@Composable
private fun TwoToolLines(
    bars: DocumentBars,
    kit: ToolKit,
    handle: @Composable () -> Unit,
    width: Dp,
    holdsAll: Boolean,
) = Column {
    Line {
        if (holdsAll) {
            HomeKey(bars)
            SideKey(bars)
        }
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())) { AllToolKeys(kit) }
        if (holdsAll) {
            EndKeys(bars)
            FoldKey(bars)
        }
    }
    val steps = KEY_SIZE * (3 + listOfNotNull(bars.save).size) + SEPARATOR
    val fit = kit.fitInk(width - steps)
    Line {
        handle()
        InkEnd(bars, kit, fit, hasName = holdsAll && width - steps - kit.inkWidth(fit) >= NAME_MIN, namePadding = 16.dp)
    }
}

/** 문서 위에 겹치는 것: 옮긴 도구 막대, 방식 띠, 쪽 번호, 위의 줄이 없을 때의 단추 */
@Composable
internal fun BoxScope.LineFloats(
    bars: DocumentBars,
    floats: Floats,
    full: Boolean,
    drawing: Boolean,
) {
    val folded = bars.host.folded.value
    val kit = bars.kit ?: return
    val lone = folded && bars.host.tabs.size < 2
    if (full || lone) {
        TopKeys(floats, kit.place.edge, Modifier.yields(drawing)) { if (full) FullKeys(bars) else FoldKey(bars) }
    }
    val moved = kit.isMoved
    if (moved && (!full || kit.held != null)) {
        ToolBoard(
            kit,
            floats,
            MARGIN,
            bottom = bottomInset(),
            modifier = Modifier.yields(drawing),
            strip = kit.strip,
        ) { ToolBar(kit, floats) }
    } else if (floats.drag.moving) {
        // 위의 줄에서 떼어 끄는 동안 손가락을 따라다니는 표시
        ToolBoard(kit, floats, MARGIN) {
            FloatingKeys(Modifier) {
                Box(Modifier.size(KEY_SIZE), Alignment.Center) { Icon(painterResource(R.drawable.ic_grip), contentDescription = null) }
            }
        }
    }
    if (kit.strip != null && !moved && (full || !folded)) {
        // 단추가 있으면 띠를 그 아래에 둠
        val top = if (full) KEY_SIZE + 16.dp else 8.dp
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .then(floats.takes(Spot.TOP_STRIP))
                .padding(8.dp, top, 8.dp, 8.dp)
                .yields(drawing),
        ) {
            kit.strip()
        }
    }
    CornerChip(bars, floats, Modifier.yields(drawing))
}

/** 위 모서리에 뜨는 단추 묶음. 오른쪽에 붙은 도구 막대는 왼쪽으로, 위에 붙은 것은 아래로 비킴 */
@Composable
internal fun BoxScope.TopKeys(
    floats: Floats,
    edge: BarEdge,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    val place =
        when (edge) {
            BarEdge.TOP -> Modifier.align(Alignment.BottomStart).padding(bottom = bottomInset())
            BarEdge.RIGHT -> Modifier.align(Alignment.TopStart).then(floats.takes(Spot.TOP_LEFT))
            else -> Modifier.align(Alignment.TopEnd).then(floats.takes(Spot.TOP_RIGHT))
        }
    FloatingKeys(place.padding(8.dp).then(modifier), content)
}

/** 단추 몇 개가 뜨는 판 */
@Composable
internal fun FloatingKeys(
    modifier: Modifier,
    content: @Composable RowScope.() -> Unit,
) = Surface(modifier, MaterialTheme.shapes.medium, shadowElevation = 2.dp) {
    Row(verticalAlignment = Alignment.CenterVertically, content = content)
}

/** 오른쪽 아래 쪽 번호나 슬라이드 넘기기. 아래나 오른쪽에 붙은 도구 막대를 비킴 */
@Composable
internal fun BoxScope.CornerChip(
    bars: DocumentBars,
    floats: Floats,
    modifier: Modifier,
) {
    val pages = bars.pages ?: return
    val (up, over) = floats.beside()
    val place = Modifier.align(Alignment.BottomEnd).then(floats.takes(Spot.CORNER))
    FloatingKeys(place.padding(end = 12.dp + over, bottom = 12.dp + maxOf(up, bottomInset())).then(modifier)) { pages() }
}

private val NAME_MIN = 120.dp

/** 수업을 저장하는 동안의 시간(「1:03:07」까지)과 일시 정지, 끝내기가 차지하는 폭 */
private val KEEPING_WIDTH = 154.dp

/** 옮긴 도구 막대를 화면 끝에서 띄우는 폭 */
private val MARGIN = 10.dp
