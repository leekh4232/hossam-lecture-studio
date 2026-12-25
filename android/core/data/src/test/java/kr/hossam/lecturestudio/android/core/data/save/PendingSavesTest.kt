package kr.hossam.lecturestudio.android.core.data.save

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract.Document
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import kr.hossam.lecturestudio.android.core.data.AppDatabase
import kr.hossam.lecturestudio.android.core.data.files.DocumentFiles
import kr.hossam.lecturestudio.android.core.data.files.FakeDocumentsProvider
import kr.hossam.lecturestudio.android.core.data.files.SharedStorage
import org.junit.After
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

@RunWith(RobolectricTestRunner::class)
class PendingSavesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val uri = Uri.parse("content://$AUTHORITY/document/a.pdf")
    private lateinit var provider: FakeDocumentsProvider
    private lateinit var db: AppDatabase
    private lateinit var dao: PendingSaveDao
    private lateinit var pending: PendingSaves
    private lateinit var original: File

    @Before
    fun setUp() {
        provider = Robolectric.buildContentProvider(FakeDocumentsProvider::class.java).create(AUTHORITY).get()
        original = folder.newFile("a.pdf").apply { writeText("original") }
        provider.docs["a.pdf"] = FakeDocumentsProvider.Doc(original, Document.FLAG_SUPPORTS_WRITE, allowsReadWrite = true)
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        dao = db.pendingSaveDao()
        pending = PendingSaves(dao, DocumentFiles(context.contentResolver, SharedStorage(context)), File(folder.root, "saving"))
        runBlocking { pending.clean() }
    }

    @After
    fun tearDown() = db.close()

    private fun content(text: String) = pending.newFile().apply { writeText(text) }

    // 쓰는 도중에 앱이 죽은 것을 흉내 냄
    private suspend fun interrupted(
        keep: Long,
        content: File,
        written: String,
    ) {
        dao.put(PendingSave(uri.toString(), keep, content.path))
        original.writeText(written)
    }

    @Test
    fun appendsAfterOriginalAndForgets() =
        runBlocking {
            val tail = content("+tail")
            assertTrue(pending.commit(uri, 8, tail) { true })
            assertEquals("original+tail", original.readText())
            assertFalse(tail.exists())
            assertFalse(pending.unfinished(uri))
        }

    @Test
    fun replacesLongerFileWhole() =
        runBlocking {
            assertTrue(pending.commit(uri, 0, content("new")) { true })
            assertEquals("new", original.readText())
        }

    @Test
    fun failedCheckRestoresOriginal() =
        runBlocking {
            assertFalse(pending.commit(uri, 8, content("+tail")) { false })
            assertEquals("original", original.readText())
            assertFalse(pending.unfinished(uri))
        }

    @Test
    fun failedReplaceKeepsContentForLater() =
        runBlocking {
            val whole = content("new")
            provider.docs["a.pdf"] = FakeDocumentsProvider.Doc(original, null, allowsReadWrite = false)
            assertFalse(pending.commit(uri, 0, whole) { true })
            assertEquals("original", original.readText())
            assertTrue(whole.exists())
            assertTrue(pending.unfinished(uri))
        }

    @Test
    fun recoverFinishesInterruptedAppend() =
        runBlocking {
            interrupted(8, content("+tail"), written = "original+t")
            assertTrue(pending.recover(uri))
            assertEquals("original+tail", original.readText())
            assertFalse(pending.recover(uri))
        }

    @Test
    fun recoverFinishesInterruptedReplace() =
        runBlocking {
            interrupted(0, content("whole new"), written = "")
            assertTrue(pending.recover(uri))
            assertEquals("whole new", original.readText())
        }

    @Test
    fun recoverLeavesFileChangedByOthers() =
        runBlocking {
            interrupted(8, content("+tail"), written = "original+other")
            assertFalse(pending.recover(uri))
            assertEquals("original+other", original.readText())
            assertFalse(pending.unfinished(uri))
        }

    @Test
    fun rescueWritesWholeDocumentToNewFile() =
        runBlocking {
            val copy = folder.newFile("b.pdf")
            provider.docs["b.pdf"] = FakeDocumentsProvider.Doc(copy, Document.FLAG_SUPPORTS_WRITE, allowsReadWrite = true)
            interrupted(8, content("+tail"), written = "original+t")
            assertTrue(pending.rescue(uri, Uri.parse("content://$AUTHORITY/document/b.pdf")))
            assertEquals("original+tail", copy.readText())
        }

    @Test
    fun cleanKeepsOnlyUnfinishedContent() =
        runBlocking {
            val left = content("left")
            val used = content("used")
            dao.put(PendingSave(uri.toString(), 0, used.path))
            pending.clean()
            assertFalse(left.exists())
            assertTrue(used.exists())
        }

    private companion object {
        const val AUTHORITY = "kr.hossam.lecturestudio.android.test.saves"
    }
}
