package kr.hossam.lecturestudio.android.feature.document.output

import android.graphics.Bitmap
import kr.hossam.lecturestudio.android.core.model.FloatRect
import kr.hossam.lecturestudio.android.core.model.IntRect
import kr.hossam.lecturestudio.android.engine.api.OpenDocument
import kr.hossam.lecturestudio.android.feature.document.reader.drawClip
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.sqrt

/** 영역 캡처 그림을 두는 폴더. 다른 앱이 나중에 붙여넣거나 읽을 수 있어 [KEEP_MS] 동안 두고 지움. IO 스레드에서 부름 */
class Captures(
    private val folder: File,
) {
    /** PNG로 적은 파일. 적지 못하면 null */
    fun save(bitmap: Bitmap): File? {
        clean()
        folder.mkdirs()
        val file = File(folder, "${UUID.randomUUID()}.png")
        val written =
            try {
                file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            } catch (_: IOException) {
                false
            }
        if (!written) file.delete()
        return file.takeIf { written }
    }

    fun clean() {
        val old = System.currentTimeMillis() - KEEP_MS
        folder.listFiles()?.filter { it.lastModified() < old }?.forEach { it.delete() }
    }

    private companion object {
        const val KEEP_MS = 24 * 60 * 60 * 1000L
    }
}

/** [page]의 [area](쪽 좌표)를 메모·판서까지 문서의 원래 색으로 그린 새 비트맵. 그리지 못하면 null */
internal suspend fun drawArea(
    document: OpenDocument,
    page: Int,
    area: FloatRect,
    scale: Float,
): Bitmap? {
    val clip =
        IntRect(
            floor(area.left * scale).toInt(),
            floor(area.top * scale).toInt(),
            ceil(area.right * scale).toInt(),
            ceil(area.bottom * scale).toInt(),
        )
    return drawClip(document, page, scale, clip)
}

/** 캡처에서 1pt를 그릴 px. 화면에 보이는 [shown]보다 흐리지 않게 하고, 넓은 영역은 [MAX_PIXELS]를 넘지 않게 줄임 */
internal fun captureScale(
    area: FloatRect,
    shown: Float,
): Float = minOf(maxOf(CAPTURE_DPI / 72f, shown), sqrt(MAX_PIXELS / (area.width * area.height)))

private const val CAPTURE_DPI = 200
private const val MAX_PIXELS = 25_000_000f
