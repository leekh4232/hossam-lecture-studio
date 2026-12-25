package kr.hossam.lecturestudio.android.core.data.files

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.security.MessageDigest

/**
 * 파일 지문: 「크기 + 앞 1MB와 뒤 1MB의 SHA-256」(DESIGN 「앱 안에 두는 것」).
 * 2MB 이하 파일은 앞뒤가 겹치므로 파일 전체를 한 번만 읽음.
 * 크기가 같고 가운데만 바뀐 파일은 같은 지문이 나옴(알려진 위험, ARCHITECTURE 「파일 지문과 문서 짝짓기」).
 */
object FileFingerprint {
    internal const val CHUNK = 1L shl 20

    /** 채널의 위치를 움직이지 않고 읽음. 결과는 `<크기>-<SHA-256 16진수>` */
    fun of(channel: FileChannel): String {
        val size = channel.size()
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteBuffer.allocate(64 * 1024)
        val headEnd = minOf(size, CHUNK)
        digest.update(channel, buffer, 0, headEnd)
        digest.update(channel, buffer, maxOf(headEnd, size - CHUNK), size)
        return "$size-" + digest.digest().toHexString()
    }

    private fun MessageDigest.update(
        channel: FileChannel,
        buffer: ByteBuffer,
        from: Long,
        to: Long,
    ) {
        var position = from
        while (position < to) {
            buffer.clear().limit(minOf(buffer.capacity().toLong(), to - position).toInt())
            val read = channel.read(buffer, position)
            if (read < 0) throw IOException("file shrank while reading")
            buffer.flip()
            update(buffer)
            position += read
        }
    }
}
