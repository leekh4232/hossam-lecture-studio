package kr.hossam.lecturestudio.android.core.data.draft

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert

/** 저장하지 않은 변경의 임시 보관 한 줄(DESIGN 「앱 안에 두는 것」의 `drafts`). 변경 자체는 [Drafts]의 기록 파일에 있음 */
@Entity(tableName = "drafts")
data class Draft(
    /** 변경하기 전 파일의 지문 */
    @PrimaryKey val fingerprint: String,
    /** 변경하기 전 파일의 고친 때. 되살리기 전에 같은 파일인지 한 번 더 봄 */
    val lastModified: Long?,
    val savedAt: Long,
) {
    /**
     * 지문이 같은 파일의 고친 때 [now]가 보관할 때와 같은지. 같은 파일도 시스템 창으로 열면 초까지만, 실제 파일로 열면
     * 1/1000초까지 알려 주므로 초로 견줌. 넘겨받은 주소는 고친 때를 모를 수 있어 그때는 지문만 믿음
     */
    fun sameTime(now: Long?) = lastModified == null || now == null || lastModified / 1000 == now / 1000
}

@Dao
interface DraftDao {
    @Query("SELECT * FROM drafts WHERE fingerprint = :fingerprint")
    suspend fun find(fingerprint: String): Draft?

    @Query("SELECT fingerprint FROM drafts")
    suspend fun fingerprints(): List<String>

    @Upsert
    suspend fun put(draft: Draft)

    @Query("DELETE FROM drafts WHERE fingerprint = :fingerprint")
    suspend fun delete(fingerprint: String)
}
