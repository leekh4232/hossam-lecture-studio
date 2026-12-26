package kr.hossam.lecturestudio.android.core.data.draft

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import java.util.UUID

/** 저장하지 않은 변경의 임시 보관 한 줄(DESIGN 「앱 안에 두는 것」의 `drafts`). 변경 자체는 [Drafts]의 기록 파일에 있음 */
@Entity(tableName = "drafts")
data class Draft(
    /** 기록을 둔 폴더의 이름([newKey]). 자리를 적지 않던 옛 보관본은 지문 */
    @PrimaryKey val key: String,
    /** 변경하기 전 파일의 지문 */
    val fingerprint: String,
    /** 그 파일의 주소. 내용이 같은 사본을 가름. 옛 보관본은 null */
    val uri: String?,
    /** 변경하기 전 파일의 고친 때. 되살리기 전에 같은 파일인지 한 번 더 봄 */
    val lastModified: Long?,
    val savedAt: Long,
) {
    /**
     * 지문이 같은 파일의 고친 때 [now]가 보관할 때와 같은지. 같은 파일도 시스템 창으로 열면 초까지만, 실제 파일로 열면
     * 1/1000초까지 알려 주므로 초로 견줌. 넘겨받은 주소는 고친 때를 모를 수 있어 그때는 지문만 믿음
     */
    fun sameTime(now: Long?) = lastModified == null || now == null || lastModified / 1000 == now / 1000

    companion object {
        /** 지문이 [fingerprint]인 파일의 새 보관 이름. 같은 자리에 내용이 같은 다른 파일이 올 수 있으므로 자리로 정하지 않음 */
        fun newKey(fingerprint: String) = "$fingerprint-${UUID.randomUUID()}"
    }
}

@Dao
interface DraftDao {
    /** 새것부터 */
    @Query("SELECT * FROM drafts WHERE fingerprint = :fingerprint ORDER BY savedAt DESC")
    suspend fun of(fingerprint: String): List<Draft>

    /** [uri]에서 보관했거나 지문이 [fingerprint]인 것 */
    @Query("SELECT * FROM drafts WHERE uri = :uri OR fingerprint = :fingerprint")
    suspend fun near(
        uri: String,
        fingerprint: String,
    ): List<Draft>

    @Query("SELECT `key` FROM drafts WHERE uri = :uri")
    suspend fun keysAt(uri: String): List<String>

    @Query("SELECT `key` FROM drafts")
    suspend fun keys(): List<String>

    @Upsert
    suspend fun put(draft: Draft)

    @Query("UPDATE drafts SET uri = :uri, lastModified = :lastModified WHERE `key` = :key")
    suspend fun place(
        key: String,
        uri: String,
        lastModified: Long?,
    )

    @Query("UPDATE drafts SET lastModified = :lastModified WHERE uri = :uri")
    suspend fun touch(
        uri: String,
        lastModified: Long?,
    )

    @Query("DELETE FROM drafts WHERE `key` = :key")
    suspend fun delete(key: String)
}
