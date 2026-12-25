package kr.hossam.lecturestudio.android.engine.pdf

import android.os.ParcelFileDescriptor
import com.artifex.mupdf.fitz.SeekableInputStream
import com.artifex.mupdf.fitz.SeekableStream
import java.io.Closeable
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * 파일을 MuPDF 스트림으로 감쌈. MuPDF가 부르는 곳만 읽으므로 큰 파일도 처음에 다 읽지 않음.
 * 자리를 정해 읽으므로(`pread`) 채널 위치를 움직이지 않음. 엔진 스레드에서만 씀
 */
internal class FdSeekableStream(
    val channel: FileChannel,
) : SeekableInputStream,
    Closeable {
    /** 열었을 때의 크기 */
    val size = channel.size()
    private var position = 0L
    private var readBytes = 0L

    /** 읽을 때마다 부름(읽은 바이트, 파일 크기). 여기서 던진 [IOException]은 MuPDF 쪽 실패가 됨 */
    var onRead: ((Long, Long) -> Unit)? = null

    override fun read(buf: ByteArray): Int {
        val n = channel.read(ByteBuffer.wrap(buf), position)
        // MuPDF는 0을 오류로 보므로 끝에서는 -1
        if (n <= 0) return -1
        position += n
        readBytes += n
        onRead?.invoke(readBytes.coerceAtMost(size), size)
        return n
    }

    override fun seek(
        offset: Long,
        whence: Int,
    ): Long {
        position = seekTarget(offset, whence, position, size)
        return position
    }

    override fun position(): Long = position

    /** 파일 앞 [count]바이트. 스트림 자리는 그대로 둠 */
    fun head(count: Int): ByteArray {
        val buffer = ByteBuffer.allocate(minOf(count.toLong(), size).toInt())
        while (buffer.hasRemaining()) {
            if (channel.read(buffer, buffer.position().toLong()) <= 0) break
        }
        return buffer.array().copyOf(buffer.position())
    }

    override fun close() = channel.close()

    companion object {
        /** [descriptor]를 복제해 엶. 닫으면 복제본만 닫히므로 부르는 쪽 설명자는 그대로 씀 */
        fun open(descriptor: ParcelFileDescriptor) = FdSeekableStream(ParcelFileDescriptor.AutoCloseInputStream(descriptor.dup()).channel)
    }
}

/** MuPDF의 `seek`가 가리키는 자리 */
internal fun seekTarget(
    offset: Long,
    whence: Int,
    position: Long,
    size: Long,
): Long {
    val base =
        when (whence) {
            SeekableStream.SEEK_SET -> 0L
            SeekableStream.SEEK_CUR -> position
            SeekableStream.SEEK_END -> size
            else -> throw IOException("unknown whence $whence")
        }
    val target = base + offset
    if (target < 0) throw IOException("seek before start")
    return target
}
