package kr.hossam.lecturestudio.android.feature.document.present

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kr.hossam.lecturestudio.android.core.model.IntRect
import kr.hossam.lecturestudio.android.core.model.stagePlan
import kr.hossam.lecturestudio.android.core.ui.LocalBarUpright
import kr.hossam.lecturestudio.android.core.ui.LocalRecordStage
import kotlin.math.roundToInt

// 녹화하는 동안의 문서 화면(ARCHITECTURE 「영상 녹화」). 도구를 문서 밖에 두어 영상에 들어가지 않게 함

/**
 * 이 문서를 녹화할 수 있게 알리고, 녹화하는 동안 문서에 붙일 Modifier를 돌려줌. 녹화하지 않으면 아무것도 바꾸지 않음.
 * [ratioOf]는 녹화를 시작할 때의 문서 비율(가로/세로)
 */
@Composable
internal fun stageModifier(ratioOf: () -> Float): Modifier {
    val stage = LocalRecordStage.current
    val owner = remember { Any() }
    val current by rememberUpdatedState(ratioOf)
    DisposableEffect(stage, owner) {
        stage.enter(owner) { current() }
        onDispose { stage.leave(owner) }
    }
    val ratio = stage.ratio ?: return Modifier
    val room = barRoom()
    return Modifier.stageRoom().then(
        Modifier
            .layout { measurable, constraints ->
                val page = room.plan(constraints, ratio).page
                val placeable = measurable.measure(Constraints.fixed(page.width, page.height))
                layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(page.left, page.top) }
            }.onGloballyPositioned {
                val at = it.positionOnScreen()
                val left = at.x.roundToInt()
                val top = at.y.roundToInt()
                stage.place(owner, IntRect(left, top, left + it.size.width, top + it.size.height))
            }.clipToBounds(),
    )
}

/** 문서 밖에 두는 도구 막대 [bar]. [LocalBarUpright]에 따라 가로나 세로로 늘어섬 */
@Composable
internal fun StageBar(
    ratio: Float,
    bar: @Composable () -> Unit,
) {
    val room = barRoom()
    BoxWithConstraints(Modifier.fillMaxSize().stageRoom()) {
        val plan = room.plan(constraints, ratio)
        val size = with(LocalDensity.current) { Modifier.size(plan.bar.width.toDp(), plan.bar.height.toDp()) }
        val sides =
            if (plan.upright) {
                WindowInsetsSides.Right + WindowInsetsSides.Vertical
            } else {
                WindowInsetsSides.Top +
                    WindowInsetsSides.Horizontal
            }
        Box(
            Modifier
                .offset { IntOffset(plan.bar.left, plan.bar.top) }
                .then(size)
                .windowInsetsPadding(WindowInsets.displayCutout.only(sides)),
            Alignment.Center,
        ) { CompositionLocalProvider(LocalBarUpright provides plan.upright, bar) }
    }
}

/** 문서 위나 오른쪽에 막대를 둘 폭(px)과 상태 표시줄의 높이. 카메라 구멍이 있으면 폭이 그만큼 넓음 */
internal class BarRoom(
    val above: Int,
    val beside: Int,
    private val status: Int,
) {
    fun plan(
        constraints: Constraints,
        ratio: Float,
    ) = stagePlan(constraints.maxWidth, constraints.maxHeight, ratio, above, beside, status)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun barRoom(): BarRoom {
    val density = LocalDensity.current
    val cutout = WindowInsets.displayCutout
    val bar = with(density) { BAR.roundToPx() }
    // 나눈 화면에서는 [stageRoom]이 이미 비킴
    val status = if (isSplit()) 0 else WindowInsets.statusBarsIgnoringVisibility.getTop(density)
    return BarRoom(maxOf(bar + cutout.getTop(density), status), bar + cutout.getRight(density, LocalLayoutDirection.current), status)
}

/** 막대를 위에 둔 창에서 남는 자리의 비율. 쪽이 없는 문서는 이 비율로 녹화함 */
@Composable
internal fun roomRatio(): Float {
    val window = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val taken = stageInsets()
    val width = window.width - taken.getLeft(density, direction) - taken.getRight(density, direction)
    val height = window.height - taken.getTop(density) - taken.getBottom(density) - barRoom().above
    return width.toFloat() / height.coerceAtLeast(1)
}

@Composable
private fun Modifier.stageRoom(): Modifier = windowInsetsPadding(stageInsets())

/**
 * 녹화하는 동안 비워 둘 시스템 막대 자리. 탐색 막대(홈 막대)는 숨겼어도 늘 비킴. 알림 창을 내리면 앱에 알려지기 전에 먼저 그려져,
 * 문서와 겹치면 영상에 들어감. 나눈 화면에서는 상태 표시줄도 숨길 수 없어 함께 비킴
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun stageInsets(): WindowInsets {
    val navigation = WindowInsets.navigationBarsIgnoringVisibility
    return if (isSplit()) navigation.union(WindowInsets.systemBars) else navigation
}

@Composable
private fun isSplit() = LocalActivity.current?.isInMultiWindowMode == true

private val BAR = 64.dp
