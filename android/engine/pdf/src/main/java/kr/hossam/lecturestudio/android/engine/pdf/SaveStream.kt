package kr.hossam.lecturestudio.android.engine.pdf

import com.artifex.mupdf.fitz.SeekableInputOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * MuPDF가 저장할 때 쓰는 스트림. 앞 [keep]바이트는 [front]에서 읽기만 하고, 그 뒤는 [back]의 [backStart]부터 읽고 씀.
 * MuPDF 증분 저장은 앞부분이 원래 파일과 같은지 읽어 본 뒤 그 뒤에만 쓰므로, 원래 파일을 건드리지 않고 덧붙일 바이트를 받을 수 있음
 */
internal class SaveStream(
    private val front: FileChannel,
    private val keep: Long,
    private val back: FileChannel,
    private val backStart: Long,
    private val beforeWrite: () -> Unit = {},
) : SeekableInputOutputStream {
    private var position = 0L

    private val size get() = keep + (back.size() - backStart).coerceAtLeast(0)

    override fun read(buf: ByteArray): Int {
        val n =
            if (position < keep) {
                val count = minOf(buf.size.toLong(), keep - position).toInt()
                front.read(ByteBuffer.wrap(buf, 0, count), position)
            } else {
                back.read(ByteBuffer.wrap(buf), inBack())
            }
        // MuPDF는 0을 오류로 보므로 끝에서는 -1
        if (n <= 0) return -1
        position += n
        return n
    }

    override fun write(
        buf: ByteArray,
        off: Int,
        len: Int,
    ) {
        beforeWrite()
        val buffer = ByteBuffer.wrap(buf, off, len)
        while (buffer.hasRemaining()) position += back.write(buffer, inBack())
    }

    override fun truncate() {
        back.truncate(inBack())
    }

    override fun seek(
        offset: Long,
        whence: Int,
    ): Long {
        position = seekTarget(offset, whence, position, size)
        return position
    }

    override fun position(): Long = position

    private fun inBack(): Long {
        if (position < keep) throw IOException("original bytes are read-only")
        return position - keep + backStart
    }
}
