package kr.hossam.lecturestudio.android.feature.document.reader

import android.graphics.Bitmap
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kr.hossam.lecturestudio.android.core.model.IntRect
import kr.hossam.lecturestudio.android.engine.api.OpenDocument
import kotlin.math.roundToInt

/** 작은 쪽 캐시 상한(ARCHITECTURE 「캐시와 메모리 상한」). 쪽 판 캐시와 따로 셈 */
internal const val THUMBNAIL_CACHE_BYTES = 32L * 1024 * 1024

/**
 * 옆 칸과 쪽 정리 화면의 작은 쪽 그림(ARCHITECTURE 「목차, 작은 쪽, 찾기, 글 고르기」). 폭 [widthPx]로 한 장씩 차례로 그림.
 * 쪽을 옮겨도 그림을 다시 찾도록 [OpenDocument.pageId]로 담아 둠.
 * 한 번에 하나만 그려 보이는 쪽 그리기가 오래 기다리지 않게 함. 메인 스레드에서만 씀
 */
internal class PageThumbs(
    private val document: OpenDocument,
    private val widthPx: Int,
) {
    // 화면에 보이고 있을 수 있으므로 버린 그림을 다시 쓰지 않음
    private val cache = RenderCache<Int, Thumb>(THUMBNAIL_CACHE_BYTES, { it.bitmap.allocationByteCount.toLong() }) {}
    private val turn = Semaphore(1)

    /** 쪽 내용이 [version]일 때 그린 그림 */
    private class Thumb(
        val version: Int,
        val bitmap: Bitmap,
    )

    fun cached(
        id: Int,
        version: Int,
    ): Bitmap? = cache[id]?.takeIf { it.version == version }?.bitmap

    /** 번호가 [id]인 [page]쪽의 그림. 그리지 못하면 null. 칸이 화면에서 벗어나 취소되면 그리던 일도 멈춤 */
    suspend fun load(
        page: Int,
        id: Int,
        version: Int,
    ): Bitmap? =
        cached(id, version) ?: turn.withPermit {
            // 그리는 동안 쪽이 바뀌었으면 다른 쪽의 그림일 수 있어 버림
            cached(id, version)
                ?: drawPage(document, page, widthPx)
                    ?.takeIf { document.pageId(page) == id }
                    ?.also { cache.put(id, Thumb(version, it)) }
        }
}

/**
 * 쪽 하나를 폭 [widthPx]로 그린 새 비트맵. 그리지 못하면 null. 작은 쪽과 최근 카드 그림처럼 한 번 그리고 마는 그림이라
 * 엔진 그리기 준비물을 담아 두지 않음
 */
internal suspend fun drawPage(
    document: OpenDocument,
    page: Int,
    widthPx: Int,
): Bitmap? {
    val size = document.pageSize(page)
    val scale = widthPx / size.width
    val height = (size.height * scale).roundToInt().coerceAtLeast(1)
    return drawClip(document, page, scale, IntRect(0, 0, widthPx, height))
}

/** [page]를 1pt당 [scale]px로 그린 그림에서 [clip]만 담은 새 비트맵. 그리지 못하면 null */
internal suspend fun drawClip(
    document: OpenDocument,
    page: Int,
    scale: Float,
    clip: IntRect,
): Bitmap? {
    val bitmap =
        try {
            Bitmap.createBitmap(clip.width, clip.height, Bitmap.Config.ARGB_8888)
        } catch (_: OutOfMemoryError) {
            return null
        }
    var drawn = false
    try {
        drawn = document.renderer().render(page, scale, clip, bitmap, annots = true, keep = false) == null
    } finally {
        if (!drawn) bitmap.recycle()
    }
    return bitmap.takeIf { drawn }
}
