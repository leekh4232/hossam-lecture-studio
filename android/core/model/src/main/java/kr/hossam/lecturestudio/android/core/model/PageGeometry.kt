package kr.hossam.lecturestudio.android.core.model

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** 실수 px 사각형 */
@Serializable
data class FloatRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width get() = right - left
    val height get() = bottom - top
}

/** 쪽 안의 한 점. [x]·[y]는 쪽 좌표(pt, 왼쪽 위 원점) */
data class PagePoint(
    val page: Int,
    val x: Float,
    val y: Float,
)

/** 읽던 자리. [offsetInPage]는 화면 위끝이 걸린 곳의 쪽 높이 대비 비율, [zoom]은 폭 맞춤 대비 배율 */
data class PagePosition(
    val page: Int,
    val offsetInPage: Float,
    val zoom: Float,
)

/** 쪽 보기 방식(S12). 이름은 설정에 저장되므로 바꾸지 않음 */
enum class PageLayout {
    /** 가로로 밀어 한 쪽씩 */
    SINGLE,

    /** 세로로 밀어 한 쪽씩 */
    SINGLE_VERTICAL,
    CONTINUOUS,
    TWO,
    ;

    val isSingle get() = this == SINGLE || this == SINGLE_VERTICAL
}

/**
 * 판 상태. [zoom]은 폭 맞춤일 때 1, [scroll]은 화면 위끝의 문서 세로 위치(px, 확대 반영),
 * [panX]는 화면 왼끝의 문서 가로 위치(px, 확대 반영). [page]는 [PageLayout.isSingle]에서 보는 쪽이고 다른 방식에서는 쓰지 않음
 */
data class CanvasView(
    val zoom: Float,
    val scroll: Float,
    val panX: Float,
    val page: Int = 0,
)

/**
 * 문서 위에 겹쳐 뜬 도구가 가리는 곳(화면 px). 문서의 끝을 이만큼 더 밀 수 있어 도구 밖으로 꺼내 볼 수 있음.
 * 위는 왼쪽 [topLeft]와 오른쪽 [topRight] 폭만 가림. 아래는 왼쪽에서 [bottomClear]를 뺀 나머지를 가림
 */
data class PageRoom(
    val top: Float = 0f,
    val topLeft: Float = 0f,
    val topRight: Float = 0f,
    val bottom: Float = 0f,
    val bottomClear: Float = 0f,
    /** [bottom] 가운데 도구가 물러나도 남는 높이. 쪽 맞춤은 이만큼만 비움 */
    val peek: Float = 0f,
    /** 도구에 따라 나왔다 들어가는 위 띠의 아래끝. 더 밀 수 있게만 하고, 띠가 나올 때마다 쪽이 움직이지 않게 자리를 잡는 데는 쓰지 않음 */
    val strip: Float = 0f,
    /** 옆에 세로로 붙은 도구의 폭 */
    val left: Float = 0f,
    val right: Float = 0f,
)

/** 타일 하나. [clip]은 배율 [level]로 그린 쪽 그림 안의 px 사각형 */
data class TileSpec(
    val page: Int,
    val level: Float,
    val column: Int,
    val row: Int,
    val clip: IntRect,
)

/**
 * 쪽 자리와 좌표 바꾸기(ARCHITECTURE 「쪽 판」 「좌표」). 판서·고르기·찾기 칠이 모두 이것을 씀.
 * 모든 쪽을 같은 배율로 놓고 가장 넓은 쪽을 화면 폭에 맞춤. 좁은 쪽은 가운데에 둠.
 * 두 쪽 보기는 두 쪽이 한 줄이고 가운데 틈에 붙임. 한 쪽 보기는 연속 보기와 같은 자리에 두고 [CanvasView.page] 하나만 보임.
 * 「문서 px」는 확대 1배에서의 px이고 쪽 사이 [gap]과 문서 위아래 [margin]도 확대에 따라 늘어남
 */
