package kr.hossam.lecturestudio.android.core.data.signature

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import kr.hossam.lecturestudio.android.core.data.Kept
import kr.hossam.lecturestudio.android.core.model.Pt

/** 저장한 서명(S17). [lines]는 두른 사각형의 왼쪽 위를 0, 0으로 옮긴 것 */
data class Signature(
    val id: Long,
    val lines: List<List<Pt>>,
    val width: Float,
    val height: Float,
)

@Entity(tableName = "signatures")
data class SignatureRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** 선의 점 배열(JSON) */
    val strokes: String,
    val width: Float,
    val height: Float,
    val savedAt: Long,
)

@Dao
interface SignatureDao {
    @Query("SELECT * FROM signatures ORDER BY savedAt DESC, id DESC")
    fun observe(): Flow<List<SignatureRow>>

    @Insert
    suspend fun add(signature: SignatureRow): Long

    /** 메인 스레드가 아닌 데서 부름 */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun put(signatures: List<SignatureRow>)

    @Query("DELETE FROM signatures WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM signatures")
    suspend fun deleteAll()

    // 폭, 높이, 때는 8바이트로 침
    @Query("SELECT COUNT(*) AS count, COALESCE(SUM(LENGTH(CAST(strokes AS BLOB)) + 24), 0) AS bytes FROM signatures")
    suspend fun kept(): Kept
}
