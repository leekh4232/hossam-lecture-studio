package kr.hossam.lecturestudio.android.core.data.save

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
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
import org.junit.Assert.assertNull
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
            assertEquals(Replaced.Done, pending.commit(uri, 8, tail) { true })
            assertEquals("original+tail", original.readText())
            assertFalse(tail.exists())
            assertNull(dao.find(uri.toString()))
        }

    @Test
    fun replacesLongerFileWhole() =
        runBlocking {
            assertEquals(Replaced.Done, pending.commit(uri, 0, content("new")) { true })
            assertEquals("new", original.readText())
        }

    @Test
    fun failedCheckRestoresOriginal() =
        runBlocking {
            assertEquals(Replaced.Kept, pending.commit(uri, 8, content("+tail")) { false })
            assertEquals("original", original.readText())
            assertNull(dao.find(uri.toString()))
        }

    @Test
    fun refusedReplaceLeavesNothingBehind() =
        runBlocking {
            val whole = content("new")
            provider.docs["a.pdf"] = FakeDocumentsProvider.Doc(original, null, allowsReadWrite = false)
            // 원래 파일을 건드리지 않았으므로 변경은 문서와 임시 보관에 그대로 있음
            assertEquals(Replaced.Kept, pending.commit(uri, 0, whole) { true })
            assertEquals("original", original.readText())
            assertFalse(whole.exists())
            assertNull(dao.find(uri.toString()))
        }

    @Test
    fun recoverFinishesReplaceStoppedBeforeTheFirstByte() =
        runBlocking {
            val whole = content("whole new")
            val origin = DocumentFiles(context.contentResolver, SharedStorage(context)).fingerprint(uri)
            dao.put(PendingSave(uri.toString(), 0, whole.path, origin))
            // 이번에도 쓸 수 없으면 남겨 두고, 쓸 수 있을 때 끝냄
            provider.docs["a.pdf"] = FakeDocumentsProvider.Doc(original, null, allowsReadWrite = false)
            assertFalse(pending.recover(uri))
            assertTrue(whole.exists())
            provider.docs["a.pdf"] = FakeDocumentsProvider.Doc(original, null, allowsReadWrite = true)
            assertTrue(pending.recover(uri))
            assertEquals("whole new", original.readText())
        }

    @Test
    fun unrecordedSaveDoesNotTouchTheFile() =
        runBlocking {
            db.openHelper.writableDatabase.execSQL("DROP TABLE pending_saves")
            assertEquals(Replaced.Kept, pending.commit(uri, 0, content("new")) { true })
            assertEquals("original", original.readText())
            assertFalse(pending.recover(uri))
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
            assertNull(dao.find(uri.toString()))
        }

    @Test
    fun rescueWritesWholeDocumentToNewFile() =
        runBlocking {
            val copy = folder.newFile("b.pdf")
            provider.docs["b.pdf"] = FakeDocumentsProvider.Doc(copy, Document.FLAG_SUPPORTS_WRITE, allowsReadWrite = true)
            interrupted(8, content("+tail"), written = "original+t")
            ParcelFileDescriptor.open(original, ParcelFileDescriptor.MODE_READ_ONLY).use { opened ->
                // 연 뒤에 지워진 파일
                original.delete()
                provider.docs -= "a.pdf"
                assertTrue(pending.rescue(uri, opened, Uri.parse("content://$AUTHORITY/document/b.pdf")))
            }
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
