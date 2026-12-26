package kr.hossam.lecturestudio.android.feature.document.reader

import android.animation.ValueAnimator
import android.content.ComponentCallbacks2
import android.content.res.Configuration
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.DecayAnimationSpec
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kr.hossam.lecturestudio.android.core.model.CanvasView
import kr.hossam.lecturestudio.android.core.model.FloatRect
import kr.hossam.lecturestudio.android.core.model.PageGeometry
import kr.hossam.lecturestudio.android.core.model.PageLayout
import kr.hossam.lecturestudio.android.core.model.PagePosition
import kr.hossam.lecturestudio.android.core.model.PageRoom
import kr.hossam.lecturestudio.android.core.model.ReadTheme
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.engine.api.OpenDocument
import kotlin.math.abs
import kotlin.math.roundToInt

/** 화면 크기가 바뀌어도 다시 맞추는 확대. 폭 맞춤은 확대 값이 1이라 따로 두지 않음 */
internal enum class KeptZoom {
    /** 쪽 맞춤 */
    PAGE,

    /** 100% */
    ACTUAL,
}

/** 보기 방식 하나. [zoom]은 [kept]가 없을 때의 확대 */
private class ViewChoice(
    val layout: PageLayout,
    val kept: KeptZoom?,
    val zoom: Float?,
)

