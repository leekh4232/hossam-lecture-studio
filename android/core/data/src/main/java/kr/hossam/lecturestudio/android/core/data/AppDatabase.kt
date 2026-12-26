package kr.hossam.lecturestudio.android.core.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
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
    version = 2,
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
                .databaseBuilder(context, AppDatabase::class.java, "lecture-studio.db")
                .addMigrations(PLACES_IN_RECORDS)
                .build()
    }
}
