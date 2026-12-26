package kr.hossam.lecturestudio.android.core.data.save

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert

/** 원래 파일에 쓰기 시작했지만 끝났는지 모르는 저장. 끝나면 지움 */
@Entity(tableName = "pending_saves")
data class PendingSave(
    @PrimaryKey val uri: String,
    /** 원래 파일에서 그대로 두는 앞부분의 바이트 수. 0이면 파일 전체를 바꿈 */
    val keep: Long,
    /** 그 뒤에 쓸 내용을 다 담은 앱 안 파일 */
    val path: String,
    /** 쓰기 전 원래 파일의 지문. 모르면 null */
    val origin: String? = null,
)

@Dao
interface PendingSaveDao {
    @Query("SELECT * FROM pending_saves WHERE uri = :uri")
    suspend fun find(uri: String): PendingSave?

    @Query("SELECT path FROM pending_saves")
    suspend fun paths(): List<String>

    @Upsert
    suspend fun put(save: PendingSave)

    @Query("DELETE FROM pending_saves WHERE uri = :uri")
    suspend fun delete(uri: String)
}
