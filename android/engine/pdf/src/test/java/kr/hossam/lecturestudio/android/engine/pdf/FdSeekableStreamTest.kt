package kr.hossam.lecturestudio.android.engine.pdf

import com.artifex.mupdf.fitz.SeekableStream
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.io.RandomAccessFile

// 네이티브 MuPDF를 올리지 않고 스트림 계약만 봄(인터페이스는 상수와 추상 함수뿐이라 JVM에서 쓸 수 있음)
class FdSeekableStreamTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val bytes = ByteArray(10) { it.toByte() }
    private lateinit var file: RandomAccessFile
    private lateinit var stream: FdSeekableStream

    @Before
    fun setUp() {
        val path = folder.newFile().apply { writeBytes(bytes) }
        file = RandomAccessFile(path, "r")
        stream = FdSeekableStream(file.channel)
    }

    @After
    fun tearDown() = file.close()

    @Test
    fun readsInOrderThenEndsWithMinusOne() {
        val buf = ByteArray(4)
        assertEquals(4, stream.read(buf))
        assertArrayEquals(byteArrayOf(0, 1, 2, 3), buf)
        assertEquals(4, stream.read(buf))
        assertEquals(2, stream.read(buf))
        assertEquals(8.toByte(), buf[0])
        assertEquals(10L, stream.position())
        // MuPDF는 0을 오류로 보므로 끝은 늘 -1
        assertEquals(-1, stream.read(buf))
    }

    @Test
    fun seeksFromStartCurrentAndEnd() {
        assertEquals(3L, stream.seek(3, SeekableStream.SEEK_SET))
        assertEquals(5L, stream.seek(2, SeekableStream.SEEK_CUR))
        assertEquals(8L, stream.seek(-2, SeekableStream.SEEK_END))
        val buf = ByteArray(4)
        assertEquals(2, stream.read(buf))
        assertEquals(8.toByte(), buf[0])
        assertEquals(20L, stream.seek(10, SeekableStream.SEEK_END))
        assertEquals(-1, stream.read(buf))
    }

    @Test
    fun seekBeforeStartOrUnknownWhenceFails() {
        assertThrows(IOException::class.java) { stream.seek(-1, SeekableStream.SEEK_SET) }
        assertThrows(IOException::class.java) { stream.seek(0, 7) }
    }

    @Test
    fun doesNotMoveChannelPosition() {
        stream.seek(6, SeekableStream.SEEK_SET)
        stream.read(ByteArray(2))
        assertEquals(0L, file.channel.position())
    }

    @Test
    fun reportsReadBytesCappedAtFileSize() {
        val seen = mutableListOf<Pair<Long, Long>>()
        stream.onRead = { read, total -> seen += read to total }
        stream.read(ByteArray(6))
        stream.seek(0, SeekableStream.SEEK_SET)
        stream.read(ByteArray(6))
        assertEquals(listOf(6L to 10L, 10L to 10L), seen)
    }

    @Test
    fun exceptionFromOnReadStopsReading() {
        stream.onRead = { _, _ -> throw IOException("open cancelled") }
        assertThrows(IOException::class.java) { stream.read(ByteArray(4)) }
    }

    @Test
    fun headReadsFrontWithoutMovingPosition() {
        stream.seek(5, SeekableStream.SEEK_SET)
        assertArrayEquals(byteArrayOf(0, 1, 2), stream.head(3))
        assertArrayEquals(bytes, stream.head(1024))
        assertEquals(5L, stream.position())
    }
}
