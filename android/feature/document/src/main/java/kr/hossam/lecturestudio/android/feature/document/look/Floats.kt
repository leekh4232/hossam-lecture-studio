package kr.hossam.lecturestudio.android.feature.document.look

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kr.hossam.lecturestudio.android.core.model.PageRoom

/** 문서 위에 겹쳐 뜬 것의 자리 */
internal enum class Spot {
    TOP_LEFT,
    TOP_RIGHT,

    /** 가장자리에 붙은 도구 막대 */
    TOP,
    BOTTOM,
    LEFT,
    RIGHT,

    /** 위에서 내려온 방식 띠 */
    TOP_STRIP,

    BOTTOM_STRIP,

    /** 오른쪽 아래 쪽 번호 칩 */
    CORNER,
}

/** 문서 위에 겹쳐 뜬 도구들이 가리는 곳. 도구가 놓일 때마다 스스로 자리를 알리고([takes]), 쪽 판과 알림이 [room]을 보고 비킴 */
@Stable
internal class Floats {
    private val spots = mutableStateMapOf<Spot, Rect>()
    private var size by mutableStateOf(IntSize.Zero)
    private var self: LayoutCoordinates? = null

    /** 도구 막대를 옮기는 손 */
    val drag = BarDrag()

    /** 위아래에 붙은 도구가 물러난 뒤에도 남는 높이(px). 물러나지 않는 도구면 null */
    var peek by mutableStateOf<Float?>(null)

    /** 필통을 내려 두었는지 */
    var low by mutableStateOf(false)

    /** 문서가 상태 표시줄 밑까지 올라가 있어, 위에 뜨는 것이 그만큼 내려와야 하는지 */
    var underStatusBar by mutableStateOf(false)

    /** 상태 표시줄 밑에 보이는 문서와 옆 칸이 밝은지. 둘 다 있으면 밝은 곳과 어두운 곳이 섞인 것. 문서가 정하지 않았으면 null */
    var behindStatusBar by mutableStateOf<Set<Boolean>?>(null)

    fun board() = Modifier.onSizeChanged { size = it }.onPlaced { self = it }

    /** [of] 안의 점 [at]을 이 판의 좌표로 */
    fun locate(
        of: LayoutCoordinates?,
        at: Offset,
    ): Offset? = if (of == null) null else self?.localPositionOf(of, at)

    @Composable
    fun takes(spot: Spot): Modifier {
        DisposableEffect(spot) { onDispose { spots -= spot } }
        return Modifier.onPlaced { item -> self?.let { spots[spot] = it.localBoundingBoxOf(item, clipBounds = false) } }
    }

    /** 화면 자판이 올라오면 아래 도구는 그 뒤에 숨음 */
    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    fun room(): PageRoom {
        val keyboard = WindowInsets.isImeVisible
        val left = spots[Spot.TOP_LEFT]
        val right = spots[Spot.TOP_RIGHT]
        val top = spots[Spot.TOP]
        val bottom = listOfNotNull(spots[Spot.BOTTOM], spots[Spot.BOTTOM_STRIP]).minByOrNull { it.top }.takeUnless { keyboard }
        val corner = spots[Spot.CORNER].takeUnless { keyboard }
        val lowest = listOfNotNull(bottom, corner).minOfOrNull { it.top }
        return PageRoom(
            top = maxOf(left?.bottom ?: 0f, right?.bottom ?: 0f, top?.let { peek ?: it.bottom } ?: 0f),
            topLeft = if (top == null) left?.right ?: 0f else size.width.toFloat(),
            topRight = right?.let { size.width - it.left } ?: 0f,
            bottom = lowest?.let { size.height - it } ?: 0f,
            bottomClear = if (bottom == null) corner?.left ?: 0f else 0f,
            peek = if (bottom == null) 0f else peek ?: 0f,
            strip = maxOf(spots[Spot.TOP_STRIP]?.bottom ?: 0f, top?.bottom ?: 0f),
            left = spots[Spot.LEFT]?.right ?: 0f,
            right = spots[Spot.RIGHT]?.let { size.width - it.left } ?: 0f,
        )
    }

    /** 위에 뜨는 것이 비울 상태 표시줄의 높이 */
    @Composable
    fun topInset(): Dp = if (underStatusBar) WindowInsets.statusBars.asPaddingValues().calculateTopPadding() else 0.dp

    /** 아래에 붙은 도구 막대의 높이와 오른쪽에 붙은 것의 폭. 오른쪽 아래 칩이 비킴 */
    @Composable
    fun beside(): Pair<Dp, Dp> =
        with(LocalDensity.current) {
            val up = spots[Spot.BOTTOM]?.let { size.height - it.top } ?: 0f
            val over = spots[Spot.RIGHT]?.let { size.width - it.left } ?: 0f
            up.toDp() to over.toDp()
        }

    /** 아래에 뜬 도구의 높이 */
    @Composable
    fun lift(): Dp = with(LocalDensity.current) { room().bottom.toDp() }
}

/** 아래에 뜨는 것이 비울 탐색 막대(홈 막대)의 높이. 화면 자판이 올라와도 따라 올라가지 않음 */
@Composable
internal fun bottomInset(): Dp = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

/** 겹쳐 뜬 도구가 가리는 만큼 물러남. 물러나는 필통이면 남는 만큼만 */
@Composable
internal fun Modifier.clearOf(
    floats: Floats,
    sidesOnly: Boolean = false,
): Modifier {
    val room = floats.room()
    val density = LocalDensity.current
    val kept = { side: Float -> with(density) { (floats.peek?.let { minOf(it, side) } ?: side).toDp() } }
    if (sidesOnly) return padding(start = kept(room.left), end = kept(room.right))
    return padding(kept(room.left), kept(room.top), kept(room.right), kept(room.bottom))
}

/** 그리는 동안 흐려지고, 그 자리를 눌러도 아래 문서가 받음 */
@Composable
internal fun Modifier.yields(drawing: Boolean): Modifier {
    val alpha by animateFloatAsState(if (drawing) FADED else 1f, tween(FADE_MS))
    return graphicsLayer { this.alpha = alpha }.then(if (drawing) PASS_THROUGH else Modifier)
}

/** 그리기를 마친 뒤에도 잠깐 참. 획과 획 사이마다 도구가 깜박이지 않게 함 */
@Composable
internal fun lingering(drawing: Boolean): Boolean {
    var lingers by remember { mutableStateOf(false) }
    LaunchedEffect(drawing) {
        if (!drawing) delay(LINGER_MS)
        lingers = drawing
    }
    return drawing || lingers
}

// 놓는 자리는 화면 밖으로 옮기고 그림만 제자리에 그림. 그러면 누를 때 이 안의 것이 걸리지 않음
private const val FAR = 20_000
private val PASS_THROUGH =
    Modifier
        .drawWithContent { translate(left = -FAR.toFloat()) { this@drawWithContent.drawContent() } }
        .offset { IntOffset(FAR, 0) }

private const val FADED = 0.12f
private const val FADE_MS = 150
private const val LINGER_MS = 250L