/** 쪽 판 상태(ARCHITECTURE 「쪽 판」). [readingPosition]은 읽던 자리이고, 처음 여는 문서면 null */
@Stable
class PageCanvasState(
    readingPosition: PagePosition? = null,
    firstLayout: PageLayout = PageLayout.SINGLE,
) {
    private val initial = readingPosition ?: PagePosition(0, 0f, 1f)

    // 넓은 문서인지 보고 보기 방식을 정해도 되는지. 처음 여는 문서에서 쪽 크기를 다 읽거나 사용자가 움직일 때까지만 참
    private var choosesView = readingPosition == null

    var layout by mutableStateOf(firstLayout)
        private set

    // 한 쪽 보기는 쪽을 화면에 맞춤. 더 크게 확대해 읽던 문서만 그 확대를 이어 씀
    internal var kept: KeptZoom? by mutableStateOf(if (firstLayout.isSingle && initial.zoom <= 1f) KeptZoom.PAGE else null)
        private set

    /** 참을 주는 동안은 화면 크기가 바뀌어도 [kept]로 다시 맞추지 않음. 화면 자판이 올라올 때 쪽이 작아지지 않게 함 */
    internal var holdsZoom: () -> Boolean = { false }

    /** 참을 주는 동안은 쪽을 다시 놓지 않음. 자판이 닫혀 화면이 커져도 긋는 선이 펜 끝에서 어긋나지 않게 함 */
    internal var holdsLayout: () -> Boolean = { false }

    /** 발표 모드(S30). 한 쪽씩 여백 없이 화면에 다 넣고, 쪽마다 크기가 달라도 다시 맞춤 */
    internal val presenting get() = before != null

    // 발표 모드를 끝내면 돌아갈 보기 방식
    private var before by mutableStateOf<ViewChoice?>(null)

    // 다음에 자리를 다시 잡을 때 쓸 확대
    private var nextZoom: Float? = null

    internal var geometry: PageGeometry? by mutableStateOf(null)
        private set

    /** 쪽 판 위에 겹쳐 뜬 도구가 가리는 곳. 도구를 놓는 쪽이 알려 줌 */
    internal var room by mutableStateOf(PageRoom())

    // 쪽을 넘기는 동안 밀린 것을 뺀 자리
    private var resting by mutableStateOf(CanvasView(initial.zoom, 0f, 0f))
    private var slide by mutableStateOf<Slide?>(null)

    /** 손가락을 떼어 제자리로 가는 중이면 그 움직임. 쪽 판이 받아 [glide]를 부름 */
    internal var gliding by mutableStateOf<Glide?>(null)
        private set

    /** 지금 쪽이 화면에 놓인 자리. 쪽을 넘기는 동안에는 밀린 만큼 [PageGeometry.clamp] 밖에 있음 */
    internal val view: CanvasView get() = slide?.let { resting.slidBy(it.offset, it.sideways) } ?: resting

    /** 화면에 놓인 쪽들의 자리. 쪽을 넘기는 동안에는 [view] 뒤에 옆 쪽의 자리가 더 있음 */
    internal val views: List<CanvasView>
        get() {
            val moving = slide
            val beside = moving?.beside
            val g = geometry
            if (beside == null || g == null) return listOf(view)
            val distance = g.turnDistance(moving.sideways) * (beside.page - resting.page)
            return listOf(view, beside.slidBy(moving.offset + distance, moving.sideways))
        }

    /** [views]의 제자리. 그림은 이 자리에 맞춰 준비해, 쪽이 밀리는 동안 같은 타일을 취소했다 다시 그리지 않게 함 */
    internal val restingViews: List<CanvasView> get() = listOfNotNull(resting, slide?.beside)

    /** 시스템의 「애니메이션 삭제」가 꺼져 있는지 */
    private val animates get() = ValueAnimator.areAnimatorsEnabled()

    // 타일 배율을 정하는 확대. 손가락을 떼거나 움직임이 끝났을 때만 바꿈. 그 사이에는 있는 타일을 늘리거나 줄여 보여 줌
    internal var settledZoom by mutableFloatStateOf(initial.zoom)
        private set

    /** 지금 읽는 자리. 화면에 그리기 전에는 [initial] */
    val position: PagePosition get() = geometry?.position(resting) ?: initial

    /** 닫은 뒤에도 기억할 자리. 한 쪽 보기에서 화면에 맞춘 배율은 다른 방식에서 너무 작으므로 폭 맞춤으로 둠 */
    internal val lastingPosition get() = position.let { if (layout.isSingle && kept == KeptZoom.PAGE) it.copy(zoom = 1f) else it }

    /** 쪽 그림이 처음 하나라도 끝났으면(그리지 못했어도) 참. 큰 파일 여는 중(S26)을 이때 걷어 냄 */
    var drawn by mutableStateOf(false)
        internal set

    /** 지금 쪽(화면 위끝이 걸린 쪽). 쪽이 바뀔 때만 읽는 쪽을 다시 그림 */
    val page: Int by derivedStateOf { position.page }

    /** 지금 확대에서 1pt가 화면 몇 px인지. 화면에 그리기 전에는 1 */
    internal val pxPerPt: Float get() = geometry?.pxPerPt(view) ?: 1f

    /** 쪽 그림. 화면에 있는 동안만 있음 */
    internal var images: PageImages? = null

    /** 그림을 담아 둔 쪽 */
    internal val drawnPages: Set<Int> get() = images?.pages.orEmpty()

    /** 내용이 바뀐 [page]를 다시 그리고, 새 그림이 화면에 나올 때 돌아옴 */
    internal suspend fun redraw(page: Int) {
        images?.redraw(page)
    }

    /** 저장한 뒤 다시 연 문서에서도 [previous]의 보기 방식을 이어 씀 */
    internal fun continueFrom(previous: PageCanvasState) {
        layout = previous.layout
        kept = previous.kept
        before = previous.before
        choosesView = false
    }

    /** 읽던 자리를 지키고 보기 방식을 바꿈. 한 쪽 보기로 오면 쪽을 화면에 맞추고, 나가면 폭에 맞춤 */
    internal fun show(next: PageLayout) {
        choosesView = false
        if (next.isSingle != layout.isSingle) {
            kept = if (next.isSingle) KeptZoom.PAGE else null
            nextZoom = 1f
        }
        layout = next
    }

    /** 보던 쪽을 지키고 발표 모드를 켜거나 끔 */
    internal fun present(on: Boolean) {
        if (on == presenting) return
        choosesView = false
        val next = before ?: ViewChoice(PageLayout.SINGLE, KeptZoom.PAGE, zoom = null)
        before = if (on) ViewChoice(layout, kept, position.zoom) else null
        layout = next.layout
        kept = next.kept
        nextZoom = next.zoom
    }

    /** [page]로 넘긴 뒤의 확대 */
    private fun zoomOn(
        g: PageGeometry,
        page: Int,
    ) = if (layout.isSingle && kept == KeptZoom.PAGE && page != resting.page) g.pageFitZoom(page) else resting.zoom

    internal fun fitWidth() {
        val g = geometry ?: return
        kept = null
        move(g.viewAt(position.copy(zoom = 1f)))
    }

    /** 지금 쪽(두 쪽 보기는 지금 줄)을 화면에 다 넣음 */
    internal fun fitPage() {
        val g = geometry ?: return
        kept = KeptZoom.PAGE
        move(g.viewAt(PagePosition(page, 0f, g.pageFitZoom(page))))
    }

    /** [page]의 위끝에서 [y]pt 내려간 곳으로 감. 확대와 가로 위치는 그대로 둠. 화면에 그리기 전이면 아무 일도 하지 않음 */
    fun jumpTo(
        page: Int,
        y: Float = 0f,
    ) {
        val g = geometry ?: return
        val offset = (y / g.pageSize(page).height).coerceIn(0f, 1f)
        move(g.viewAt(PagePosition(page, offset, zoomOn(g, page)), resting.panX))
    }

    /** 앞이나 뒤로 한 쪽(두 쪽 보기는 한 줄) 넘김. 한 쪽 보기는 [slides]면 밀려 넘어감 */
    internal fun turn(
        forward: Boolean,
        slides: Boolean = true,
    ) {
        val g = geometry ?: return
        val from = resting
        val step = if (forward) g.perRow else -g.perRow
        jumpTo((page + step).coerceIn(0, g.pageCount - 1))
        if (slides && layout.isSingle && resting.page != from.page) slideFrom(from, sideways = layout == PageLayout.SINGLE)
    }

    /** [page]의 [area](쪽 좌표)가 화면에 없으면 보이게 함 */
    internal fun showArea(
        page: Int,
        area: FloatRect,
    ) {
        val g = geometry ?: return
        move(g.viewShowing(page, area, resting.copy(zoom = zoomOn(g, page))))
    }

    /** 한 쪽 보기에서 [from]부터 두 손가락으로 [pan]만큼 밀었으면 쪽을 넘김 */
    internal fun turnBySwipe(
        from: CanvasView,
        pan: Offset,
    ) {
        val g = geometry ?: return
        val next = g.pageAfterSwipe(from, pan.x, pan.y, bothWays = presenting) ?: return
        turnTo(g, next, sideways = abs(pan.x) > abs(pan.y))
    }

    private fun turnTo(
        g: PageGeometry,
        next: Int,
        sideways: Boolean,
        dragged: Float = 0f,
        velocity: Float = 0f,
    ) {
        val from = resting
        move(arrival(g, next, sideways))
        slideFrom(from, sideways, dragged, velocity)
    }

    /** 밀어서 [next]로 넘긴 뒤의 자리. 확대해 보고 있으면 이어 보이게, 들어온 쪽 끝부터 보임 */
    private fun arrival(
        g: PageGeometry,
        next: Int,
        sideways: Boolean,
    ): CanvasView {
        val forward = next > resting.page
        val panX =
            when {
                !sideways -> resting.panX
                forward -> 0f
                else -> Float.MAX_VALUE
            }
        return g.viewAt(PagePosition(next, if (sideways || forward) 0f else 1f, zoomOn(g, next)), panX)
    }

    private fun move(next: CanvasView) {
        choosesView = false
        stopSliding()
        resting = next
        settle()
    }

    // ---------- 쪽 넘기는 움직임 ----------

    /** 쪽을 넘기는 움직임을 멈추고 지금 쪽을 제자리에 둠 */
    internal fun stopSliding() {
        slide = null
        gliding = null
    }

    /** 손가락을 [pan]만큼 밀기 시작함. 쪽 안을 움직이는 것이면 null */
    internal fun startSwipe(pan: Offset): PageSwipe? {
        val g = geometry ?: return null
        if (!g.swipesPage(resting, pan.x, pan.y, bothWays = presenting)) return null
        choosesView = false
        stopSliding()
        return PageSwipe(sideways = abs(pan.x) > abs(pan.y))
    }

    /** 쪽이 손가락을 따라가고 옆 쪽이 이어 들어옴. 갈 쪽이 없으면 조금만 밀림. 되돌아와 쪽 안을 움직일 차례면 거짓 */
    internal fun follow(swipe: PageSwipe): Boolean {
        val g = geometry ?: return false
        if (swipe.drag != 0f && !g.swipesPage(resting, swipe.dx, swipe.dy, bothWays = presenting)) {
            stopSliding()
            return false
        }
        if (!animates) return true
        val next = pageAfter(g, swipe)
        val offset = if (next == null) resisted(swipe.drag, g.turnDistance(swipe.sideways)) else swipe.drag
        slide = Slide(swipe.sideways, offset, beside = next?.let { arrival(g, it, swipe.sideways) })
        return true
    }

    /** 손가락을 [velocity](px/s)로 뗌. 넉넉히 밀었거나 [flick]보다 빨리 튕겼으면 한 쪽 넘기고, 아니면 되돌아옴 */
    internal fun release(
        swipe: PageSwipe,
        velocity: Velocity,
        flick: Float,
    ) {
        val g = geometry ?: return
        val speed = if (swipe.sideways) velocity.x else velocity.y
        val next = if (turnsPage(swipe.drag, speed, g.turnDistance(swipe.sideways), flick)) pageAfter(g, swipe) else null
        if (next == null) slideBack(speed) else turnTo(g, next, swipe.sideways, swipe.drag, speed)
    }

    /** 밀린 쪽이 제자리로 돌아옴 */
    internal fun slideBack(velocity: Float = 0f) {
        if (slide != null) gliding = Glide(velocity)
    }

    /** 밀리는 것을 [follow]가 이미 본 [swipe]로 갈 쪽 */
    private fun pageAfter(
        g: PageGeometry,
        swipe: PageSwipe,
    ) = (resting.page + if (swipe.drag < 0) 1 else -1).takeIf { it in 0 until g.pageCount }

    /** 이미 [resting]으로 옮긴 쪽을, 앞서 보던 [from]에 이어 들어오게 함. [dragged]는 [from]이 벌써 밀린 px */
    private fun slideFrom(
        from: CanvasView,
        sideways: Boolean,
        dragged: Float = 0f,
        velocity: Float = 0f,
    ) {
        val g = geometry ?: return
        if (!animates) return
        slide = Slide(sideways, dragged + g.turnDistance(sideways) * (resting.page - from.page), beside = from)
        gliding = Glide(velocity)
    }

    /** 밀린 쪽을 제자리까지 움직임. 그 사이 [gliding]이 바뀌면 손을 뗌 */
    internal suspend fun glide(motion: Glide) {
        val start = slide ?: return
        val offset = Animatable(start.offset)
        // 제자리를 지나쳐 반대쪽 옆이 비어 보이지 않게 함
        if (start.offset > 0) offset.updateBounds(lowerBound = 0f) else offset.updateBounds(upperBound = 0f)
        offset.animateTo(0f, GLIDE, motion.velocity) {
            if (gliding === motion) slide = Slide(start.sideways, value, start.beside)
        }
        if (gliding === motion) stopSliding()
    }

    /**
     * 화면 크기, 쪽 크기, 보기 방식이 바뀌어도 화면 위끝이 걸린 쪽 안 자리를 지킴. [actualScale]은 100%일 때 1pt의 px.
     * 한 쪽 보기는 넓은 문서도 화면에 맞추고, 그 밖의 방식으로 처음 여는 넓은 문서만 한 쪽씩 100%로 바꿈. [sizesKnown]은 모든 쪽의 크기를 읽었는지
     */
    internal fun relayout(
        next: PageGeometry,
        actualScale: Float,
        sizesKnown: Boolean,
    ) {
        if (choosesView && !layout.isSingle && next.isWide(actualScale)) {
            choosesView = false
            layout = PageLayout.SINGLE
            kept = KeptZoom.ACTUAL
        }
        if (sizesKnown) choosesView = false
        val at = position
        val zoom =
            when (kept.takeUnless { holdsZoom() }) {
                KeptZoom.PAGE -> next.pageFitZoom(at.page)
                KeptZoom.ACTUAL -> actualScale / next.fitScale
                null -> nextZoom ?: at.zoom
            }
        nextZoom = null
        val before = geometry
        val panX = before?.let { resting.panX * next.viewportWidth / it.viewportWidth } ?: 0f
        stopSliding()
        // 도구에 딸린 띠가 나오고 들어가는 것만으로는 보던 자리를 옮기지 않음
        val stays = before != null && zoom == resting.zoom && next.isPlacedLike(before)
        resting = if (stays) next.clamp(resting) else next.viewAt(at.copy(zoom = zoom), panX)
        geometry = next
        settle()
    }

    internal fun transform(
        pan: Offset,
        zoomChange: Float,
        centroid: Offset,
    ) {
        val g = geometry ?: return
        choosesView = false
        if (zoomChange != 1f) kept = null
        val zoomed = g.zoomAround(resting, resting.zoom * zoomChange, centroid.x, centroid.y)
        resting = g.clamp(zoomed.copy(scroll = zoomed.scroll - pan.y, panX = zoomed.panX - pan.x))
    }

    internal fun settle() {
        settledZoom = resting.zoom
    }

    /** 두 손가락을 뗌. 한 쪽 보기에서 쪽 맞춤 가까이 줄였으면 쪽 맞춤으로 돌아가, 다시 밀 때마다 바로 넘어가게 함 */
    internal fun settlePinch() {
        val g = geometry ?: return
        if (layout.isSingle && kept == null && resting.zoom <= g.pageFitZoom(resting.page) * NEAR_FIT) fitPage() else settle()
    }

    internal suspend fun fling(
        velocity: Velocity,
        decay: DecayAnimationSpec<Offset>,
    ) {
        var last = Offset.Zero
        Animatable(Offset.Zero, Offset.VectorConverter).animateDecay(Offset(velocity.x, velocity.y), decay) {
            transform(value - last, 1f, Offset.Zero)
            last = value
        }
    }

    /** 폭 맞춤(한 쪽 보기는 쪽 맞춤)의 2배보다 작으면 누른 자리를 2배로, 2배 이상이면 원래대로 */
    internal suspend fun doubleTap(at: Offset) {
        val g = geometry ?: return
        val start = resting
        choosesView = false
        kept = null
        val base = if (layout.isSingle) g.pageFitZoom(start.page) else 1f
        val enlarges = start.zoom < base * DOUBLE_TAP_ZOOM - 0.01f
        try {
            Animatable(start.zoom).animateTo(if (enlarges) base * DOUBLE_TAP_ZOOM else base) {
                resting = g.zoomAround(start, value, at.x, at.y)
            }
            if (layout.isSingle && !enlarges) kept = KeptZoom.PAGE
        } finally {
            settle()
        }
    }
}

