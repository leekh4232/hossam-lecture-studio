package kr.hossam.lecturestudio.android.feature.document.reader

import kr.hossam.lecturestudio.android.core.model.CanvasView
import kr.hossam.lecturestudio.android.core.model.PageGeometry
import kr.hossam.lecturestudio.android.core.model.PageLayout
import kr.hossam.lecturestudio.android.core.model.PageSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WantedImagesTest {
    @Test
    fun drawsEachWantedImageOnceAndKeepsItOnATabletScreen() {
        val a4 = List(8) { PageSize(595f, 842f) }
        val long = List(8) { PageSize(595f, 5000f) }
        for (sizes in listOf(a4, long)) {
            for (layout in PageLayout.entries) {
                for (zoom in listOf(0.5f, 1f, 3f)) {
                    val geometry = PageGeometry(sizes, 2560f, 1600f, 24f, layout)
                    // 두 줄이 화면에 걸친 자리
                    val scroll = geometry.pageBounds(4).top * zoom - 800f
                    val view = geometry.clamp(CanvasView(zoom, scroll, 0f, page = 4))
                    checkStops(wantedImages(geometry, listOf(view), zoom), "$layout $zoom ${sizes[0]}")
                }
            }
        }
    }

    private fun checkStops(
        requests: List<ImageRequest>,
        case: String,
    ) {
        val wanted = withinLimit(requests, LIMIT)
        assertEquals(case, requests.filter { it.visible }, wanted.filter { it.visible })
        assertTrue(case, wanted.all { it.visible } || wanted.sumOf { it.bytes } <= LIMIT)
        // 안드로이드가 그리지 못하는 크기의 그림이 없음
        assertTrue(case, wanted.all { it.bytes < 100L * 1024 * 1024 })

        val cache = RenderCache<RenderKey, Long>(LIMIT, { it }) {}
        cache.put(RenderKey.Base(0, 1f), LIMIT)
        val keys = wanted.map { it.key }.toSet()
        cache.protect(keys)
        // 빈 것을 하나씩 채움. 서로 밀어내면 이 횟수 안에 다 차지 않음
        for (request in wanted) cache.put(request.key, request.bytes)
        assertTrue(case, cache.keys.containsAll(keys))
    }

    private companion object {
        /** memoryClass가 192MB인 태블릿의 상한 */
        const val LIMIT = 96L * 1024 * 1024
    }
}
