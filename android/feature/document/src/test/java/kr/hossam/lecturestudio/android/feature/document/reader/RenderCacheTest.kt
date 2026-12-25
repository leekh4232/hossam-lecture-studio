package kr.hossam.lecturestudio.android.feature.document.reader

import android.content.ComponentCallbacks2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RenderCacheTest {
    private val evicted = mutableListOf<String>()

    // 값 글자 수를 바이트로 셈
    private fun cache(maxBytes: Long) = RenderCache<RenderKey, String>(maxBytes, { it.length.toLong() }) { evicted += it }

    private fun base(page: Int) = RenderKey.Base(page, 1f)

    private fun tile(
        page: Int,
        column: Int,
    ) = RenderKey.Tile(page, 2f, column, 0)

    @Test
    fun evictsLeastRecentlyUsedWhenOverByteLimit() {
        val cache = cache(maxBytes = 6)
        cache.put(base(0), "aa")
        cache.put(base(1), "bb")
        cache.put(base(2), "cc")
        // 0쪽을 읽으면 가장 오래 안 쓴 것은 1쪽이 됨
        cache[base(0)]
        cache.put(base(3), "dd")
        assertNull(cache[base(1)])
        assertEquals(listOf("bb"), evicted)
        assertEquals(6, cache.bytes)
        assertEquals(setOf(base(0), base(2), base(3)), cache.keys)
    }

    @Test
    fun evictsSeveralForOneLargeImageButKeepsTheNewOne() {
        val cache = cache(maxBytes = 4)
        cache.put(base(0), "aa")
        cache.put(base(1), "bb")
        cache.put(base(2), "cccccc")
        // 새 그림 하나가 상한보다 커도 그것만은 남김
        assertEquals(setOf(base(2)), cache.keys)
        assertEquals(listOf("aa", "bb"), evicted)
        assertEquals(6, cache.bytes)
    }

    @Test
    fun uiHiddenDropsAllTilesAndHiddenBases() {
        val cache = filled()
        cache.trimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN, visible = 1..1)
        assertEquals(setOf(base(1)), cache.keys)
        assertEquals(1, cache.bytes)
    }

    @Test
    fun runningLowDropsOnlyHiddenBases() {
        val cache = filled()
        cache.trimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW, visible = 1..1)
        assertEquals(setOf(base(1), tile(1, 0), tile(1, 1)), cache.keys)
        assertEquals(listOf("0", "2"), evicted)
    }

    @Test
    fun runningModerateKeepsEverything() {
        val cache = filled()
        cache.trimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE, visible = 1..1)
        assertEquals(5, cache.keys.size)
        assertEquals(emptyList<String>(), evicted)
    }

    @Test
    fun thumbnailCacheStaysUnder32Megabytes() {
        // 작은 쪽 캐시: 쪽 번호가 열쇠, 그림 하나 1MB로 셈
        val dropped = mutableListOf<Int>()
        val thumbs = RenderCache<Int, Int>(THUMBNAIL_CACHE_BYTES, { 1024L * 1024 }) { dropped += it }
        for (page in 0 until 40) thumbs.put(page, page)
        assertEquals(32L * 1024 * 1024, thumbs.bytes)
        assertEquals((0 until 8).toList(), dropped)
        assertEquals((8 until 40).toSet(), thumbs.keys)
    }

    private fun filled() =
        cache(maxBytes = 100).apply {
            put(base(0), "0")
            put(base(1), "1")
            put(base(2), "2")
            put(tile(1, 0), "t")
            put(tile(1, 1), "u")
        }
}