/**
 * 쪽 판: 스크롤과 관성, 두 손가락 확대(0.25배~8배), 두 번 누르기, 바탕 그림과 타일, 캐시 상한.
 * 한 쪽 보기에서는 정한 방향으로 쪽 끝에서 더 밀면 쪽이 손가락을 따라 넘어감([PageSwipe]). 찾은 곳 칠은 SearchHighlights, 판서 층은 InkOverlay가 위에 겹침
 */
@Composable
fun PageCanvas(
    document: OpenDocument,
    modifier: Modifier = Modifier,
    state: PageCanvasState = remember { PageCanvasState() },
    theme: ReadTheme = ReadTheme.LIGHT,
    onTap: (Offset) -> Unit = {},
    onLongPress: (Offset) -> Unit = {},
) {
    val context = LocalContext.current
    val gap = with(LocalDensity.current) { PAGE_GAP.toPx() }
    val actualScale = LocalDensity.current.density * DP_PER_PT
    val known by document.sizesKnown.collectAsState()
    val scope = rememberCoroutineScope()
    val renderer = remember(document) { document.renderer() }
    val images = remember(document) { PageImages(renderer, scope, cacheBytes(context)) }
    val colorsOf = rememberPageColors(theme, document)
    var size by remember { mutableStateOf(IntSize.Zero) }
    val decay = rememberSplineBasedDecay<Offset>()
    val failedText = stringResource(R.string.page_failed)
    // 관성 스크롤이나 두 번 누르기 확대. 새로 손가락을 대면 멈춤
    val motion = remember { MotionHolder() }
    val currentTap by rememberUpdatedState(onTap)
    val currentLongPress by rememberUpdatedState(onLongPress)

    LaunchedEffect(document, size, known, gap, state.layout, state.presenting, state.room) {
        if (size.width == 0 || size.height == 0) return@LaunchedEffect
        snapshotFlow { state.holdsLayout() }.first { !it }
        // 쪽 수가 바뀌었으면 곧 새 상태로 바뀜. 옛 상태를 새 쪽에 맞추면 읽던 자리를 잃음
        val laidOut = state.geometry
        if (laidOut != null && laidOut.pageCount != document.pageCount) return@LaunchedEffect
        val sizes = List(document.pageCount) { document.pageSize(it) }
        val margin = if (state.presenting) 0f else gap
        val next = PageGeometry(sizes, size.width.toFloat(), size.height.toFloat(), gap, state.layout, margin, state.room)
        state.geometry?.let { images.relayout(it, next) }
        state.relayout(next, actualScale, sizesKnown = known == document.pageCount)
    }
    LaunchedEffect(images) {
        snapshotFlow { state.geometry?.let { wantedImages(it, state.restingViews, state.settledZoom) } }
            .collect { it?.let(images::want) }
    }
    LaunchedEffect(state) {
        snapshotFlow { state.gliding }.collectLatest { it?.let { motion -> state.glide(motion) } }
    }
    LaunchedEffect(images) {
        snapshotFlow { images.version }.first { it > 0 }
        state.drawn = true
    }
    LifecycleResumeEffect(images) {
        images.fill()
        onPauseOrDispose {}
    }
    DisposableEffect(images) {
        state.images = images
        val callbacks =
            object : ComponentCallbacks2 {
                override fun onTrimMemory(level: Int) {
                    images.trimMemory(level, state.geometry?.visiblePages(state.view) ?: IntRange.EMPTY, state.position.page)
                }

                override fun onConfigurationChanged(newConfig: Configuration) = Unit

                @Deprecated("onTrimMemory로 받음")
                override fun onLowMemory() = Unit
            }
        context.registerComponentCallbacks(callbacks)
        onDispose {
            if (state.images === images) state.images = null
            context.unregisterComponentCallbacks(callbacks)
            // 화면에 없는 탭이 엔진의 메모리를 들고 있지 않게 함
            renderer.trim(IntRange.EMPTY)
        }
    }

    Box(modifier.clipToBounds()) {
        Canvas(
            Modifier
                .matchParentSize()
                .onSizeChanged { size = it }
                .pointerInput(state) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        motion.job?.cancel()
                        val tracker = VelocityTracker()
                        var moved = false
                        var zoomTotal = 1f
                        var panTotal = Offset.Zero
                        var pinched = false
                        // 쪽을 넘기는 손짓이면 그 손짓. 움직이기 시작할 때 정함
                        var swipe: PageSwipe? = null
                        do {
                            val event = awaitPointerEvent()
                            pinched = pinched || event.changes.size > 1
                            if (event.changes.any { it.isConsumed }) break
                            val zoomChange = event.calculateZoom()
                            val pan = event.calculatePan()
                            panTotal += pan
                            if (!moved) {
                                zoomTotal *= zoomChange
                                val slop = viewConfiguration.touchSlop
                                moved = abs(1 - zoomTotal) * event.calculateCentroidSize(useCurrent = false) > slop ||
                                    panTotal.getDistance() > slop
                                if (moved && !pinched) swipe = state.startSwipe(panTotal)
                            }
                            if (pinched && swipe != null) {
                                state.slideBack()
                                swipe = null
                            }
                            swipe?.let {
                                it.add(pan)
                                if (!state.follow(it)) swipe = null
                            }
                            if (moved) {
                                // 마지막 손가락을 떼는 이벤트에는 눌린 손가락이 없어 가운데가 없음(NaN)
                                val centroid = event.calculateCentroid(useCurrent = false)
                                if (swipe == null && centroid.isSpecified) state.transform(pan, zoomChange, centroid)
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                            event.changes.firstOrNull { it.id == down.id }?.let(tracker::addPointerInputChange)
                        } while (event.changes.any { it.pressed })
                        val swiped = swipe
                        if (swiped != null) {
                            state.release(swiped, tracker.calculateVelocity(), FLICK_SPEED.toPx())
                        } else if (moved) {
                            if (pinched) state.settlePinch() else state.settle()
                            val velocity = tracker.calculateVelocity()
                            motion.job = scope.launch { state.fling(velocity, decay) }
                        }
                    }
                }.pointerInput(state) {
                    detectTapGestures(
                        onDoubleTap = { motion.job = scope.launch { state.doubleTap(it) } },
                        onLongPress = { currentLongPress(it) },
                        onTap = { currentTap(it) },
                    )
                },
        ) {
            images.version
            for (view in state.views) drawPages(state, view, images, colorsOf, failedText)
        }
        PageLabels(state, document.pageCount)
    }
}

