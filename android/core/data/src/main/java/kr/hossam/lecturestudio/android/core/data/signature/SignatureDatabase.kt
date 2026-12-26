package kr.hossam.lecturestudio.android.core.data.signature

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.File

/** 서명만 두는 DB. 기기 밖으로 나가지 않게 백업과 기기 옮기기에서 빠지는 폴더에 둠 */
@Database(entities = [SignatureRow::class], version = 1, exportSchema = false)
abstract class SignatureDatabase : RoomDatabase() {
    abstract fun signatureDao(): SignatureDao

    companion object {
        fun create(context: Context): SignatureDatabase =
            Room
                .databaseBuilder(context, SignatureDatabase::class.java, File(context.noBackupFilesDir, "signatures.db").path)
                .build()
    }
}

/** 앱 DB에 함께 있던 서명을 [to]로 옮기고 표를 지움. 옮기다 꺼지면 처음부터 다시 하므로 같은 번호로 덮어씀 */
internal class SignaturesOut(
    private val to: SignatureDao,
) : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        val rows =
            db.query("SELECT id, strokes, width, height, savedAt FROM signatures").use {
                buildList {
                    while (it.moveToNext()) {
                        add(SignatureRow(it.getLong(0), it.getString(1), it.getFloat(2), it.getFloat(3), it.getLong(4)))
                    }
                }
            }
        to.put(rows)
        db.execSQL("DROP TABLE signatures")
    }
}
