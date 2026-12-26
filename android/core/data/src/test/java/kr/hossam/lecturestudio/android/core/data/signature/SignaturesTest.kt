package kr.hossam.lecturestudio.android.core.data.signature

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kr.hossam.lecturestudio.android.core.data.AppStores
import kr.hossam.lecturestudio.android.core.data.Kept
import kr.hossam.lecturestudio.android.core.data.files.DocumentFiles
import kr.hossam.lecturestudio.android.core.data.files.SharedStorage
import kr.hossam.lecturestudio.android.core.model.Pt
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class SignaturesTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: SignatureDatabase
    private lateinit var signatures: Signatures

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, SignatureDatabase::class.java).build()
        signatures = Signatures(db.signatureDao())
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun keepsLinesFromCornerNewestFirst() =
        runBlocking {
            val line = signatures.save(listOf(listOf(Pt(10f, 20f), Pt(40f, 30f))))
            val dot = signatures.save(listOf(listOf(Pt(5f, 5f), Pt(5f, 5f))))
            assertEquals(listOf(listOf(Pt(0f, 0f), Pt(30f, 10f))), line.lines)
            assertEquals(1f, dot.width, 0f)
            assertEquals(listOf(dot, line), signatures.all.first())
            signatures.delete(dot.id)
            assertEquals(listOf(line), signatures.all.first())
            assertEquals(1, signatures.kept().count)
            signatures.deleteAll()
            assertEquals(Kept(count = 0, bytes = 0), signatures.kept())
        }

    /** 서명은 백업에서 빠지는 폴더에만 있고, 앱 DB에 함께 두던 판의 서명도 그리로 옮김 */
    @Test
    fun signaturesLeaveTheBackedUpDatabase() {
        val stores = { AppStores(context, DocumentFiles(context.contentResolver, SharedStorage(context))) }
        runBlocking { stores().bookmarks.kept() }
        val file = context.getDatabasePath("lecture-studio.db")
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use {
            it.execSQL(
                "CREATE TABLE signatures (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, strokes TEXT NOT NULL, " +
                    "width REAL NOT NULL, height REAL NOT NULL, savedAt INTEGER NOT NULL)",
            )
            it.execSQL("INSERT INTO signatures VALUES (3, '[]', 30, 10, 5)")
            it.version = 1
        }
        runBlocking {
            val moved = stores()
            // 앱 DB를 여는 때 옮김
            moved.bookmarks.kept()
            assertEquals(listOf(Signature(3, emptyList(), 30f, 10f)), moved.signatures.all.first())
        }
        assertTrue(File(context.noBackupFilesDir, "signatures.db").exists())
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("SELECT name FROM sqlite_master WHERE name = 'signatures'", null).use { assertEquals(0, it.count) }
        }
    }
}
