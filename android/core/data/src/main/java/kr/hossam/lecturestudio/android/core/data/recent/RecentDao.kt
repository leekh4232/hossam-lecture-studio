package kr.hossam.lecturestudio.android.core.data.recent

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
abstract class RecentDao {
    @Query("SELECT * FROM recent ORDER BY openedAt DESC LIMIT :limit")
    abstract fun observe(limit: Int): Flow<List<RecentDocument>>

    @Query("SELECT * FROM recent WHERE uri = :uri")
    abstract suspend fun find(uri: String): RecentDocument?

    /** 지문이 같은 다른 자리의 줄. 새것부터 */
    @Query("SELECT * FROM recent WHERE fingerprint = :fingerprint AND uri != :uri ORDER BY openedAt DESC")
    abstract suspend fun findOthers(
        fingerprint: String,
        uri: String,
    ): List<RecentDocument>

    @Upsert
    abstract suspend fun upsert(document: RecentDocument)

    @Query("SELECT * FROM recent WHERE uri IN (:uris)")
    abstract suspend fun find(uris: List<String>): List<RecentDocument>

    /** 그 사이에 다시 연 문서는 새 줄을 그대로 둠 */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun putBack(documents: List<RecentDocument>)

    @Query("DELETE FROM recent WHERE uri IN (:uris)")
    abstract suspend fun delete(uris: List<String>)

    @Query("UPDATE recent SET page = :page, offsetInPage = :offsetInPage, zoom = :zoom WHERE uri = :uri")
    abstract suspend fun updatePosition(
        uri: String,
        page: Int,
        offsetInPage: Float,
        zoom: Float,
    )

    /** [page] 위끝을 읽던 자리로 둠. 확대는 그대로 */
    @Query("UPDATE recent SET page = :page, offsetInPage = 0 WHERE uri = :uri")
    abstract suspend fun updatePage(
        uri: String,
        page: Int,
    )

    @Query("UPDATE recent SET folder = :folder WHERE uri = :uri")
    abstract suspend fun updateFolder(
        uri: String,
        folder: String,
    )

    @Query("SELECT DISTINCT folder FROM recent WHERE folder IS NOT NULL")
    abstract suspend fun folders(): List<String>

    /** 새것 [keep]개 밖의 문서. 북마크가 있는 문서는 새것 [keepBookmarked]개 안이면 남김 */
    @Query(
        "SELECT uri FROM recent WHERE uri NOT IN (SELECT uri FROM recent ORDER BY openedAt DESC LIMIT :keep) " +
            "AND (fingerprint NOT IN (SELECT fingerprint FROM bookmarks) " +
            "OR uri NOT IN (SELECT uri FROM recent ORDER BY openedAt DESC LIMIT :keepBookmarked))",
    )
    abstract suspend fun urisBeyond(
        keep: Int,
        keepBookmarked: Int,
    ): List<String>

    @Query("INSERT OR REPLACE INTO bookmarks SELECT :to, page, name, createdAt FROM bookmarks WHERE fingerprint = :from")
    abstract suspend fun copyBookmarks(
        from: String,
        to: String,
    )

    @Query("DELETE FROM bookmarks WHERE fingerprint = :fingerprint")
    abstract suspend fun deleteBookmarks(fingerprint: String)

    /**
     * 연 문서를 넣고 목록에서 빠진 URI를 돌려줌(영구 권한을 돌려주도록).
     * [movedFrom]은 이 파일이 옮겨 오기 전의 URI로, 그 줄의 URI를 바꿈. 읽던 자리는 이어받고, 저장해서 지문이 바뀐 문서의
     * 북마크는 새 지문으로 옮김. 옛 지문의 파일이 다른 자리에 또 있으면(내용이 같은 사본) 그 북마크도 남김
     */
    @Transaction
    open suspend fun recordOpened(
        opened: RecentDocument,
        movedFrom: String?,
        keep: Int,
        keepBookmarked: Int,
    ): List<String> {
        val sameUri = find(opened.uri)
        val moved = if (sameUri == null) movedFrom?.let { find(it) } else null
        val previous = sameUri ?: moved
        if (sameUri != null && sameUri.fingerprint != opened.fingerprint) {
            copyBookmarks(sameUri.fingerprint, opened.fingerprint)
            if (findOthers(sameUri.fingerprint, opened.uri).isEmpty()) deleteBookmarks(sameUri.fingerprint)
        }
        val dropped = listOfNotNull(moved?.uri)
        if (dropped.isNotEmpty()) delete(dropped)
        upsert(
            if (previous == null) {
                opened
            } else {
                opened.copy(
                    page = previous.page,
                    offsetInPage = previous.offsetInPage,
                    zoom = previous.zoom,
                    persisted = opened.persisted || sameUri?.persisted == true,
                    folder = previous.folder,
                )
            },
        )
        val evicted = urisBeyond(keep, keepBookmarked)
        if (evicted.isNotEmpty()) delete(evicted)
        return dropped + evicted
    }
}
