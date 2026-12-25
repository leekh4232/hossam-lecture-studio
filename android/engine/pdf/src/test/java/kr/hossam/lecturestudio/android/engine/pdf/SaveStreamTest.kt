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
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

class SaveStreamTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val original = ByteArray(10) { it.toByte() }
    private lateinit var tail: File
    private lateinit var front: RandomAccessFile
    private lateinit var back: RandomAccessFile

    @Before
    fun setUp() {
        front = RandomAccessFile(folder.newFile().apply { writeBytes(original) }, "r")
        tail = folder.newFile()
        back = RandomAccessFile(tail, "rw")
    }

    @After
    fun tearDown() {
        front.close()
        back.close()
    }

    @Test
    fun tailHoldsOnlyBytesAfterOriginal() {
        val stream = SaveStream(front.channel, 10, back.channel, backStart = 0)
        stream.seek(10, SeekableStream.SEEK_SET)
        stream.truncate()
        stream.write(byteArrayOf(9, 7, 8, 9), 1, 2)
        assertArrayEquals(byteArrayOf(7, 8), tail.readBytes())
        assertEquals(12L, stream.position())
        assertEquals(12L, stream.seek(0, SeekableStream.SEEK_END))
    }

    @Test
    fun readsOriginalThenTailThenEnds() {
        tail.writeBytes(byteArrayOf(7, 8))
        val stream = SaveStream(front.channel, 10, back.channel, backStart = 0)
        stream.seek(8, SeekableStream.SEEK_SET)
        val buf = ByteArray(4)
        assertEquals(2, stream.read(buf))
        assertEquals(8.toByte(), buf[0])
        assertEquals(2, stream.read(buf))
        assertEquals(7.toByte(), buf[0])
        assertEquals(-1, stream.read(buf))
    }

    @Test
    fun originalBytesCannotBeWrittenOrCut() {
        val stream = SaveStream(front.channel, 10, back.channel, backStart = 0)
        assertThrows(IOException::class.java) { stream.write(byteArrayOf(1), 0, 1) }
        assertThrows(IOException::class.java) { stream.truncate() }
        assertEquals(0L, tail.length())
    }

    @Test
    fun copyWritesAfterCopiedOriginal() {
        tail.writeBytes(original)
        val stream = SaveStream(front.channel, 10, back.channel, backStart = 10)
        assertEquals(10L, stream.seek(0, SeekableStream.SEEK_END))
        stream.write(byteArrayOf(7, 8), 0, 2)
        assertArrayEquals(original + byteArrayOf(7, 8), tail.readBytes())
    }
}
