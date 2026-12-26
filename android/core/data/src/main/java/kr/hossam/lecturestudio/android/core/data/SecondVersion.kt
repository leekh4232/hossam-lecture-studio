package kr.hossam.lecturestudio.android.core.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kr.hossam.lecturestudio.android.core.data.signature.SignatureDao
import kr.hossam.lecturestudio.android.core.data.signature.moveSignatures

/**
 * 서명을 [signatures]로 옮기고, 임시 보관에 파일의 자리를, 끝나지 않은 저장에 원래 파일의 지문을 더함.
 * 옛 보관본은 지문이 폴더 이름이고 자리는 모름
 */
internal class SecondVersion(
    private val signatures: SignatureDao,
) : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        moveSignatures(db, signatures)
        db.execSQL(
            "CREATE TABLE `drafts_new` (`key` TEXT NOT NULL, `fingerprint` TEXT NOT NULL, `uri` TEXT, " +
                "`lastModified` INTEGER, `savedAt` INTEGER NOT NULL, PRIMARY KEY(`key`))",
        )
        db.execSQL("INSERT INTO `drafts_new` SELECT `fingerprint`, `fingerprint`, NULL, `lastModified`, `savedAt` FROM `drafts`")
        db.execSQL("DROP TABLE `drafts`")
        db.execSQL("ALTER TABLE `drafts_new` RENAME TO `drafts`")
        db.execSQL("ALTER TABLE `pending_saves` ADD COLUMN `origin` TEXT")
    }
}
