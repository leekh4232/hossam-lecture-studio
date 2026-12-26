package kr.hossam.lecturestudio.android.core.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kr.hossam.lecturestudio.android.core.data.draft.Draft
import kr.hossam.lecturestudio.android.core.data.draft.Drafts
import kr.hossam.lecturestudio.android.core.data.save.PendingSave
import kr.hossam.lecturestudio.android.core.data.signature.SignatureDatabase
import kr.hossam.lecturestudio.android.core.data.signature.SignatureRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppDatabaseTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun recordsOfTheFirstVersionAreKept() {
        val file = context.getDatabasePath("lecture-studio.db").apply { parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { old ->
            FIRST_VERSION.forEach(old::execSQL)
            old.execSQL("INSERT INTO drafts VALUES ('10-ab', 5000, 7)")
            old.execSQL("INSERT INTO pending_saves VALUES ('content://a', 3, '/tail')")
            old.execSQL("INSERT INTO signatures VALUES (3, '[]', 30, 10, 5)")
            old.version = 1
        }
        folder.newFolder("10-ab").resolve("log.jsonl").writeText("one\n")

        val signatures = SignatureDatabase.create(context)
        val db = AppDatabase.create(context, signatures.signatureDao())
        try {
            runBlocking {
                val drafts = Drafts(db.draftDao(), folder.root)
                // 자리를 모르는 옛 보관본은 고친 때가 같은 파일의 것으로 봄
                val found = drafts.find("10-ab", "content://a", lastModified = 5400) { true }
                assertEquals(Draft("10-ab", "10-ab", uri = null, lastModified = 5000, savedAt = 7), found)
                assertEquals(listOf("one"), drafts.read(found!!.key))
                assertNull(drafts.find("10-ab", "content://copy", lastModified = 9000) { true })
                val signature = SignatureRow(id = 3, strokes = "[]", width = 30f, height = 10f, savedAt = 5)
                assertEquals(listOf(signature), signatures.signatureDao().observe().first())
                assertEquals(PendingSave("content://a", 3, "/tail", origin = null), db.pendingSaveDao().find("content://a"))
            }
        } finally {
            db.close()
            signatures.close()
        }
        // 서명은 백업에서 빠지는 폴더에만 남음
        assertTrue(context.noBackupFilesDir.resolve("signatures.db").exists())
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { now ->
            now.rawQuery("SELECT name FROM sqlite_master WHERE name = 'signatures'", null).use { assertEquals(0, it.count) }
        }
    }

    private companion object {
        /** 버전 1의 표. 고치지 않음 */
        val FIRST_VERSION =
            listOf(
                "CREATE TABLE `recent` (`uri` TEXT NOT NULL, `displayName` TEXT NOT NULL, `size` INTEGER NOT NULL, " +
                    "`lastModified` INTEGER, `fingerprint` TEXT NOT NULL, `page` INTEGER NOT NULL, `offsetInPage` REAL NOT NULL, " +
                    "`zoom` REAL NOT NULL, `openedAt` INTEGER NOT NULL, `persisted` INTEGER NOT NULL, `folder` TEXT, PRIMARY KEY(`uri`))",
                "CREATE INDEX `index_recent_fingerprint` ON `recent` (`fingerprint`)",
                "CREATE TABLE `pending_saves` (`uri` TEXT NOT NULL, `keep` INTEGER NOT NULL, `path` TEXT NOT NULL, PRIMARY KEY(`uri`))",
                "CREATE TABLE `drafts` (`fingerprint` TEXT NOT NULL, `lastModified` INTEGER, `savedAt` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`fingerprint`))",
                "CREATE TABLE `signatures` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `strokes` TEXT NOT NULL, " +
                    "`width` REAL NOT NULL, `height` REAL NOT NULL, `savedAt` INTEGER NOT NULL)",
                "CREATE TABLE `bookmarks` (`fingerprint` TEXT NOT NULL, `page` INTEGER NOT NULL, `name` TEXT NOT NULL, " +
                    "`createdAt` INTEGER NOT NULL, PRIMARY KEY(`fingerprint`, `page`))",
            )
    }
}
