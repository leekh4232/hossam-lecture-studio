package kr.hossam.lecturestudio.android.core.data.bookmark

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import kr.hossam.lecturestudio.android.core.data.Kept

/** 북마크 한 줄(DESIGN 「앱 안에 두는 것」의 `bookmarks`). 쪽마다 하나 */
@Entity(tableName = "bookmarks", primaryKeys = ["fingerprint", "page"])
data class Bookmark(
    val fingerprint: String,
    /** 0부터 */
    val page: Int,
    /** 비었으면 쪽 번호만 보임 */
    val name: String,
    val createdAt: Long,
)

/** 첫 화면 북마크 탭의 한 줄. 최근 목록에 있는 문서의 북마크만 있음 */
data class BookmarkedPage(
    val uri: String,
    val displayName: String,
    val page: Int,
    val name: String,
)

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks WHERE fingerprint = :fingerprint ORDER BY page")
    fun observe(fingerprint: String): Flow<List<Bookmark>>

    @Query(
        "SELECT r.uri AS uri, r.displayName AS displayName, b.page AS page, b.name AS name " +
            "FROM bookmarks b JOIN recent r ON r.fingerprint = b.fingerprint ORDER BY r.openedAt DESC, r.uri, b.page",
    )
    fun observeAll(): Flow<List<BookmarkedPage>>

    @Upsert
    suspend fun put(bookmark: Bookmark)

    @Query("DELETE FROM bookmarks WHERE fingerprint = :fingerprint AND page = :page")
    suspend fun delete(
        fingerprint: String,
        page: Int,
    )

    @Upsert
    suspend fun put(bookmarks: List<Bookmark>)

    @Query("DELETE FROM bookmarks WHERE fingerprint = :fingerprint")
    suspend fun deleteAll(fingerprint: String)

    @Query("DELETE FROM bookmarks")
    suspend fun deleteAll()

    // 글은 UTF-8 바이트 수, 쪽과 때는 8바이트로 침
    @Query(
        "SELECT COUNT(*) AS count, " +
            "COALESCE(SUM(LENGTH(CAST(fingerprint AS BLOB)) + LENGTH(CAST(name AS BLOB)) + 16), 0) AS bytes FROM bookmarks",
    )
    suspend fun kept(): Kept

    @Transaction
    suspend fun replace(
        fingerprint: String,
        bookmarks: List<Bookmark>,
    ) {
        deleteAll(fingerprint)
        put(bookmarks)
    }
}
