package kr.hossam.lecturestudio.android.engine.lesson

import android.graphics.Bitmap
import android.media.Image
import java.nio.ByteBuffer

/** 그린 그림을 압축기가 받는 YUV 4:2:0(BT.709, 제한 범위)으로 바꿔 둠. 식은 PC판과 같음 */
internal class VideoFrames(
    private val width: Int,
    private val height: Int,
) {
    private val pixels = IntArray(width * height)
    private val luma = ByteArray(width * height)
    private val blue = ByteArray(width * height / 4)
    private val red = ByteArray(width * height / 4)

    fun take(picture: Bitmap) {
        picture.getPixels(pixels, 0, width, 0, 0, width, height)
        for (i in pixels.indices) luma[i] = lumaOf(pixels[i])
        for (y in 0 until height / 2) {
            for (x in 0 until width / 2) {
                val at = y * 2 * width + x * 2
                val color = mean(pixels[at], pixels[at + 1], pixels[at + width], pixels[at + width + 1])
                blue[y * width / 2 + x] = blueOf(color)
                red[y * width / 2 + x] = redOf(color)
            }
        }
    }

    /** 마지막에 [take]한 그림을 압축기의 [image]에 씀 */
    fun put(image: Image) {
        put(luma, width, height, image.planes[0])
        put(blue, width / 2, height / 2, image.planes[1])
        put(red, width / 2, height / 2, image.planes[2])
    }

    private val line = ByteArray(width * 2)

    /** 기기마다 줄의 길이와 값의 간격이 다름 */
    private fun put(
        from: ByteArray,
        width: Int,
        height: Int,
        plane: Image.Plane,
    ) {
        val to: ByteBuffer = plane.buffer
        val gap = plane.pixelStride
        for (y in 0 until height) {
            to.position(y * plane.rowStride)
            if (gap == 1) {
                to.put(from, y * width, width)
                continue
            }
            // 색 둘이 번갈아 든 줄. 사이에 낀 다른 색을 지우지 않게 읽어서 고침
            val length = (width - 1) * gap + 1
            to.get(line, 0, length)
            for (x in 0 until width) line[x * gap] = from[y * width + x]
            to.position(y * plane.rowStride)
            to.put(line, 0, length)
        }
    }

    companion object {
        private const val HALF = 1 shl 15

        private fun red8(color: Int) = color shr 16 and 0xFF

        private fun green8(color: Int) = color shr 8 and 0xFF

        private fun blue8(color: Int) = color and 0xFF

        private fun byte(sum: Int) = (sum shr 16).coerceIn(0, 255).toByte()

        fun lumaOf(color: Int): Byte = byte((16 shl 16) + HALF + 11967 * red8(color) + 40252 * green8(color) + 4063 * blue8(color))

        fun blueOf(color: Int): Byte = byte((128 shl 16) + HALF - 6593 * red8(color) - 22191 * green8(color) + 28783 * blue8(color))

        fun redOf(color: Int): Byte = byte((128 shl 16) + HALF + 28783 * red8(color) - 26142 * green8(color) - 2641 * blue8(color))

        /** 색마다 네 점의 평균 */
        fun mean(
            a: Int,
            b: Int,
            c: Int,
            d: Int,
        ): Int {
            val red = red8(a) + red8(b) + red8(c) + red8(d) + 2 shr 2
            val green = green8(a) + green8(b) + green8(c) + green8(d) + 2 shr 2
            val blue = blue8(a) + blue8(b) + blue8(c) + blue8(d) + 2 shr 2
            return red shl 16 or (green shl 8) or blue
        }
    }
}
