package kr.hossam.lecturestudio.android.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PageGeometryTest {
    // 세로 쪽, 돌린 쪽(가로로 긴 쪽), 세로 쪽. 가장 넓은 쪽(800pt)이 화면 폭 800px에 맞으므로 1pt = 1px
    private val geometry =
        PageGeometry(
            listOf(PageSize(600f, 800f), PageSize(800f, 600f), PageSize(600f, 800f)),
            viewportWidth = 800f,
            viewportHeight = 1000f,
            gap = 10f,
        )

    private val fit = CanvasView(zoom = 1f, scroll = 0f, panX = 0f)

    @Test
    fun laysPagesOutWithGapsAndCentersNarrowPages() {
        assertEquals(1f, geometry.fitScale)
        assertEquals(FloatRect(100f, 0f, 700f, 800f), geometry.pageBounds(0))
        assertEquals(FloatRect(0f, 810f, 800f, 1410f), geometry.pageBounds(1))
        assertEquals(FloatRect(100f, 1420f, 700f, 2220f), geometry.pageBounds(2))
        assertEquals(2220f, geometry.documentHeight)
    }

    @Test
    fun findsPageAtDocumentY() {
        assertEquals(0, geometry.pageAt(-5f))
        assertEquals(0, geometry.pageAt(805f))
        assertEquals(1, geometry.pageAt(810f))
        assertEquals(2, geometry.pageAt(5000f))
    }

    @Test
    fun convertsScreenToPageAndBack() {
        assertEquals(PagePoint(0, 50f, 100f), geometry.screenToPage(150f, 100f, fit))
        // 쪽 사이 틈과 좁은 쪽 옆 여백은 쪽 밖
        assertNull(geometry.screenToPage(150f, 805f, fit))
        assertNull(geometry.screenToPage(50f, 100f, fit))

        val zoomed = CanvasView(zoom = 2f, scroll = 1700f, panX = 300f)
        val point = geometry.screenToPage(400f, 300f, zoomed)!!
        // 1700px(2배) = 문서 850px = 1쪽 위끝에서 40px
        assertEquals(PagePoint(1, 350f, 190f), point)
        assertEquals(400f to 300f, geometry.pageToScreen(point, zoomed))
    }

    @Test
    fun convertsPointOnRotatedPage() {
        // 돌린 쪽은 엔진이 회전을 반영한 크기(가로 800, 세로 600)를 주므로 오른쪽 아래 끝이 (800, 600)
        val corner = geometry.screenToPage(800f, 1410f, fit)!!
        assertEquals(PagePoint(1, 800f, 600f), corner)
    }

    @Test
    fun listsVisiblePages() {
        assertEquals(0..1, geometry.visiblePages(fit))
        assertEquals(0..2, geometry.visiblePages(fit.copy(scroll = 700f)))
        // 화면 아래끝이 다음 쪽 위끝에 딱 닿으면 그 쪽은 보이지 않음
        assertEquals(0..0, geometry.visiblePages(fit.copy(scroll = -190f)))
    }

    @Test
    fun clampsZoomAndScroll() {
        assertEquals(PageGeometry.MAX_ZOOM, geometry.clamp(fit.copy(zoom = 20f)).zoom)
        assertEquals(PageGeometry.MIN_ZOOM, geometry.clamp(fit.copy(zoom = 0.1f)).zoom)
        assertEquals(0f, geometry.clamp(fit.copy(scroll = -50f)).scroll)
        assertEquals(1220f, geometry.clamp(fit.copy(scroll = 9999f)).scroll)
        // 0.5배면 문서 폭 400px이 화면 800px보다 좁아 가운데 둠
        assertEquals(-200f, geometry.clamp(CanvasView(0.5f, 0f, 123f)).panX)
        assertEquals(800f, geometry.clamp(CanvasView(2f, 0f, 5000f)).panX)
    }

    @Test
    fun zoomKeepsFocusPointInPlace() {
        val before = geometry.screenToPage(400f, 500f, fit)!!
        val zoomed = geometry.zoomAround(fit, 2f, 400f, 500f)
        assertEquals(2f, zoomed.zoom)
        assertEquals(before, geometry.screenToPage(400f, 500f, zoomed))
    }

    @Test
    fun restoresPositionAfterResize() {
        val view = CanvasView(zoom = 1.5f, scroll = 1500f, panX = 0f)
        val position = geometry.position(view)
        assertEquals(1, position.page)
        assertEquals(1.5f, position.zoom)
        // 화면이 작아져도(돌리기) 같은 쪽 같은 비율 자리
        val narrow = PageGeometry(List(3) { geometry.pageSize(it) }, 400f, 400f, 10f)
        val restored = narrow.position(narrow.viewAt(position))
        assertEquals(position.page, restored.page)
        assertEquals(position.offsetInPage, restored.offsetInPage, 1e-4f)
        assertEquals(position.zoom, restored.zoom, 0f)
    }

    @Test
    fun snapsTileLevelUpToSqrt2Steps() {
        assertEquals(1f, PageGeometry.tileLevel(0.7f), 0f)
        assertEquals(1f, PageGeometry.tileLevel(1f), 0f)
        assertEquals(1.4142f, PageGeometry.tileLevel(1.3f), 1e-4f)
        assertEquals(1.4142f, PageGeometry.tileLevel(1.4142135f), 1e-4f)
        assertEquals(2f, PageGeometry.tileLevel(2f), 1e-4f)
        assertEquals(2.8284f, PageGeometry.tileLevel(2.1f), 1e-4f)
        assertEquals(5.6569f, PageGeometry.tileLevel(5f), 1e-4f)
        assertEquals(8f, PageGeometry.tileLevel(7f), 1e-4f)
        assertEquals(8f, PageGeometry.tileLevel(8f), 1e-4f)
    }

    @Test
    fun listsVisibleTilesWithEdgeClips() {
        // 2배: 0쪽 그림은 1200×1600px, 화면 왼쪽 600px만 보임 → 타일 2열 2줄
        val zoomed = CanvasView(zoom = 2f, scroll = 0f, panX = 0f)
        val left = geometry.visibleTiles(0, zoomed, level = 2f)
        assertEquals(listOf(0 to 0, 1 to 0, 0 to 1, 1 to 1), left.map { it.column to it.row })
        assertEquals(IntRect(512, 512, 1024, 1024), left.last().clip)

        // 오른쪽 끝까지 밀면 마지막 열 타일은 그림 폭 1200px에서 잘림
        val right = geometry.visibleTiles(0, zoomed.copy(panX = 800f), level = 2f)
        assertEquals(listOf(1, 2), right.map { it.column }.distinct())
        assertEquals(1200, right.first { it.column == 2 }.clip.right)

        // 화면 밖 쪽은 타일이 없음
        assertEquals(emptyList<TileSpec>(), geometry.visibleTiles(2, zoomed, level = 2f))
    }

    // 100×200 쪽 다섯 개, 화면 400×300, 틈과 여백 10
    private fun pages(layout: PageLayout) = PageGeometry(List(5) { PageSize(100f, 200f) }, 400f, 300f, 10f, layout, margin = 10f)

    @Test
    fun twoPagesShareRow() {
        val two = pages(PageLayout.TWO)
        // (400 - 10) / 200pt
        assertEquals(1.95f, two.fitScale)
        assertEquals(FloatRect(0f, 10f, 195f, 400f), two.pageBounds(0))
        assertEquals(FloatRect(205f, 10f, 400f, 400f), two.pageBounds(1))
        assertEquals(410f, two.pageBounds(2).top)
        assertEquals(1210f, two.documentHeight)
        assertEquals(0..1, two.visiblePages(fit))
        assertEquals(0..3, two.visiblePages(fit.copy(scroll = 200f)))
        // 마지막 줄은 한 쪽뿐
        assertEquals(4..4, two.visiblePages(fit.copy(scroll = 910f)))
        assertEquals(1, two.screenToPage(300f, 100f, fit)?.page)
        assertNull(two.screenToPage(200f, 100f, fit))
    }

    @Test
    fun listsPagesInArea() {
        val two = pages(PageLayout.TWO)
        val scrolled = fit.copy(scroll = 100f)
        assertEquals(setOf<Int?>(0), two.pagesIn(FloatRect(0f, 0f, 100f, 20f), scrolled))
        // 두 쪽 사이의 틈
        assertEquals(setOf(0, 1, null), two.pagesIn(FloatRect(150f, 0f, 250f, 20f), scrolled))
        // 첫 쪽 위의 여백
        assertEquals(setOf(0, null), two.pagesIn(FloatRect(0f, 0f, 100f, 20f), fit))
        assertEquals(setOf<Int?>(null), two.pagesIn(FloatRect(0f, 0f, 100f, 5f), fit))
    }

    @Test
    fun singleLayoutStaysOnItsPage() {
        val single = pages(PageLayout.SINGLE)
        val view = single.viewAt(PagePosition(2, 0f, 1f))
        assertEquals(2..2, single.visiblePages(view))
        assertEquals(10f, single.pageOnScreen(2, view).top)
        // 끝까지 내려도 다음 쪽으로 넘어가지 않고 아래에 여백이 남음
        val bottom = single.clamp(view.copy(scroll = 99999f))
        assertEquals(2, single.position(bottom).page)
        assertEquals(290f, single.pageOnScreen(2, bottom).bottom)
    }

    @Test
    fun swipeTurnsPageOnlyAtItsEdge() {
        val single = pages(PageLayout.SINGLE_VERTICAL)
        val top = single.viewAt(PagePosition(2, 0f, 1f))
        // 아래로 볼 것이 남았으면 넘기지 않음
        assertNull(single.pageAfterSwipe(top, 0f, -100f))
        assertEquals(1, single.pageAfterSwipe(top, 0f, 100f))
        assertEquals(3, single.pageAfterSwipe(single.clamp(top.copy(scroll = 99999f)), 0f, -100f))
        assertNull(single.pageAfterSwipe(single.viewAt(PagePosition(0, 0f, 1f)), 0f, 100f))
        assertNull(pages(PageLayout.CONTINUOUS).pageAfterSwipe(fit, -100f, 0f))
    }

    @Test
    fun swipeTurnsPageOnlyInItsDirection() {
        val across = pages(PageLayout.SINGLE)
        val down = pages(PageLayout.SINGLE_VERTICAL)
        val whole = across.viewAt(PagePosition(2, 0f, across.pageFitZoom(2)))
        assertEquals(3, across.pageAfterSwipe(whole, -100f, 30f))
        assertEquals(1, across.pageAfterSwipe(whole, 100f, 30f))
        assertNull(across.pageAfterSwipe(whole, 30f, -100f))
        assertEquals(3, down.pageAfterSwipe(whole, 30f, -100f))
        assertNull(down.pageAfterSwipe(whole, -100f, 30f))
        // 발표 모드는 어느 쪽으로 밀어도 넘김
        assertEquals(3, across.pageAfterSwipe(whole, 30f, -100f, bothWays = true))
        // 확대했으면 옆 끝에 닿은 뒤에만 넘김
        val zoomed = across.zoomAround(whole, 2f, 0f, 0f)
        assertNull(across.pageAfterSwipe(zoomed, -100f, 0f))
        assertEquals(3, across.pageAfterSwipe(across.clamp(zoomed.copy(panX = 99999f)), -100f, 0f))
    }

    @Test
    fun firstAndLastPagesStillSwipeWithoutPageToGoTo() {
        val across = pages(PageLayout.SINGLE)
        val first = across.viewAt(PagePosition(0, 0f, across.pageFitZoom(0)))
        assertEquals(true, across.swipesPage(first, 100f, 0f))
        assertNull(across.pageAfterSwipe(first, 100f, 0f))
        assertEquals(false, across.swipesPage(first, 0f, 100f))
        // 확대해 쪽 안을 움직일 것이 남았으면 쪽이 밀리지 않음
        assertEquals(false, across.swipesPage(across.zoomAround(first, 2f, 0f, 0f), -100f, 0f))
    }

    @Test
    fun pageFitLeavesSameRoomAboveAndBelow() {
        for (layout in PageLayout.entries) {
            val g = pages(layout)
            val on = g.pageOnScreen(2, g.viewAt(PagePosition(2, 0f, g.pageFitZoom(2))))
            assertEquals(on.top, g.viewportHeight - on.bottom, 1e-2f)
            assertEquals(2, g.position(g.viewAt(PagePosition(2, 0f, g.pageFitZoom(2)))).page)
        }
    }

    @Test
    fun narrowPageFillsScreenBesideWidePage() {
        val mixed = PageGeometry(listOf(PageSize(100f, 200f), PageSize(200f, 100f)), 100f, 200f, 10f, PageLayout.SINGLE)
        val shown = mixed.pageOnScreen(0, mixed.viewAt(PagePosition(0, 0f, mixed.pageFitZoom(0))))
        assertEquals(FloatRect(0f, 0f, 100f, 200f), shown)
    }

    @Test
    fun wideMeansWiderThanScreen() {
        val g = pages(PageLayout.CONTINUOUS)
        assertEquals(false, g.isWide(4f))
        assertEquals(true, g.isWide(4.1f))
    }

    @Test
    fun showsAreaOnlyWhenHidden() {
        val g = pages(PageLayout.CONTINUOUS)
        val view = g.viewAt(PagePosition(1, 0f, 1f))
        assertEquals(view, g.viewShowing(1, FloatRect(10f, 20f, 30f, 30f), view))
        val moved = g.viewShowing(3, FloatRect(10f, 100f, 30f, 110f), view)
        val top = g.pageOnScreen(3, moved).top
        // 찾은 곳의 가운데(105pt, 4배)가 화면 가운데
        assertEquals(150f, top + 105f * g.pxPerPt(moved), 1e-2f)
    }

    // 100×200 쪽을 400×300 화면에 폭 맞춤(4배)이나 쪽 맞춤으로 둠. 위 도구는 양옆 80px만, 아래 도구는 폭 전체를 가림
    private fun covered(
        layout: PageLayout,
        peek: Float = 0f,
    ) = PageGeometry(
        List(3) { PageSize(100f, 200f) },
        400f,
        300f,
        10f,
        layout,
        room = PageRoom(top = 40f, topLeft = 80f, topRight = 60f, bottom = 70f, peek = peek),
    )

    @Test
    fun pageEndsComeOutFromUnderTools() {
        for (layout in listOf(PageLayout.SINGLE, PageLayout.CONTINUOUS)) {
            val g = covered(layout)
            val first = g.viewAt(PagePosition(0, 0f, 1f))
            assertEquals(40f, g.pageOnScreen(0, first).top)
            val last = g.clamp(CanvasView(1f, 99999f, 0f, page = 2))
            assertEquals(230f, g.pageOnScreen(2, last).bottom)
            // 화면 크기가 같으면 읽던 자리로 되돌아옴
            val middle = g.viewAt(PagePosition(1, 0.3f, 1f))
            assertEquals(middle.scroll, g.viewAt(g.position(middle)).scroll, 1e-2f)
        }
    }

    @Test
    fun fittedPageUsesWholeScreenBetweenTopTools() {
        val g = covered(PageLayout.SINGLE)
        val view = g.viewAt(PagePosition(1, 0f, g.pageFitZoom(1)))
        assertEquals(FloatRect(125f, 0f, 275f, 300f), g.pageOnScreen(1, view))
        // 아래 도구가 가린 만큼은 밀어서 봄
        assertEquals(230f, g.pageOnScreen(1, g.clamp(view.copy(scroll = 99999f))).bottom)

        val peeking = covered(PageLayout.SINGLE, peek = 30f)
        assertEquals(270f, peeking.pageOnScreen(1, peeking.viewAt(PagePosition(1, 0f, peeking.pageFitZoom(1)))).bottom, 1e-2f)
    }

    @Test
    fun fittedPageStaysBelowTopToolsThatCoverIt() {
        val g = PageGeometry(listOf(PageSize(100f, 100f)), 100f, 120f, 0f, room = PageRoom(top = 40f, topLeft = 30f))
        val on = g.pageOnScreen(0, g.viewAt(PagePosition(0, 0f, g.pageFitZoom(0))))
        assertEquals(80f, on.bottom - on.top, 1e-2f)
    }

    @Test
    fun toolBesidePageAddsNoRoom() {
        val beside = { clear: Float ->
            val g = PageGeometry(listOf(PageSize(100f, 200f)), 400f, 200f, 0f, room = PageRoom(bottom = 50f, bottomClear = clear))
            g.clamp(CanvasView(g.pageFitZoom(0), 99999f, 0f)).scroll
        }
        assertEquals(0f, beside(320f))
        assertEquals(50f, beside(240f))
    }

    @Test
    fun stripThatComesAndGoesDoesNotMoveThePage() {
        val sizes = List(2) { PageSize(100f, 200f) }
        val bare = PageGeometry(sizes, 400f, 300f, 0f)
        val with = PageGeometry(sizes, 400f, 300f, 0f, room = PageRoom(strip = 50f))
        val start = PagePosition(0, 0f, 1f)
        assertEquals(true, with.isPlacedLike(bare))
        assertEquals(bare.viewAt(start), with.viewAt(start))
        // 띠에 가린 쪽 위끝은 끌어 내려서 봄
        assertEquals(50f, with.pageOnScreen(0, with.clamp(CanvasView(1f, -999f, 0f))).top)
        assertEquals(false, PageGeometry(sizes, 400f, 300f, 0f, room = PageRoom(top = 50f)).isPlacedLike(bare))
    }

    @Test
    fun pageSidesComeOutFromUnderUprightTool() {
        val g = PageGeometry(List(2) { PageSize(100f, 200f) }, 400f, 300f, 0f, room = PageRoom(left = 60f))
        val pushed = { panX: Float, zoom: Float -> g.pageOnScreen(0, g.clamp(CanvasView(zoom, 0f, panX))) }
        assertEquals(60f, pushed(-999f, 1f).left)
        assertEquals(400f, pushed(999f, 1f).right)
        // 도구 옆에 여백이 있으면 가운데 그대로
        assertEquals(100f, pushed(-999f, 0.5f).left)
    }
}
