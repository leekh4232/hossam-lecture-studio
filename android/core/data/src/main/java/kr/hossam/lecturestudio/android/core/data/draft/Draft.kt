package kr.hossam.lecturestudio.android.core.data.draft

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import java.security.MessageDigest

/** 저장하지 않은 변경의 임시 보관 한 줄(DESIGN 「앱 안에 두는 것」의 `drafts`). 변경 자체는 [Drafts]의 기록 파일에 있음 */
@Entity(tableName = "drafts")
data class Draft(
    /** 기록을 둔 폴더의 이름([keyOf]). 자리를 적지 않던 옛 보관본은 지문 */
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
        /** [uri]에 있는, 지문이 [fingerprint]인 파일의 보관 이름 */
        fun keyOf(
            fingerprint: String,
            uri: String,
        ): String {
            val place = MessageDigest.getInstance("SHA-256").digest(uri.toByteArray()).toHexString()
            return "$fingerprint-${place.take(PLACE_LETTERS)}"
        }

        private const val PLACE_LETTERS = 16
    }
}

@Dao
interface DraftDao {
    /** 새것부터 */
    @Query("SELECT * FROM drafts WHERE fingerprint = :fingerprint ORDER BY savedAt DESC")
    suspend fun of(fingerprint: String): List<Draft>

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

    @Query("DELETE FROM drafts WHERE `key` = :key")
    suspend fun delete(key: String)
}
