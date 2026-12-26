package kr.hossam.lecturestudio.android.core.data.files

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kr.hossam.lecturestudio.android.core.model.lesson.LessonFiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** 저장 창에서 고른 파일에 묶기 */
@RunWith(RobolectricTestRunner::class)
class LessonSaveAsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val provider = Robolectric.buildContentProvider(FakeDocumentsProvider::class.java).create("kr.hossam.lessons").get()

    private fun uriOf(file: File): Uri {
        provider.docs[file.name] = FakeDocumentsProvider.Doc(file, flags = null, allowsReadWrite = true)
        return Uri.parse("content://kr.hossam.lessons/document/${file.name}")
    }

    /** 파일이 [count]개인 묶음을 고쳐, 이미 있는 [target]에 저장함 */
    private fun saveAs(
        count: Int,
        target: File,
    ): Boolean {
        val from = folder.newFile("$count.lecture")
        ZipOutputStream(from.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry(LessonFiles.LESSON))
            zip.write("처음".toByteArray())
            repeat(count - 1) { zip.putNextEntry(ZipEntry("$it")) }
        }
        val storage = SharedStorage(context, { false }, { emptyList() })
        val saving = LessonSaving(DocumentFiles(context.contentResolver, storage), storage)
        return saving.saveAs(uriOf(from), picked = null, "둘째", uriOf(target), File(folder.root, "work"))
    }

    @Test
    fun `a pack over the limit is refused before the picked file is touched`() {
        val target = folder.newFile("고른 것.lecture").apply { writeText("앞의 것") }
        // 원래 강의를 함께 남기면 파일 하나가 늘어 상한을 넘음
        assertFalse(saveAs(LessonFiles.MOST_FILES, target))
        assertEquals("앞의 것", target.readText())
        assertTrue(saveAs(2, target))
        ZipFile(target).use { zip ->
            assertEquals("둘째", zip.getInputStream(zip.getEntry(LessonFiles.LESSON)).readBytes().decodeToString())
        }
    }
}
