package kr.hossam.lecturestudio.android.core.data.files

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract.Document
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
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

/** 저장 창에서 이미 있는 파일을 골라 강의를 다른 이름으로 저장함 */
@RunWith(RobolectricTestRunner::class)
class LessonSaveAsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var provider: FakeDocumentsProvider
    private lateinit var saving: LessonSaving

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        provider = Robolectric.buildContentProvider(FakeDocumentsProvider::class.java).create(AUTHORITY).get()
        val storage = SharedStorage(context, { false }, { emptyList() })
        saving = LessonSaving(DocumentFiles(context.contentResolver, storage), storage)
    }

    private fun doc(
        name: String,
        content: ByteArray,
    ): Uri {
        val file = folder.newFile(name).apply { writeBytes(content) }
        provider.docs[name] = FakeDocumentsProvider.Doc(file, Document.FLAG_SUPPORTS_WRITE, allowsReadWrite = true)
        return Uri.parse("content://$AUTHORITY/document/$name")
    }

    private fun saveAs(
        from: Uri,
        to: Uri,
    ): Boolean {
        val work = File(folder.root, "work")
        return saving.saveAs(from, null, "새것", to, work).also { assertFalse(work.exists()) }
    }

    @Test
    fun `nothing of a longer file written over is left`() {
        val packed = File(folder.root, "zip")
        ZipOutputStream(packed.outputStream()).use {
            it.putNextEntry(ZipEntry("lesson.json"))
            it.write("처음".toByteArray())
        }
        val old = doc("old.lecture", ByteArray(100_000) { 1 })
        assertTrue(saveAs(doc("from.lecture", packed.readBytes()), old))
        val written = File(folder.root, "old.lecture")
        assertTrue(written.length() < 10_000)
        ZipFile(written).use { zip ->
            assertEquals("새것", zip.getInputStream(zip.getEntry("lesson.json")).readBytes().decodeToString())
        }
    }

    @Test
    fun `a file picked to write over stays as it was when the lecture cannot be read`() {
        val old = doc("old.lecture", "옛것".toByteArray())
        assertFalse(saveAs(doc("broken.lecture", "묶음이 아님".toByteArray()), old))
        assertEquals("옛것", File(folder.root, "old.lecture").readText())
    }

    private companion object {
        const val AUTHORITY = "kr.hossam.test.saveas"
    }
}
