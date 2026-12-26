package kr.hossam.lecturestudio.android.feature.document.ink

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.ExifInterface
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.util.Base64
import kotlin.math.roundToInt

/** 쪽에 넣을 그림 파일. [data]는 JPEG나 PNG의 Base64 */
internal class PictureFile(
    val data: String,
    val width: Int,
    val height: Int,
)

/** 고른 그림을 읽음. PDF에 그대로 넣을 수 없거나 큰 그림은 다시 만듦. 읽지 못하면 null */
internal suspend fun readPicture(
    resolver: ContentResolver,
    uri: Uri,
): PictureFile? =
    withContext(Dispatchers.IO) {
        try {
            resolver.openInputStream(uri)?.use { it.readBytes() }?.let(::pictureOf)
        } catch (_: IOException) {
            null
        } catch (_: RuntimeException) {
            // 제공자마다 던지는 예외가 다름
            null
        }
    }

private fun pictureOf(bytes: ByteArray): PictureFile {
    val info = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, info)
    val fits = maxOf(info.outWidth, info.outHeight) in 1..LONGEST_SIDE
    val asIs = info.outMimeType == "image/png" || (info.outMimeType == "image/jpeg" && isUpright(bytes))
    if (fits && asIs) return PictureFile(encode(bytes), info.outWidth, info.outHeight)

    // 사진기가 적은 방향대로 돌려 줌
    val bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, header, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val scale = LONGEST_SIDE.toFloat() / maxOf(header.size.width, header.size.height)
            if (scale < 1) {
                decoder.setTargetSize(
                    (header.size.width * scale).roundToInt().coerceAtLeast(1),
                    (header.size.height * scale).roundToInt().coerceAtLeast(1),
                )
            }
        }
    try {
        val out = ByteArrayOutputStream()
        // JPEG에는 비치는 곳을 담을 수 없음
        val format = if (bitmap.hasAlpha()) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
        bitmap.compress(format, JPEG_QUALITY, out)
        return PictureFile(encode(out.toByteArray()), bitmap.width, bitmap.height)
    } finally {
        bitmap.recycle()
    }
}

private fun isUpright(jpeg: ByteArray): Boolean {
    val orientation =
        ExifInterface(jpeg.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    return orientation == ExifInterface.ORIENTATION_NORMAL || orientation == ExifInterface.ORIENTATION_UNDEFINED
}

private fun encode(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)

/** 큰 사진은 긴 변을 이만큼으로 줄여 넣음(px, ARCHITECTURE 「다른 메모 도구」) */
private const val LONGEST_SIDE = 2048
private const val JPEG_QUALITY = 92