/**
 * TalkBack이 읽을 쪽마다의 의미 노드(「12쪽, 전체 248쪽」, ARCHITECTURE 「접근성」). 보이는 쪽에만 두고
 * 쪽 자리는 레이아웃 단계에서 읽어 스크롤할 때마다 다시 짜지 않게 함. 손가락 입력은 받지 않아 쪽 판으로 그대로 감
 */
@Composable
private fun PageLabels(
    state: PageCanvasState,
    pageCount: Int,
) {
    val visible by remember(state) { derivedStateOf { state.geometry?.visiblePages(state.view) ?: IntRange.EMPTY } }
    for (page in visible) {
        key(page) {
            val label = stringResource(R.string.s5_page_label, page + 1, pageCount)
            Box(
                Modifier
                    .layout { measurable, constraints ->
                        // 쪽 판 안에 보이는 부분만. 판보다 크게 재면 Compose가 가운데로 옮겨 자리가 어긋남
                        val r = state.geometry?.pageOnScreen(page, state.view)
                        val left = (r?.left ?: 0f).roundToInt().coerceIn(0, constraints.maxWidth)
                        val top = (r?.top ?: 0f).roundToInt().coerceIn(0, constraints.maxHeight)
                        val right = (r?.right ?: 0f).roundToInt().coerceIn(left, constraints.maxWidth)
                        val bottom = (r?.bottom ?: 0f).roundToInt().coerceIn(top, constraints.maxHeight)
                        val placeable = measurable.measure(Constraints.fixed(right - left, bottom - top))
                        layout(placeable.width, placeable.height) { placeable.place(left, top) }
                    }.semantics { contentDescription = label },
            )
        }
    }
}

