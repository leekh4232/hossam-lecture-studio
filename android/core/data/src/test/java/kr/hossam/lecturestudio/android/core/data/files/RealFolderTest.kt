package kr.hossam.lecturestudio.android.core.data.files

import kr.hossam.lecturestudio.android.core.model.lesson.LessonException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files
import java.text.Normalizer

class RealFolderTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val root by lazy { temporary.newFolder("lesson").canonicalFile }
    private val folder by lazy { RealFolder(root) }

    private fun link(
        name: String,
        to: File,
    ) = Files.createSymbolicLink(File(root, name).toPath(), to.toPath())

    @Test
    fun linksInsideTheFolderAreFollowed() {
        File(root, "a.wav").writeText("a")
        link("b.wav", File(root, "a.wav"))
        assertFalse(folder.leadsOut(listOf("b.wav")))
        assertEquals("a", folder.open(listOf("b.wav"))?.use { it.reader().readText() })
    }

    @Test
    fun linksOutOfTheFolderAreRefused() {
        val outside = temporary.newFolder("lesson-2")
        File(outside, "a.wav").writeText("a")
        link("file.wav", File(outside, "a.wav"))
        link("audio", outside)
        for (path in listOf(listOf("file.wav"), listOf("audio", "a.wav"))) {
            assertTrue(folder.leadsOut(path))
            assertNull(folder.open(path))
            val error = assertThrows(LessonException::class.java) { FolderLesson(folder).open(path, path.joinToString("/")) }
            assertTrue(error.message, "링크" in error.message.orEmpty())
        }
    }

    /** 폴더는 모아 적고 파일은 풀어 적은 것처럼 섞여 있어도 찾음 */
    @Test
    fun mixedSpellingsAreFound() {
        val apart = Normalizer.normalize("그림.png", Normalizer.Form.NFD)
        File(root, "자료").mkdir()
        File(root, "자료/$apart").writeText("a")
        assertEquals("a", folder.open(listOf("자료", "그림.png"))?.use { it.reader().readText() })
    }

    @Test
    fun missingFileIsNotALink() {
        assertFalse(folder.leadsOut(listOf("none.wav")))
        val error = assertThrows(LessonException::class.java) { FolderLesson(folder).open(listOf("none.wav"), "none.wav") }
        assertEquals("파일이 없습니다: none.wav", error.message)
    }
}
