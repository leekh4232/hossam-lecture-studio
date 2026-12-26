package kr.hossam.lecturestudio.android.core.data.recent

import android.graphics.Bitmap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ThumbnailsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val a = "content://docs/document/a.pdf"

    @Test
    fun writeThenDelete() {
        val thumbnails = Thumbnails(folder.root.resolve("thumbnails"))
        assertFalse(thumbnails.fileFor(a).exists())

        thumbnails.write(a, Bitmap.createBitmap(4, 6, Bitmap.Config.ARGB_8888))
        assertTrue(thumbnails.fileFor(a).length() > 0)

        thumbnails.delete(a)
        assertFalse(thumbnails.fileFor(a).exists())
    }

    @Test
    fun failedWriteKeepsTheOldPicture() {
        val thumbnails = Thumbnails(folder.root)
        val picture = Bitmap.createBitmap(4, 6, Bitmap.Config.ARGB_8888)
        thumbnails.write(a, picture)
        val before = thumbnails.fileFor(a).readBytes()
        // 새 그림을 쓸 자리를 막음
        folder.root.resolve(thumbnails.fileFor(a).name + ".part/x").mkdirs()
        thumbnails.write(a, picture)
        assertTrue(before.contentEquals(thumbnails.fileFor(a).readBytes()))
    }

    @Test
    fun fileNameDependsOnlyOnUri() {
        val thumbnails = Thumbnails(folder.root)
        assertEquals(thumbnails.fileFor(a), thumbnails.fileFor(a))
        assertNotEquals(thumbnails.fileFor(a), thumbnails.fileFor("content://docs/document/b.pdf"))
    }
}
