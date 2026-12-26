package kr.hossam.lecturestudio.android.core.data.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** 고친 강의의 저장. 어느 때 멈춰도 원래 것이 남아야 함 */
class LessonSavingTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun names() = folder.root.list()!!.sorted()

    private fun json(text: String) = folder.newFile("lesson.json").apply { writeText(text) }

    private fun packed(text: String) =
        folder.newFile("강의.lecture").apply {
            ZipOutputStream(outputStream()).use {
                it.putNextEntry(ZipEntry("lesson.json"))
                it.write(text.toByteArray())
                it.putNextEntry(ZipEntry("소리.wav"))
                it.write(ByteArray(5000) { 7 })
            }
        }

    private fun inside(
        file: File,
        name: String,
    ) = ZipFile(file).use { zip -> zip.getInputStream(zip.getEntry(name)).readBytes().decodeToString() }

    private fun save(
        file: File,
        text: String,
        stamp: LessonStamp?,
    ) = (replaceLesson(file, text, stamp) as LessonSaved.Done).stamp

    @Test
    fun `the lesson of a folder is kept as it was before the first edit`() {
        val file = json("처음")
        val once = save(file, "둘째", LessonStamp("처음"))
        assertEquals("둘째", file.readText())
        save(file, "셋째", once)
        assertEquals("셋째", file.readText())
        assertEquals("처음", File(folder.root, "lesson.before-edit.json").readText())
        assertEquals(listOf("lesson.before-edit.json", "lesson.json"), names())
    }

    @Test
    fun `a pack keeps the lesson before the first edit and all else`() {
        val file = packed("처음")
        val once = save(file, "둘째", LessonStamp("처음", file.length(), file.lastModified()))
        save(file, "셋째", once)
        assertEquals("셋째", inside(file, "lesson.json"))
        assertEquals("처음", inside(file, "lesson.before-edit.json"))
        assertEquals("\u0007".repeat(5000), inside(file, "소리.wav"))
        assertEquals(listOf("강의.lecture"), names())
    }

    @Test
    fun `what another program wrote is not written over unasked`() {
        val file = json("처음")
        file.writeText("남이 고침")
        assertEquals(LessonSaved.Changed, replaceLesson(file, "둘째", LessonStamp("처음")))
        assertEquals("남이 고침", file.readText())
        assertEquals(listOf("lesson.json"), names())
        // 고친 때만 달라진 것은 고친 것이 아님
        file.writeText("처음")
        file.setLastModified(1000)
        assertTrue(replaceLesson(file, "둘째", LessonStamp("처음", 1, 1)) is LessonSaved.Done)

        val pack = packed("처음")
        val stamp = LessonStamp("처음", pack.length(), pack.lastModified())
        pack.setLastModified(1000)
        assertEquals(LessonSaved.Changed, replaceLesson(pack, "둘째", stamp))
        assertEquals("처음", inside(pack, "lesson.json"))
        save(pack, "둘째", null)
        assertEquals("둘째", inside(pack, "lesson.json"))
    }

    @Test
    fun `a pack that cannot be written anew stays`() {
        val file = packed("처음")
        val bytes = file.readBytes()
        // 소리의 머리를 깨뜨림
        val at = String(bytes, Charsets.ISO_8859_1).indexOf("PK\u0003\u0004", 10)
        bytes[at] = 0
        file.writeBytes(bytes)
        File(folder.root, ".강의.lecture.남은 것.tmp").writeText("쓰다 만 것")
        assertEquals(LessonSaved.Failed, replaceLesson(file, "둘째", null))
        assertTrue(bytes.contentEquals(file.readBytes()))
        assertEquals(listOf("강의.lecture"), names())
    }

    @Test
    fun `a file with the longest name can be saved`() {
        val file = File(folder.root, "가".repeat(82) + ".lecture")
        packed("처음").renameTo(file)
        save(file, "둘째", null)
        assertEquals("둘째", inside(file, "lesson.json"))
        assertEquals(listOf(file.name), names())
    }

    @Test
    fun `a folder that cannot be written to stays`() {
        val file = json("처음")
        folder.root.setWritable(false)
        try {
            assertEquals(LessonSaved.Failed, replaceLesson(file, "둘째", null))
            assertEquals("처음", file.readText())
        } finally {
            folder.root.setWritable(true)
        }
    }

    @Test
    fun `all of a folder is listed but links out of it`() {
        folder.newFolder("audio", "더")
        File(folder.root, "audio/더/a.wav").writeText("가")
        val outside = File.createTempFile("out", null)
        java.nio.file.Files
            .createSymbolicLink(File(folder.root, "밖").toPath(), outside.toPath())
        json("처음")
        assertEquals(
            setOf(listOf("lesson.json"), listOf("audio", "더", "a.wav")),
            RealFolder(folder.root.canonicalFile).list().toSet(),
        )
        outside.delete()
    }
}
