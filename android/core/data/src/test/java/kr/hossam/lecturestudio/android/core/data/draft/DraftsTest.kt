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

    @Test
    fun keepsLinesInOrderAndLastTime() =
        runBlocking {
            drafts.append(Draft("a", lastModified = 1, savedAt = 10), "one")
            drafts.append(Draft("a", lastModified = 1, savedAt = 20), "two")
            assertEquals(listOf("one", "two"), drafts.read("a"))
            assertEquals(Draft("a", lastModified = 1, savedAt = 20), drafts.find("a"))
            assertNull(drafts.find("b"))
        }

    @Test
    fun comparesTimeInSeconds() {
        val draft = Draft("a", lastModified = 1_798_263_195_000, savedAt = 10)
        assertTrue(draft.sameTime(1_798_263_195_044))
        assertTrue(draft.sameTime(null))
        assertTrue(draft.copy(lastModified = null).sameTime(5))
        assertFalse(draft.sameTime(1_798_263_196_000))
    }

    @Test
    fun deleteForgetsEverything() =
        runBlocking {
            drafts.append(Draft("a", lastModified = null, savedAt = 10), "one")
            drafts.delete("a")
            assertNull(drafts.find("a"))
            assertEquals(emptyList<String>(), drafts.read("a"))
        }

    @Test
    fun refusesLineOverLimit() =
        runBlocking {
            assertTrue(drafts.append(Draft("a", lastModified = null, savedAt = 10), "12345"))
            assertFalse(drafts.append(Draft("a", lastModified = null, savedAt = 20), "123456"))
            assertEquals(listOf("12345"), drafts.read("a"))
        }

    @Test
    fun cutKeepsFirstLinesAndFiles() =
        runBlocking {
            val draft = Draft("a", lastModified = null, savedAt = 10)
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
            assertFalse(drafts.append(Draft("a", lastModified = null, savedAt = 10), "one"))
        }

    @Test
    fun deletingAllKeepsTheOpenDocument() =
        runBlocking {
            for (fingerprint in listOf("a", "b")) drafts.append(Draft(fingerprint, lastModified = null, savedAt = 10), "one")
            assertEquals(Kept(count = 2, bytes = 8), drafts.kept())
            drafts.hold("a")
            drafts.deleteAll()
            assertEquals(listOf("one"), drafts.read("a"))
            assertNull(drafts.find("b"))
            drafts.release("a")
            drafts.deleteAll()
            assertEquals(Kept(count = 0, bytes = 0), drafts.kept())
        }

    @Test
    fun deletingTheLogKeepsInsertedFiles() =
        runBlocking {
            val inserted = drafts.newFile("a").apply { writeText("x") }
            drafts.append(Draft("a", lastModified = null, savedAt = 10), "one")
            drafts.deleteLog("a")
            assertNull(drafts.find("a"))
            assertEquals(emptyList<String>(), drafts.read("a"))
            assertTrue(inserted.exists())
        }
}
