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
import kr.hossam.lecturestudio.android.core.data.signature.SignaturesOut

@Database(
    entities = [RecentDocument::class, PendingSave::class, Draft::class, Bookmark::class],
    version = 2,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun recentDao(): RecentDao

    abstract fun pendingSaveDao(): PendingSaveDao

    abstract fun draftDao(): DraftDao

    abstract fun bookmarkDao(): BookmarkDao

    companion object {
        /** [signatures]는 예전 판이 이 DB에 함께 둔 서명을 옮길 곳 */
        fun create(
            context: Context,
            signatures: SignatureDao,
        ): AppDatabase =
            Room
                .databaseBuilder(context, AppDatabase::class.java, "lecture-studio.db")
                .addMigrations(SignaturesOut(signatures))
                .build()
    }
}
