package kr.hossam.lecturestudio.android.feature.document.reader

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kr.hossam.lecturestudio.android.core.model.CanvasView
import kr.hossam.lecturestudio.android.core.model.IntRect
import kr.hossam.lecturestudio.android.core.model.PageGeometry
import kr.hossam.lecturestudio.android.engine.api.PageRenderer
import kotlin.math.sqrt

/** 그릴 그림 하나. [scale]은 1pt가 몇 px인지, [clip]은 그 배율로 그린 쪽 그림 안의 px 사각형. [visible]은 지금 화면에 보이는지 */
internal data class ImageRequest(
    val key: RenderKey,
    val scale: Float,
    val clip: IntRect,
    val width: Int,
    val height: Int,
    val visible: Boolean,
) {
    val bytes get() = BYTES_PER_PIXEL * width * height
}

/**
 * 지금 화면에 필요한 그림을 우선순위 차례로 늘어놓음(ARCHITECTURE 「타일과 확대 단계」):
 * 보이는 타일 > 보이는 쪽 바탕 > 뒷줄과 앞줄의 쪽 바탕. 타일 배율은 손가락을 뗀 뒤의 확대 [settledZoom]으로 정함.
 * [views]는 [PageCanvasState.restingViews]. 한 쪽 보기는 잇달아 넘겨도 하얀 쪽이 지나가지 않게 두 쪽 앞까지 그림
 */
internal fun wantedImages(
    geometry: PageGeometry,
    views: List<CanvasView>,
    settledZoom: Float,
): List<ImageRequest> {
    val placed = geometry.placedPages(views)
    val visible = placed.map { it.first }
    val requests = mutableListOf<ImageRequest>()
    if (settledZoom > PageGeometry.TILE_THRESHOLD) {
        val level = PageGeometry.tileLevel(settledZoom)
        val tile = PageGeometry.TILE_SIZE
        for ((page, view) in placed) {
            for (spec in geometry.visibleTiles(page, view, level)) {
                val key = RenderKey.Tile(page, level, spec.column, spec.row)
                requests += ImageRequest(key, geometry.fitScale * level, spec.clip, tile, tile, visible = true)
            }
        }
    }
    val baseLevel = baseLevel(geometry, settledZoom)
    val first = visible.min()
    val last = visible.max()
    val before = first - geometry.perRow until first
    val after = last + 1..last + geometry.perRow
    val current = views.first().page
    val further = if (geometry.layout.isSingle) listOf(current + 2, current - 2) else emptyList()
    val neighbors = (after + before + further).distinct().filter { it in 0 until geometry.pageCount }
    for (page in visible + neighbors) {
        val (fullWidth, fullHeight) = geometry.imageSize(page, baseLevel)
        val shrink = sqrt(MAX_IMAGE_BYTES / (BYTES_PER_PIXEL * fullWidth * fullHeight)).coerceAtMost(1f)
        val (width, height) = geometry.imageSize(page, baseLevel * shrink)
        val key = RenderKey.Base(page, baseLevel)
        val scale = geometry.fitScale * baseLevel * shrink
        requests += ImageRequest(key, scale, IntRect(0, 0, width, height), width, height, visible = page in visible)
    }
    return requests
}

/** 보이는 것은 모두 담고, 안 보이는 쪽은 합쳐서 [maxBytes]를 넘지 않을 때만 담음 */
internal fun withinLimit(
    requests: List<ImageRequest>,
    maxBytes: Long,
): List<ImageRequest> {
    var bytes = 0L
    return requests.filter { request ->
        (request.visible || bytes + request.bytes <= maxBytes).also { if (it) bytes += request.bytes }
    }
}

/** ARGB_8888 */
private const val BYTES_PER_PIXEL = 4L

/** 바탕 그림 한 장의 상한. 세로로 아주 긴 쪽은 배율을 낮춰 그림. 안드로이드는 100MB가 넘는 그림을 화면에 그리지 못하고 앱을 끝냄 */
private const val MAX_IMAGE_BYTES = 64f * 1024 * 1024

