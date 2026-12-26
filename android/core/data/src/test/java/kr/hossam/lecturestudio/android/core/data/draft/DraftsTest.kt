package kr.hossam.lecturestudio.android.core.data.draft

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import kr.hossam.lecturestudio.android.core.data.AppDatabase
import kr.hossam.lecturestudio.android.core.data.Kept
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
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DraftsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var db: AppDatabase
    private lateinit var drafts: Drafts

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java).build()
        drafts = Drafts(db.draftDao(), folder.root, limit = 10)
    }

    @After
    fun tearDown() = db.close()

    private fun draft(
        name: String,
        lastModified: Long?,
        savedAt: Long,
    ) = Draft(key = name, fingerprint = name, uri = "content://$name", lastModified, savedAt)

    private suspend fun find(
        name: String,
        uri: String = "content://$name",
        lastModified: Long? = null,
        isElsewhere: Boolean = false,
    ) = drafts.find(name, uri, lastModified) { isElsewhere }

    @Test
    fun copyOfTheSameContentKeepsItsOwnDraft() =
        runBlocking {
            val first = draft("a", lastModified = 1_000, savedAt = 10)
            val second = first.copy(key = Draft.keyOf("a", "content://copy"), uri = "content://copy", savedAt = 5)
            drafts.append(first, "one")
            // 내용이 같은 다른 파일이 그대로 있으면 그 보관본을 묻지도 지우지도 않음
            assertNull(find("a", uri = "content://copy", isElsewhere = true))
            drafts.append(second, "two")
            assertEquals(second, find("a", uri = "content://copy", isElsewhere = true))
            assertEquals(first, find("a", isElsewhere = true))
            drafts.delete(second.key)
            assertEquals(listOf("one"), drafts.read("a"))
        }

    @Test
    fun movedFileFindsItsDraft() =
        runBlocking {
            val before = draft("a", lastModified = 1_000, savedAt = 10)
            drafts.append(before, "one")
            assertEquals(before, find("a", uri = "content://moved", lastModified = 1_500))
            // 고친 때가 달라 되살릴 수 없으면 버리기만 물을 수 있으므로 내주지 않음
            assertNull(find("a", uri = "content://moved", lastModified = 9_000))
            drafts.place("a", "content://moved", lastModified = 9_000)
            assertEquals(
                before.copy(uri = "content://moved", lastModified = 9_000),
                find("a", uri = "content://moved", lastModified = 9_000),
            )
        }

    @Test
    fun finishedSaveForgetsEveryDraftOfThatPlace() =
        runBlocking {
            drafts.append(draft("a", lastModified = null, savedAt = 10), "one")
            drafts.append(draft("b", lastModified = null, savedAt = 10), "two")
            drafts.deleteAt("content://a")
            assertNull(find("a"))
            assertEquals(listOf("two"), drafts.read("b"))
        }

    @Test
    fun brokenDatabaseStopsKeepingInsteadOfTheApp() =
        runBlocking {
            db.openHelper.writableDatabase.execSQL("DROP TABLE drafts")
            assertFalse(drafts.append(draft("a", lastModified = null, savedAt = 10), "one"))
            assertNull(find("a"))
            drafts.delete("a")
            assertEquals(emptyList<String>(), drafts.read("a"))
        }

    @Test
    fun keepsLinesInOrderAndLastTime() =
        runBlocking {
            drafts.append(draft("a", lastModified = 1, savedAt = 10), "one")
            drafts.append(draft("a", lastModified = 1, savedAt = 20), "two")
            assertEquals(listOf("one", "two"), drafts.read("a"))
            assertEquals(draft("a", lastModified = 1, savedAt = 20), find("a"))
            assertNull(find("b"))
        }

    @Test
    fun comparesTimeInSeconds() {
        val draft = draft("a", lastModified = 1_798_263_195_000, savedAt = 10)
        assertTrue(draft.sameTime(1_798_263_195_044))
        assertTrue(draft.sameTime(null))
        assertTrue(draft.copy(lastModified = null).sameTime(5))
        assertFalse(draft.sameTime(1_798_263_196_000))
    }

    @Test
    fun deleteForgetsEverything() =
        runBlocking {
            drafts.append(draft("a", lastModified = null, savedAt = 10), "one")
            drafts.delete("a")
            assertNull(find("a"))
            assertEquals(emptyList<String>(), drafts.read("a"))
        }

    @Test
    fun refusesLineOverLimit() =
        runBlocking {
            assertTrue(drafts.append(draft("a", lastModified = null, savedAt = 10), "12345"))
            assertFalse(drafts.append(draft("a", lastModified = null, savedAt = 20), "123456"))
            assertEquals(listOf("12345"), drafts.read("a"))
        }

    @Test
    fun cutKeepsFirstLinesAndFiles() =
        runBlocking {
            val draft = draft("a", lastModified = null, savedAt = 10)
            val inserted = drafts.newFile("a").apply { writeText("x") }
            listOf("1", "2", "3").forEach { drafts.append(draft, it) }
            drafts.cut("a", 1)
            drafts.append(draft, "4")
            assertEquals(listOf("1", "4"), drafts.read("a"))
            assertTrue(inserted.exists())
            drafts.delete("a")
            assertFalse(inserted.exists())
        }

    @Test
    fun insertedFilesCountTowardsLimit() =
        runBlocking {
            drafts.newFile("a").writeText("12345678")
            assertFalse(drafts.append(draft("a", lastModified = null, savedAt = 10), "one"))
        }

    @Test
    fun deletingAllKeepsTheOpenDocument() =
        runBlocking {
            for (fingerprint in listOf("a", "b")) drafts.append(draft(fingerprint, lastModified = null, savedAt = 10), "one")
            assertEquals(Kept(count = 2, bytes = 8), drafts.kept())
            drafts.hold("a")
            drafts.deleteAll()
            assertEquals(listOf("one"), drafts.read("a"))
            assertNull(find("b"))
            drafts.release("a")
            drafts.deleteAll()
            assertEquals(Kept(count = 0, bytes = 0), drafts.kept())
        }

    @Test
    fun deletingTheLogKeepsInsertedFiles() =
        runBlocking {
            val inserted = drafts.newFile("a").apply { writeText("x") }
            drafts.append(draft("a", lastModified = null, savedAt = 10), "one")
            drafts.deleteLog("a")
            assertNull(find("a"))
            assertEquals(emptyList<String>(), drafts.read("a"))
            assertTrue(inserted.exists())
        }
}
