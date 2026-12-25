package kr.hossam.lecturestudio.android.core.data.bookmark

import kotlinx.coroutines.flow.Flow
import kr.hossam.lecturestudio.android.core.data.Kept

/** 문서마다의 북마크. 앱 안에만 두고 파일에 넣지 않음. 저장해서 지문이 바뀌면 `RecentDao`가 새 지문으로 옮김 */
class Bookmarks(
    private val dao: BookmarkDao,
) {
    /** 최근에 연 문서부터 쪽 차례로 */
    val all: Flow<List<BookmarkedPage>> = dao.observeAll()

    /** 쪽 차례로 */
    fun of(fingerprint: String): Flow<List<Bookmark>> = dao.observe(fingerprint)

    suspend fun put(bookmark: Bookmark) = dao.put(bookmark)

    suspend fun delete(bookmark: Bookmark) = dao.delete(bookmark.fingerprint, bookmark.page)

    suspend fun deleteAll() = dao.deleteAll()

    suspend fun kept(): Kept = dao.kept()

    /** [fingerprint] 문서의 북마크를 모두 [bookmarks]로 바꿈. 쪽을 바꿔 저장했거나 새 파일로 저장했을 때 씀 */
    suspend fun replace(
        fingerprint: String,
        bookmarks: List<Bookmark>,
    ) = dao.replace(fingerprint, bookmarks.map { it.copy(fingerprint = fingerprint) })
}