/**
 * 바탕 그림 배율. 폭 맞춤보다 작게 볼 때는 반 크기로 그림. 작게 볼수록 화면에 쪽이 많이 들어와
 * 폭 맞춤 크기로 그리면 캐시 상한을 넘어 같은 쪽을 계속 다시 그리게 됨.
 * 한 쪽 보기는 쪽이 하나뿐이고 폭 맞춤보다 조금 작은 때가 많으므로, 반 크기로 모자라면 폭 맞춤 크기로 그려 흐리지 않게 함
 */
internal fun baseLevel(
    geometry: PageGeometry,
    zoom: Float,
) = if (zoom <= 0.5f || zoom < 1f && !geometry.layout.isSingle) 0.5f else 1f

/** 쪽 그림 캐시와 그리기 차례. 메인 스레드에서만 씀 */
internal class PageImages(
    private val renderer: PageRenderer,
    private val scope: CoroutineScope,
    private val maxBytes: Long,
) {
    // 버린 비트맵을 같은 크기 요청에 다시 씀(ARCHITECTURE 「캐시와 메모리 상한」)
    private val pool = ArrayDeque<Bitmap>()
    val cache = RenderCache<RenderKey, Bitmap>(maxBytes, { it.allocationByteCount.toLong() }, ::recycle)
    private val failed = HashSet<RenderKey>()
    private val running = HashMap<RenderKey, Job>()
    private var wanted: List<ImageRequest> = emptyList()

    // 내용이 바뀌어 redraw가 다시 그리는 쪽. 그동안 fill은 건너뜀
    private val redrawing = HashSet<Int>()

    // 쪽 자리를 다시 센 횟수. redraw가 옛 크기로 그린 그림을 쓰지 않게 함
    private var layouts = 0

    /** 그림이 있거나 필요한 쪽 */
    val pages: Set<Int> get() = (cache.keys + wanted.map { it.key }).mapTo(HashSet()) { it.page }

    /** 캐시가 바뀔 때마다 오름. 그리는 쪽이 읽어 다시 그림 */
    var version by mutableIntStateOf(0)
        private set

    fun isFailed(key: RenderKey) = key in failed

    /** 필요 없어진 그리기는 취소하고 빈자리를 우선순위 차례로 채움 */
    fun want(requests: List<ImageRequest>) {
        wanted = withinLimit(requests, maxBytes)
        val keys = wanted.mapTo(HashSet()) { it.key }
        cache.protect(keys)
        running.filterKeys { it !in keys }.values.forEach { it.cancel() }
        fill()
    }

    /** 화면으로 돌아왔을 때 버린 그림을 다시 채움 */
    fun fill() {
        if (!scope.isActive) return
        for (request in wanted) {
            if (running.size >= MAX_RUNNING) return
            val key = request.key
            if (key in cache || key in running || key in failed || key.page in redrawing) continue
            // 바로 끝나는 일(비트맵을 못 만듦)도 자리를 비우도록, 목록에 넣은 뒤에 시작함
            val job =
                scope.launch(start = CoroutineStart.LAZY) {
                    try {
                        render(request)
                    } finally {
                        running.remove(key)
                        fill()
                    }
                }
            running[key] = job
            job.start()
        }
    }

    /**
     * 내용이 바뀐 [page]를 다시 그림. 새 그림을 다 그릴 때까지 옛 그림을 보여 주고 한꺼번에 바꿔 깜빡이지 않게 함.
     * 한 번에 한 쪽만 부름
     */
    suspend fun redraw(page: Int) {
        val layout = layouts
        redrawing += page
        running.filterKeys { it.page == page }.values.forEach { it.cancel() }
        val fresh = mutableListOf<Pair<RenderKey, Bitmap>>()
        try {
            for (request in wanted.filter { it.key.page == page }) draw(request)?.let { fresh += request.key to it }
            cache.removeIf { it.page == page }
            failed.removeAll { it.page == page }
            if (layout == layouts) fresh.forEach { (key, bitmap) -> cache.put(key, bitmap) }
        } finally {
            redrawing -= page
            version++
            fill()
        }
    }

    /** 쪽 자리를 다시 셈. 크기가 바뀐 쪽(폭 맞춤 배율이 바뀌면 모든 쪽)의 그림을 버림 */
    fun relayout(
        old: PageGeometry,
        next: PageGeometry,
    ) {
        // null이면 모든 쪽
        val changed =
            if (old.fitScale != next.fitScale || old.pageCount != next.pageCount) {
                null
            } else {
                (0 until next.pageCount).filterTo(HashSet()) { old.pageSize(it) != next.pageSize(it) }
            }
        if (changed?.isEmpty() == true) return
        layouts++
        val stale = { key: RenderKey -> changed == null || key.page in changed }
        cache.removeIf(stale)
        failed.removeAll(stale)
        // 취소한 일이 끝나며 빈자리를 채울 때 옛 크기로 다시 그리지 않게 함. 새 요청은 want로 옴
        wanted = wanted.filterNot { stale(it.key) }
        running.filterKeys(stale).values.forEach { it.cancel() }
        version++
    }

    /** `onTrimMemory`: 그림 캐시는 단계별로 버리고, 엔진 표시 목록은 [page] 앞뒤 2쪽만 남김 */
    fun trimMemory(
        level: Int,
        visible: IntRange,
        page: Int,
    ) {
        cache.trimMemory(level, visible)
        pool.clear()
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) renderer.trim(page - 2..page + 2)
        version++
    }

    private suspend fun render(request: ImageRequest) {
        val bitmap = draw(request)
        // 그리지 못한 그림은 다시 그리지 않음. 바탕 그림이면 그 쪽 자리에 회색 종이를 그림
        if (bitmap != null) cache.put(request.key, bitmap) else failed += request.key
        version++
    }

    /** 그리지 못하면 null */
    private suspend fun draw(request: ImageRequest): Bitmap? {
        val bitmap = obtain(request.width, request.height) ?: return null
        var drawn = false
        try {
            drawn = renderer.render(request.key.page, request.scale, request.clip, bitmap, annots = true) == null
        } finally {
            if (!drawn) recycle(bitmap)
        }
        return bitmap.takeIf { drawn }
    }

    private fun recycle(bitmap: Bitmap) {
        if (pool.size < POOL_SIZE) pool.addLast(bitmap)
    }

    // 메모리가 모자라면 지금 필요하지 않은 그림을 다 버리고 한 번 더 해 봄(ARCHITECTURE 「오류 처리」).
    // 필요한 것까지 버리면 그것을 다시 그리느라 또 모자라게 됨
    private fun obtain(
        width: Int,
        height: Int,
    ): Bitmap? {
        pool.firstOrNull { it.width == width && it.height == height }?.let {
            pool.remove(it)
            return it
        }
        return try {
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        } catch (_: OutOfMemoryError) {
            cache.removeIf { key -> wanted.none { it.key == key } }
            pool.clear()
            try {
                Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            } catch (_: OutOfMemoryError) {
                null
            }
        }
    }

    private companion object {
        // 그리기 스레드 수와 같게 둠. 더 많이 걸어 두면 취소할 일만 늘어남
        const val MAX_RUNNING = 2
        const val POOL_SIZE = 16
    }
}

/** 캐시 상한: `memoryClass`(MB)의 1/2을 96MB~384MB로 자름(ARCHITECTURE 「캐시와 메모리 상한」) */
internal fun cacheBytes(context: Context): Long {
    val megabytes = (context.getSystemService(ActivityManager::class.java).memoryClass / 2).coerceIn(96, 384)
    return megabytes * 1024L * 1024L
}
