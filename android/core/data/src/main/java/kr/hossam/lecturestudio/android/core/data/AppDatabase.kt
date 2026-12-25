package kr.hossam.lecturestudio.android.core.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kr.hossam.lecturestudio.android.core.data.bookmark.Bookmark
import kr.hossam.lecturestudio.android.core.data.bookmark.BookmarkDao
import kr.hossam.lecturestudio.android.core.data.draft.Draft
import kr.hossam.lecturestudio.android.core.data.draft.DraftDao
import kr.hossam.lecturestudio.android.core.data.recent.RecentDao
import kr.hossam.lecturestudio.android.core.data.recent.RecentDocument
import kr.hossam.lecturestudio.android.core.data.save.PendingSave
import kr.hossam.lecturestudio.android.core.data.save.PendingSaveDao
import kr.hossam.lecturestudio.android.core.data.signature.SignatureDao
import kr.hossam.lecturestudio.android.core.data.signature.SignatureRow

@Database(
    entities = [RecentDocument::class, PendingSave::class, Draft::class, SignatureRow::class, Bookmark::class],
    version = 4,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun recentDao(): RecentDao

    abstract fun pendingSaveDao(): PendingSaveDao

    abstract fun draftDao(): DraftDao

    abstract fun signatureDao(): SignatureDao

    abstract fun bookmarkDao(): BookmarkDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room
                .databaseBuilder(context, AppDatabase::class.java, "hossam-viewer.db")
                .addMigrations(ADD_SIGNATURES, ADD_BOOKMARKS, ADD_FOLDER)
                .build()

        private val ADD_SIGNATURES =
            object : Migration(1, 2) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `signatures` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                            "`strokes` TEXT NOT NULL, `width` REAL NOT NULL, `height` REAL NOT NULL, `savedAt` INTEGER NOT NULL)",
                    )
                }
            }

        private val ADD_BOOKMARKS =
            object : Migration(2, 3) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `bookmarks` (`fingerprint` TEXT NOT NULL, `page` INTEGER NOT NULL, " +
                            "`name` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`fingerprint`, `page`))",
                    )
                }
            }

        private val ADD_FOLDER =
            object : Migration(3, 4) {
                override fun migrate(db: SupportSQLiteDatabase) = db.execSQL("ALTER TABLE `recent` ADD COLUMN `folder` TEXT")
            }
    }
}