class PageGeometry(
    private val sizes: List<PageSize>,
    val viewportWidth: Float,
    val viewportHeight: Float,
    private val gap: Float,
    val layout: PageLayout = PageLayout.CONTINUOUS,
    private val margin: Float = 0f,
    val room: PageRoom = PageRoom(),
) {
    val pageCount get() = sizes.size

    /** 한 줄에 놓는 쪽 수 */
    val perRow = if (layout == PageLayout.TWO) 2 else 1

    private val widest = sizes.maxOf { it.width }

    /** 폭 맞춤일 때 1pt가 몇 px인지 */
    val fitScale: Float = (viewportWidth - gap * (perRow - 1)) / (widest * perRow)

    // 쪽 i 위끝의 문서 px(확대 1배). 한 줄의 쪽은 값이 같음. 맨 뒤는 다음 줄이 올 자리
    private val tops =
        FloatArray(sizes.size + 1).also { tops ->
            var top = margin
            for (first in sizes.indices step perRow) {
                for (page in rowOf(first)) tops[page] = top
                top += rowHeight(first) + gap
            }
            tops[sizes.size] = top
        }

    /** 확대 1배 문서 전체 높이 */
    val documentHeight: Float = tops[sizes.size] - gap + margin

    /** [page]와 같은 줄의 쪽 */
    private fun rowOf(page: Int): IntRange {
        val first = page - page % perRow
        return first..minOf(first + perRow, sizes.size) - 1
    }

    private fun rowHeight(page: Int) = rowOf(page).maxOf { sizes[it].height } * fitScale

    fun pageSize(page: Int) = sizes[page]

    /** 확대 1배에서 가로로 미는 폭. 한 쪽 보기는 가장 넓은 쪽이 아니라 보는 쪽의 폭이라, 쪽마다 폭이 다른 문서의 좁은 쪽도 가운데에 옴 */
    private fun contentWidth(page: Int) = if (layout.isSingle) pageBounds(page).width else viewportWidth

    /** 확대가 [zoom]일 때 위 도구가 [page]를 가리는 높이. 도구 사이로 비켜 있으면 0 */
    private fun coveredTop(
        page: Int,
        zoom: Float,
    ): Float {
        val beside = (viewportWidth - contentWidth(page) * zoom) / 2
        return if (beside < room.topLeft || beside < room.topRight) room.top else 0f
    }

    /** 옆 도구 [side]가 화면에서 폭이 [width]인 쪽을 가리는 폭. 쪽 옆 여백에만 있으면 0 */
    private fun coveredSide(
        width: Float,
        side: Float,
    ): Float = if (viewportWidth - width < side * 2) side else 0f

    /** 문서를 아래로 끌어 내릴 수 있는 만큼 */
    private fun reachTop(
        page: Int,
        zoom: Float,
    ): Float = maxOf(coveredTop(page, zoom), room.strip)

    private fun coveredBottom(
        page: Int,
        zoom: Float,
    ): Float = if ((viewportWidth + contentWidth(page) * zoom) / 2 > room.bottomClear) room.bottom else 0f

    /** 확대 1배 문서 px로 쪽 사각형 */
    fun pageBounds(page: Int): FloatRect {
        val width = sizes[page].width * fitScale
        val middle = viewportWidth / 2
        val left =
            when {
                perRow == 1 -> middle - width / 2
                page % 2 == 0 -> middle - gap / 2 - width
                else -> middle + gap / 2
            }
        return FloatRect(left, tops[page], left + width, tops[page] + sizes[page].height * fitScale)
    }

    /** 화면 px로 쪽 사각형 */
    fun pageOnScreen(
        page: Int,
        view: CanvasView,
    ): FloatRect {
        val b = pageBounds(page)
        return FloatRect(
            b.left * view.zoom - view.panX,
            b.top * view.zoom - view.scroll,
            b.right * view.zoom - view.panX,
            b.bottom * view.zoom - view.scroll,
        )
    }

    /** 문서 세로 위치 [y](확대 1배)가 걸린 쪽. 두 쪽 보기에서는 그 줄의 왼쪽 쪽. 쪽 사이 틈은 위쪽 쪽으로 침 */
    fun pageAt(y: Float): Int {
        var low = 0
        var high = sizes.size - 1
        while (low < high) {
            val mid = (low + high + 1) / 2
            if (tops[mid] <= y) low = mid else high = mid - 1
        }
        return rowOf(low).first
    }

    private fun pageAt(
        y: Float,
        view: CanvasView,
    ) = if (layout.isSingle) view.page else pageAt(y)

    /** 화면에 조금이라도 보이는 쪽 */
    fun visiblePages(view: CanvasView): IntRange {
        val first = pageAt(view.scroll / view.zoom, view)
        var last = pageAt((view.scroll + viewportHeight) / view.zoom, view)
        if (last > first && tops[last] * view.zoom >= view.scroll + viewportHeight) last -= perRow
        return first..rowOf(last).last
    }

    /** 화면의 [area]에 보이는 쪽들. 쪽 밖(틈, 옆 여백)도 보이면 null을 함께 넣음 */
    fun pagesIn(
        area: FloatRect,
        view: CanvasView,
    ): Set<Int?> {
        val seen =
            visiblePages(view).associateWith { pageOnScreen(it, view) }.filterValues {
                it.left < area.right && it.right > area.left && it.top < area.bottom && it.bottom > area.top
            }
        val covered =
            seen.values.any { it.left <= area.left && it.right >= area.right && it.top <= area.top && it.bottom >= area.bottom }
        return if (covered) seen.keys else seen.keys + null
    }

    /** 화면 점을 쪽 좌표로. 쪽 밖(틈, 옆 여백)이면 null */
    fun screenToPage(
        x: Float,
        y: Float,
        view: CanvasView,
    ): PagePoint? {
        val scale = pxPerPt(view)
        for (page in rowOf(pageAt((y + view.scroll) / view.zoom, view))) {
            val r = pageOnScreen(page, view)
            if (x in r.left..r.right && y in r.top..r.bottom) return PagePoint(page, (x - r.left) / scale, (y - r.top) / scale)
        }
        return null
    }

    /** 화면 점을 쪽 [page]의 좌표로. 쪽 밖이면 쪽 가장자리에 붙임(쪽 경계를 넘는 펜 선) */
    fun screenOntoPage(
        page: Int,
        x: Float,
        y: Float,
        view: CanvasView,
    ): Pt {
        val r = pageOnScreen(page, view)
        val scale = pxPerPt(view)
        return Pt(
            ((x - r.left) / scale).coerceIn(0f, sizes[page].width),
            ((y - r.top) / scale).coerceIn(0f, sizes[page].height),
        )
    }

    /** 지금 확대에서 1pt가 화면 몇 px인지 */
    fun pxPerPt(view: CanvasView): Float = fitScale * view.zoom

    /** 쪽 좌표를 화면 점으로. 결과는 (x, y) */
    fun pageToScreen(
        point: PagePoint,
        view: CanvasView,
    ): Pair<Float, Float> {
        val r = pageOnScreen(point.page, view)
        val pxPerPt = fitScale * view.zoom
        return (r.left + point.x * pxPerPt) to (r.top + point.y * pxPerPt)
    }

    /** 확대 범위 안으로, 스크롤은 문서 끝(한 쪽 보기는 그 쪽의 끝)이 겹쳐 뜬 도구 밖으로 나오는 데까지로 맞춤. 화면보다 작으면 가운데 둠 */
    fun clamp(view: CanvasView): CanvasView {
        val zoom = view.zoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
        val single = layout.isSingle
        val start = if (single) (tops[view.page] - margin) * zoom else 0f
        val height = if (single) rowHeight(view.page) + margin * 2 else documentHeight
        val width = contentWidth(view.page)
        val left = (viewportWidth - width) / 2 * zoom
        return view.copy(
            zoom = zoom,
            scroll =
                start +
                    clampAxis(
                        view.scroll - start,
                        height * zoom,
                        viewportHeight,
                        reachTop(view.page, zoom),
                        coveredBottom(view.page, zoom),
                    ),
            panX =
                left +
                    clampAxis(
                        view.panX - left,
                        width * zoom,
                        viewportWidth,
                        coveredSide(width * zoom, room.left),
                        coveredSide(width * zoom, room.right),
                    ),
        )
    }

    /** [page]가 든 줄을 위아래 [margin]까지 화면에 다 넣는 확대(쪽 맞춤). 물러나는 도구([PageRoom.peek]를 뺀 것)가 가리는 것은 셈하지 않음 */
    fun pageFitZoom(page: Int): Float {
        val width = rowOf(page).sumOf { sizes[it].width.toDouble() }.toFloat() * fitScale + gap * (perRow - 1)
        val fit = { height: Float -> minOf(height / (rowHeight(page) + margin * 2), viewportWidth / width) }
        val whole = fit(viewportHeight - room.peek)
        return if (coveredTop(page, whole) == 0f) whole else fit(viewportHeight - room.peek - room.top)
    }

    /** [other]와 화면과 쪽의 자리가 같고 늘 가리는 도구도 같은지. 그러면 보던 화면을 그대로 둘 수 있음 */
    fun isPlacedLike(other: PageGeometry) =
        viewportWidth == other.viewportWidth &&
            viewportHeight == other.viewportHeight &&
            layout == other.layout &&
            margin == other.margin &&
            tops.contentEquals(other.tops) &&
            room.top == other.room.top &&
            room.topLeft == other.room.topLeft &&
            room.topRight == other.room.topRight &&
            room.peek == other.room.peek

    /** 1pt가 [pxPerPt]일 때 가장 넓은 쪽이 화면 폭보다 넓은지. 반올림 오차는 넘김 */
    fun isWide(pxPerPt: Float) = widest * pxPerPt > viewportWidth + 0.5f

    /** [page]의 [area](쪽 좌표)가 보이게 함. 이미 보이면 그대로 두고, 아니면 화면 가운데로 옮김 */
    fun viewShowing(
        page: Int,
        area: FloatRect,
        view: CanvasView,
    ): CanvasView {
        val from = if (layout.isSingle && page != view.page) viewAt(PagePosition(page, 0f, view.zoom), view.panX) else view
        val origin = pageOnScreen(page, from)
        val scale = pxPerPt(from)
        val top = origin.top + area.top * scale
        val bottom = origin.top + area.bottom * scale
        val left = origin.left + area.left * scale
        val right = origin.left + area.right * scale
        val start = reachTop(page, from.zoom)
        val end = viewportHeight - coveredBottom(page, from.zoom)
        val down = if (top < start || bottom > end) (top + bottom - start - end) / 2 else 0f
        val across = if (left < 0 || right > viewportWidth) (left + right - viewportWidth) / 2 else 0f
        return clamp(from.copy(scroll = from.scroll + down, panX = from.panX + across))
    }

    /**
     * 한 쪽 보기에서 [view]를 손가락으로 ([dx], [dy])만큼 밀면 쪽이 밀리는지. 넘기는 방향이 아니거나([bothWays]면 두 방향 모두 넘김)
     * 그쪽으로 아직 볼 것이 남았으면 거짓. 갈 쪽이 없어도 참
     */
    fun swipesPage(
        view: CanvasView,
        dx: Float,
        dy: Float,
        bothWays: Boolean = false,
    ): Boolean {
        val sideways = abs(dx) > abs(dy)
        if (!layout.isSingle || !bothWays && sideways != (layout == PageLayout.SINGLE)) return false
        val step = swipeStep(dx, dy)
        val further = clamp(if (sideways) view.copy(panX = view.panX + step * 2) else view.copy(scroll = view.scroll + step * 2))
        return abs(further.panX - view.panX) <= 0.5f && abs(further.scroll - view.scroll) <= 0.5f
    }

    /** [swipesPage]일 때 갈 쪽. 쪽이 밀리지 않거나 갈 쪽이 없으면 null */
    fun pageAfterSwipe(
        view: CanvasView,
        dx: Float,
        dy: Float,
        bothWays: Boolean = false,
    ): Int? = (view.page + swipeStep(dx, dy)).takeIf { it in sizes.indices && swipesPage(view, dx, dy, bothWays) }

    private fun swipeStep(
        dx: Float,
        dy: Float,
    ) = if ((if (abs(dx) > abs(dy)) dx else dy) < 0) 1 else -1

    /** 한 쪽 보기에서 쪽을 넘길 때 앞 쪽과 다음 쪽이 떨어진 거리(px) */
    fun turnDistance(sideways: Boolean) = (if (sideways) viewportWidth else viewportHeight) + gap

    /** 화면 점 ([focusX], [focusY])이 같은 문서 자리에 남도록 확대를 [zoom]으로 바꿈 */
    fun zoomAround(
        view: CanvasView,
        zoom: Float,
        focusX: Float,
        focusY: Float,
    ): CanvasView {
        val z = zoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
        val docX = (view.panX + focusX) / view.zoom
        val docY = (view.scroll + focusY) / view.zoom
        return clamp(view.copy(zoom = z, scroll = docY * z - focusY, panX = docX * z - focusX))
    }

    /**
     * 화면 위끝(위 도구가 가리면 그 아래)이 걸린 쪽과 그 쪽 안 비율. 화면 크기나 쪽 크기가 바뀌어도 같은 자리로 돌아가려고 씀.
     * 쪽 위의 [margin]만큼은 그 쪽으로 침. [viewAt]이 쪽 위끝을 보일 때 그만큼 띄우기 때문임
     */
    fun position(view: CanvasView): PagePosition {
        val y = (view.scroll + coveredTop(view.page, view.zoom)) / view.zoom
        val page = pageAt(y + margin + ROUNDING, view)
        val height = sizes[page].height * fitScale
        return PagePosition(page, ((y - tops[page]) / height).coerceIn(0f, 1f), view.zoom)
    }

    /** [position]의 반대. 쪽 위끝이면 [margin]만큼 띄움. 가로 위치는 [panX]를 그대로 두고 맞춤 */
    fun viewAt(
        position: PagePosition,
        panX: Float = 0f,
    ): CanvasView {
        val page = position.page.coerceIn(0, sizes.size - 1)
        val down = if (position.offsetInPage == 0f) -margin else position.offsetInPage * sizes[page].height * fitScale
        return clamp(CanvasView(position.zoom, (tops[page] + down) * position.zoom - coveredTop(page, position.zoom), panX, page))
    }

    /** 쪽 [page]를 배율 [level]로 그릴 때 화면에 보이는 타일. 타일은 [TILE_SIZE] px 격자 */
    fun visibleTiles(
        page: Int,
        view: CanvasView,
        level: Float,
    ): List<TileSpec> {
        val r = pageOnScreen(page, view)
        // 화면 px를 쪽 그림 px로: 그림은 1pt = fitScale × level px, 화면은 fitScale × zoom px
        val toImage = level / view.zoom
        val (imageWidth, imageHeight) = imageSize(page, level)
        val left = (-r.left).coerceAtLeast(0f) * toImage
        val top = (-r.top).coerceAtLeast(0f) * toImage
        val right = ((viewportWidth - r.left) * toImage).coerceAtMost(imageWidth.toFloat())
        val bottom = ((viewportHeight - r.top) * toImage).coerceAtMost(imageHeight.toFloat())
        if (right <= left || bottom <= top) return emptyList()
        val tiles = mutableListOf<TileSpec>()
        for (row in floor(top / TILE_SIZE).toInt() until ceil(bottom / TILE_SIZE).toInt()) {
            for (column in floor(left / TILE_SIZE).toInt() until ceil(right / TILE_SIZE).toInt()) {
                tiles += TileSpec(page, level, column, row, tileClip(page, level, column, row))
            }
        }
        return tiles
    }

    /** 타일 하나가 쪽 그림에서 차지하는 px 사각형. 오른쪽·아래 끝 타일은 그림 크기에서 잘림 */
    fun tileClip(
        page: Int,
        level: Float,
        column: Int,
        row: Int,
    ): IntRect {
        val (imageWidth, imageHeight) = imageSize(page, level)
        return IntRect(
            column * TILE_SIZE,
            row * TILE_SIZE,
            minOf((column + 1) * TILE_SIZE, imageWidth),
            minOf((row + 1) * TILE_SIZE, imageHeight),
        )
    }

    /** 쪽 [page]를 배율 [level](폭 맞춤 대비)로 그린 그림의 px 크기 */
    fun imageSize(
        page: Int,
        level: Float,
    ): Pair<Int, Int> {
        val scale = fitScale * level
        return ceil(sizes[page].width * scale).toInt() to ceil(sizes[page].height * scale).toInt()
    }

    companion object {
        /** 가로 화면에서 세로로 긴 쪽 하나를 다 넣을 수 있는 배율 */
        const val MIN_ZOOM = 0.25f
        const val MAX_ZOOM = 8f

        /** 이 배율을 넘으면 바탕 그림 위에 타일을 그림 */
        const val TILE_THRESHOLD = 1.25f
        const val TILE_SIZE = 512

        /**
         * 타일 배율을 √2 단계(1, 1.41, 2, 2.83, 4, 5.66, 8)로 끊음. [zoom] 이상인 가장 가까운 단계.
         * 단계 값에 아주 가까우면(반올림 오차) 그 단계로 침
         */
        fun tileLevel(zoom: Float): Float {
            if (zoom <= 1f) return 1f
            val steps = ln(zoom.toDouble()) / ln(SQRT2)
            val near = steps.roundToInt()
            val step = if (abs(steps - near) < 1e-3) near else ceil(steps).toInt()
            return SQRT2.pow(step).toFloat().coerceAtMost(MAX_ZOOM)
        }

        private val SQRT2 = sqrt(2.0)

        /** 스크롤 값을 되돌릴 때 생기는 반올림 오차(px) */
        private const val ROUNDING = 0.5f

        private fun clampAxis(
            value: Float,
            content: Float,
            viewport: Float,
            before: Float = 0f,
            after: Float = 0f,
        ): Float {
            val last = content - viewport + after
            return if (last <= -before) (last - before) / 2 else value.coerceIn(-before, last)
        }
    }
}
