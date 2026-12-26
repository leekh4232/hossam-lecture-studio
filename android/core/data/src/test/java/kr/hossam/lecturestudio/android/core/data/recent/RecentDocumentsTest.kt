package kr.hossam.lecturestudio.android.core.data.recent

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kr.hossam.lecturestudio.android.core.data.AppDatabase
import kr.hossam.lecturestudio.android.core.data.bookmark.Bookmark
import kr.hossam.lecturestudio.android.core.data.bookmark.Bookmarks
import kr.hossam.lecturestudio.android.core.data.files.DocumentFiles
import kr.hossam.lecturestudio.android.core.data.files.FakeDocumentsProvider
import kr.hossam.lecturestudio.android.core.data.files.OpenedFile
import kr.hossam.lecturestudio.android.core.data.files.SharedStorage
import kr.hossam.lecturestudio.android.core.model.PagePosition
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

@RunWith(RobolectricTestRunner::class)
class RecentDocumentsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: AppDatabase
    private lateinit var dao: RecentDao
    private lateinit var recent: RecentDocuments

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        dao = db.recentDao()
        recent = RecentDocuments(dao, DocumentFiles(context.contentResolver, SharedStorage(context, { false }, { emptyList() })))
    }

    @After
    fun tearDown() = db.close()

    private fun uri(name: String) = Uri.parse("content://kr.hossam.lecturestudio.android.test.documents/document/$name")

    private suspend fun open(
        name: String,
        fingerprint: String = "fp-$name",
        at: Long,
        persisted: Boolean = true,
    ): PagePosition? {
        val descriptor = ParcelFileDescriptor.open(folder.newFile(), ParcelFileDescriptor.MODE_READ_ONLY)
        return OpenedFile(uri(name), descriptor, writable = true, displayName = name, size = 10, lastModified = null).use {
            recent.opened(it, fingerprint, persisted, at)
        }
    }

    @Test
    fun newestFirstAndKeepsTwenty() =
        runBlocking {
            val uris = (0..20).map { uri("$it.pdf") }
            uris.forEach { context.contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            (0..20).forEach { open("$it.pdf", at = it.toLong()) }

            val list = recent.list.first()
            assertEquals(RecentDocuments.KEEP, list.size)
            assertEquals("20.pdf", list.first().displayName)
            assertNull(dao.find(uris[0].toString()))
            // 목록에서 빠진 문서의 영구 권한만 돌려줌
            val held =
                context.contentResolver.persistedUriPermissions
                    .map { it.uri }
                    .toSet()
            assertEquals(uris.drop(1).toSet(), held)
        }

    @Test
    fun reopeningKeepsReadingPosition() =
        runBlocking {
            open("a.pdf", at = 1)
            recent.savePosition(uri("a.pdf"), page = 12, offsetInPage = 0.25f, zoom = 2f)
            open("a.pdf", at = 2, persisted = false)

            val row = dao.find(uri("a.pdf").toString())!!
            assertEquals(12, row.page)
            assertEquals(0.25f, row.offsetInPage)
            assertEquals(2f, row.zoom)
            assertEquals(2L, row.openedAt)
            // 앞서 받은 영구 권한은 그대로 있으므로 표시를 내리지 않음
            assertTrue(row.persisted)
        }

    @Test
    fun positionReadsSavedPlaceAndIsNullWhenNotListed() =
        runBlocking {
            assertNull(recent.position(uri("p.pdf")))
            open("p.pdf", at = 1)
            assertEquals(PagePosition(0, 0f, 1f), recent.position(uri("p.pdf")))
            recent.savePosition(uri("p.pdf"), page = 7, offsetInPage = 0.5f, zoom = 1.5f)
            assertEquals(PagePosition(7, 0.5f, 1.5f), recent.position(uri("p.pdf")))
        }

    @Test
    fun movedFileWithSameFingerprintTakesOverRow() =
        runBlocking {
            open("old.pdf", fingerprint = "same", at = 1)
            recent.savePosition(uri("old.pdf"), page = 5, offsetInPage = 0f, zoom = 1f)
            open("new.pdf", fingerprint = "same", at = 2, persisted = false)

            val list = recent.list.first()
            assertEquals(listOf(uri("new.pdf").toString()), list.map { it.uri })
            assertEquals(5, list.single().page)
            assertFalse(list.single().persisted)
        }

    @Test
    fun copyOfTheSameContentKeepsBothRowsAndBookmarks() =
        runBlocking {
            val provider = Robolectric.buildContentProvider(FakeDocumentsProvider::class.java).create(uri("").authority).get()
            for (name in listOf("c1.pdf", "c2.pdf")) {
                val file = folder.newFile(name).apply { writeText("same") }
                provider.docs[name] = FakeDocumentsProvider.Doc(file, flags = null, allowsReadWrite = true)
            }
            val bookmarks = Bookmarks(db.bookmarkDao())
            open("c1.pdf", fingerprint = "same", at = 1)
            recent.savePosition(uri("c1.pdf"), page = 5, offsetInPage = 0f, zoom = 1f)
            bookmarks.put(Bookmark("same", 3, "", createdAt = 1))

            assertNull(open("c2.pdf", fingerprint = "same", at = 2))
            assertEquals(5, dao.find(uri("c1.pdf").toString())!!.page)
            // 한 사본을 고쳐 저장해도 다른 사본의 북마크는 남음
            open("c1.pdf", fingerprint = "changed", at = 3)
            assertEquals(listOf(3), bookmarks.of("same").first().map { it.page })
            assertEquals(listOf(3), bookmarks.of("changed").first().map { it.page })
        }

    @Test
    fun brokenDatabaseStillOpensDocuments() =
        runBlocking {
            open("a.pdf", at = 1)
            db.openHelper.writableDatabase.execSQL("DROP TABLE recent")
            assertNull(open("a.pdf", at = 2))
            assertNull(recent.position(uri("a.pdf")))
            recent.savePosition(uri("a.pdf"), page = 1, offsetInPage = 0f, zoom = 1f)
            recent.remove(uri("a.pdf"))
            recent.letGo(uri("a.pdf").toString())
            assertEquals(emptyList<RecentDocument>(), recent.take(listOf(uri("a.pdf").toString())))
        }

    @Test
    fun removeDeletesRowAndReleasesAccess() =
        runBlocking {
            context.contentResolver.takePersistableUriPermission(uri("x.pdf"), Intent.FLAG_GRANT_READ_URI_PERMISSION)
            open("x.pdf", at = 1)
            recent.remove(uri("x.pdf"))

            assertTrue(recent.list.first().isEmpty())
            assertTrue(context.contentResolver.persistedUriPermissions.isEmpty())
        }

    @Test
    fun takenDocumentsComeBackAsTheyWere() =
        runBlocking {
            val uris = listOf("a.pdf", "b.pdf").map(::uri)
            uris.forEach { context.contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            open("a.pdf", at = 1)
            open("b.pdf", at = 2)
            recent.savePosition(uris[0], page = 5, offsetInPage = 0.5f, zoom = 2f)
            val before = recent.list.first()

            val taken = recent.take(uris.map { it.toString() })
            assertTrue(recent.list.first().isEmpty())
            recent.restore(taken)
            assertEquals(before, recent.list.first())
            assertEquals(2, context.contentResolver.persistedUriPermissions.size)
        }

    @Test
    fun takenDocumentKeepsAccessUntilLetGo() =
        runBlocking {
            val a = uri("a.pdf")
            context.contentResolver.takePersistableUriPermission(a, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            open("a.pdf", at = 1)
            recent.take(listOf(a.toString()))
            assertEquals(listOf(a), context.contentResolver.persistedUriPermissions.map { it.uri })
            recent.letGo(a.toString())
            assertTrue(context.contentResolver.persistedUriPermissions.isEmpty())
        }

    @Test
    fun folderStaysUntilNoDocumentUsesIt() =
        runBlocking {
            val tree = Uri.parse("content://kr.hossam.lecturestudio.android.test.documents/tree/deck")
            context.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            open("a.html", at = 1)
            open("b.html", at = 2)
            recent.saveFolder(uri("a.html"), tree)
            recent.saveFolder(uri("b.html"), tree)
            open("a.html", at = 3)
            assertEquals(tree, recent.folder(uri("a.html")))

            recent.remove(uri("a.html"))
            assertEquals(listOf(tree), context.contentResolver.persistedUriPermissions.map { it.uri })
            recent.remove(uri("b.html"))
            assertTrue(context.contentResolver.persistedUriPermissions.isEmpty())
        }

    @Test
    fun openDocumentKeepsAccessUntilItIsClosed() =
        runBlocking {
            val a = uri("a.pdf")
            context.contentResolver.takePersistableUriPermission(a, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            open("a.pdf", at = 1)
            recent.hold(a.toString())
            recent.remove(a)
            assertEquals(listOf(a), context.contentResolver.persistedUriPermissions.map { it.uri })
            recent.letGo(a.toString())
            assertTrue(context.contentResolver.persistedUriPermissions.isEmpty())
        }

    @Test
    fun closedDocumentStillListedKeepsAccess() =
        runBlocking {
            val a = uri("a.pdf")
            context.contentResolver.takePersistableUriPermission(a, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            open("a.pdf", at = 1)
            recent.hold(a.toString())
            recent.letGo(a.toString())
            assertEquals(listOf(a), context.contentResolver.persistedUriPermissions.map { it.uri })
        }

    @Test
    fun openedReturnsNoPositionOnlyForNewDocument() =
        runBlocking {
            assertNull(open("a.pdf", at = 1))
            assertEquals(PagePosition(0, 0f, 1f), open("a.pdf", at = 2))
            // 옮긴 파일
            assertEquals(PagePosition(0, 0f, 1f), open("b.pdf", fingerprint = "fp-a.pdf", at = 3))
        }

    @Test
    fun bookmarksFollowSavedFileAndKeepItsRow() =
        runBlocking {
            val bookmarks = Bookmarks(db.bookmarkDao())
            open("a.pdf", fingerprint = "before", at = 0)
            bookmarks.put(Bookmark("before", 7, "2장", createdAt = 1))
            bookmarks.put(Bookmark("before", 3, "", createdAt = 2))
            open("a.pdf", fingerprint = "after", at = 0)
            assertEquals(emptyList<Bookmark>(), bookmarks.of("before").first())
            assertEquals(listOf(3, 7), bookmarks.of("after").first().map { it.page })

            // 북마크가 있으면 새것 20개 밖이라 목록에 없어도 북마크 탭에서 열 수 있음
            (1..RecentDocuments.KEEP).forEach { open("$it.pdf", at = it.toLong()) }
            val shown = recent.list.first().map { it.uri }
            assertFalse(uri("a.pdf").toString() in shown)
            assertEquals(
                listOf(uri("a.pdf").toString()),
                bookmarks.all
                    .first()
                    .map { it.uri }
                    .distinct(),
            )
        }

    @Test
    fun replacedBookmarksTouchOnlyThatDocument() =
        runBlocking {
            val bookmarks = Bookmarks(db.bookmarkDao())
            bookmarks.put(Bookmark("a", 3, "", createdAt = 1))
            bookmarks.put(Bookmark("b", 3, "", createdAt = 1))
            bookmarks.replace("a", listOf(Bookmark("old", 5, "2장", createdAt = 2)))
            assertEquals(listOf(Bookmark("a", 5, "2장", createdAt = 2)), bookmarks.of("a").first())
            assertEquals(listOf(3), bookmarks.of("b").first().map { it.page })
        }
}
