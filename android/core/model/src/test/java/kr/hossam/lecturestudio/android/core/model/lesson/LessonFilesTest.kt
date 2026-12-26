package kr.hossam.lecturestudio.android.core.model.lesson

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import java.text.Normalizer
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class LessonFilesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun pack(vararg files: Pair<String, String>): File {
        val file = folder.newFile()
        ZipOutputStream(file.outputStream()).use { zip ->
            for ((name, text) in files) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
            }
        }
        return file
    }

    private fun open(file: File) = PackedLesson(FileChannel.open(file.toPath()))

    private fun refused(block: () -> Unit) = assertThrows(LessonException::class.java) { block() }.message

    /** 목록에서 첫 줄의 [at]자리를 [bytes]로 바꿈 */
    private fun File.patch(
        at: Int,
        vararg bytes: Int,
    ) = apply {
        val all = readBytes()
        val entry = (0..all.size - 4).first { all.sliceArray(it until it + 4).contentEquals(byteArrayOf(0x50, 0x4b, 1, 2)) }
        RandomAccessFile(this, "rw").use {
            it.seek(entry + at.toLong())
            it.write(bytes.map(Int::toByte).toByteArray())
        }
    }

    @Test
    fun `the files of a packed lecture are read where they lie`() {
        val long = "가나다라".repeat(100_000)
        open(pack("lesson.json" to "{}", "audio/" to "", "audio/s1.wav" to long, "빈.txt" to "")).use { files ->
            assertEquals("{}", files.open("lesson.json").use { it.reader().readText() })
            assertEquals(long, files.open("./audio//s1.wav").use { it.reader().readText() })
            assertEquals("", files.open("빈.txt").use { it.reader().readText() })
            assertEquals("파일이 없습니다: audio", refused { files.open("audio") })
        }
    }

    @Test
    fun `a name is found with its Hangul whole or taken apart`() {
        val apart = Normalizer.normalize("문서.pdf", Normalizer.Form.NFD)
        open(pack(apart to "x", "그림/$apart" to "y")).use { files ->
            assertEquals('x'.code, files.open("문서.pdf").read())
            // 폴더와 파일의 이름이 서로 다르게 적혀 있음
            assertEquals('y'.code, files.open("그림/문서.pdf").read())
        }
    }

    /** 웹뷰가 동영상의 자리를 옮기려면 크기를 알아야 함 */
    @Test
    fun `the size of a file is known before it is read`() {
        open(pack("a.mp4" to "가나다".repeat(1000))).use { files -> assertEquals(9000L, files.open("a.mp4").use { it.length() }) }
        val file = folder.newFile().apply { writeText("abc") }
        assertEquals(3L, file.inputStream().use { it.length() })
        assertEquals(0L, ByteArray(3).inputStream().length())
    }

    @Test
    fun `no path leads out of the folder`() {
        for (name in listOf("../a", "a/../../b", "/a", "C:/a", "a\\b", "https://a.b/c", "", ".")) {
            refused { lessonPath(name) }
            // 쓰지 않는 파일이어도 열지 않음
            if (name.isNotEmpty()) refused { open(pack("lesson.json" to "{}", name to "")) }
        }
    }

    @Test
    fun `a link in the pack is refused`() {
        assertEquals("강의 파일에 링크가 들어 있습니다: a", refused { open(pack("a" to "x").patch(38, 0, 0, 0xFF, 0xA1)) })
    }

    @Test
    fun `too much in the pack is refused`() {
        val many = pack(*Array(LessonFiles.MOST_FILES + 1) { "$it" to "" })
        assertTrue(refused { open(many) }!!.contains("너무 많습니다"))
        assertEquals(LessonFiles.TOO_BIG, refused { open(pack("a" to "x").patch(24, 1, 0, 0, 0x80)) })
    }

    @Test
    fun `more than the pack says is refused`() {
        open(pack("a" to "xyz").patch(24, 2, 0, 0, 0)).use { files ->
            assertThrows(IOException::class.java) { files.open("a").readBytes() }
        }
    }

    @Test
    fun `what is no pack is refused`() {
        for (text in listOf("", "PK", "x".repeat(100))) refused { open(folder.newFile().apply { writeText(text) }) }
    }
}