private fun DrawScope.drawPages(
    state: PageCanvasState,
    view: CanvasView,
    images: PageImages,
    colorsOf: (Int) -> PageColors,
    failedText: String,
) {
    val g = state.geometry ?: return
    val level = PageGeometry.tileLevel(state.settledZoom)
    val canvas = drawContext.canvas.nativeCanvas
    val visible = g.visiblePages(view)
    // 다른 배율 타일을 먼저 늘리거나 줄여 깔고 지금 배율 타일을 위에 그림
    val tiles =
        images.cache.keys
            .filterIsInstance<RenderKey.Tile>()
            .filter { it.page in visible }
            .sortedBy { it.level == level }
    for (page in visible) {
        val r = g.pageOnScreen(page, view)
        val dst = RectF(r.left, r.top, r.right, r.bottom)
        val base = images.cache[RenderKey.Base(page, 1f)] ?: images.cache[RenderKey.Base(page, 0.5f)]
        when {
            base != null -> canvas.drawBitmap(base, null, dst, colorsOf(page).bitmapPaint)
            images.isFailed(RenderKey.Base(page, baseLevel(g, state.settledZoom))) -> {
                canvas.drawRect(dst, failedPaint)
                // 쪽이 화면보다 길어도 보이는 부분 가운데에 씀
                val middle = (dst.top.coerceAtLeast(0f) + dst.bottom.coerceAtMost(size.height)) / 2
                failedTextPaint.textSize = FAILED_TEXT_SIZE.toPx()
                canvas.drawText(failedText, dst.centerX(), middle, failedTextPaint)
            }
            else -> canvas.drawRect(dst, colorsOf(page).paperPaint)
        }
    }
    for (key in tiles) {
        val bitmap = images.cache[key] ?: continue
        val r = g.pageOnScreen(key.page, view)
        val clip = g.tileClip(key.page, key.level, key.column, key.row)
        val toScreen = view.zoom / key.level
        val dst =
            RectF(
                r.left + clip.left * toScreen,
                r.top + clip.top * toScreen,
                r.left + clip.right * toScreen,
                r.top + clip.bottom * toScreen,
            )
        if (dst.right < 0 || dst.bottom < 0 || dst.left > size.width || dst.top > size.height) continue
        canvas.drawBitmap(bitmap, Rect(0, 0, clip.width, clip.height), dst, colorsOf(key.page).bitmapPaint)
    }
}

private class MotionHolder {
    var job: Job? = null
}

private val PAGE_GAP = 12.dp
private const val DOUBLE_TAP_ZOOM = 2f

/** 100%에서 1pt의 dp. PC판의 100%(1인치에 96 CSS px)와 같고, 안드로이드의 1dp를 1 CSS px로 침 */
private const val DP_PER_PT = 96f / 72f

/** 한 쪽 보기에서 두 손가락으로 이만큼 밀면 쪽을 넘김 */
internal val SWIPE_DISTANCE = 48.dp

/** 쪽 맞춤의 이 배 안쪽은 쪽 맞춤으로 침 */
private const val NEAR_FIT = 1.05f

// 그리지 못한 쪽은 회색 종이(ARCHITECTURE 「오류 처리」)
private val failedPaint = Paint().apply { color = android.graphics.Color.LTGRAY }
private val failedTextPaint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.DKGRAY
        textAlign = Paint.Align.CENTER
    }
private val FAILED_TEXT_SIZE = 16.sp
