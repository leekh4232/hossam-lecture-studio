package kr.hossam.lecturestudio.android.feature.home

import kr.hossam.lecturestudio.android.core.data.bookmark.BookmarkedPage
import kr.hossam.lecturestudio.android.core.data.recent.RecentDocument
import kr.hossam.lecturestudio.android.core.model.DocumentKind
import java.io.File
import java.text.Normalizer
import java.time.Instant
import java.time.ZoneId

/** 최근 카드 하나(S1) */
data class RecentItem(
    val uri: String,
    val name: String,
    /** 읽던 쪽(0부터) */
    val page: Int,
    val openedAt: Long,
    /** 권한이 사라졌거나 파일이 없음. 흐린 카드에 「파일을 찾을 수 없음」 */
    val lost: Boolean,
    /** 영구 권한을 받지 못한 문서. 잃으면 「다시 열려면 파일 열기로 고르세요」 */
    val persisted: Boolean,
    /** 작은 그림 파일. 없으면 null(빈 종이) */
    val thumbnail: File?,
    /** 같은 파일을 다시 쓰면 바뀜. 그림을 다시 읽을 때를 앎 */
    val thumbnailStamp: Long,
) {
    val kind get() = DocumentKind.of(name)
}

data class HomeUiState(
    /** 목록을 처음 읽기 전이면 false. 빈 상태(S3)가 잠깐 비치지 않게 함 */
    val loaded: Boolean = false,
    /** 최근 문서 전체. 비었으면 S3 */
    val items: List<RecentItem> = emptyList(),
    val bookmarks: List<BookmarkedFile> = emptyList(),
)

/** 첫 화면의 탭 */
enum class HomeTab { RECENT, BOOKMARKS }

/** 북마크 탭에서 문서 하나. [pages]는 쪽 차례 */
data class BookmarkedFile(
    val uri: String,
    val name: String,
    val pages: List<BookmarkedPage>,
)

internal fun List<BookmarkedPage>.byFile(): List<BookmarkedFile> =
    groupBy { it.uri }.map { (uri, pages) -> BookmarkedFile(uri, pages.first().displayName, pages) }

internal fun RecentDocument.toItem(
    lost: Boolean,
    thumbnail: File?,
) = RecentItem(uri, displayName, page, openedAt, lost, persisted, thumbnail, thumbnail?.lastModified() ?: 0L)

/** 위 막대 찾기(확정): 최근 목록에서 이름에 [query]가 든 것만. 대소문자와, 맥에서 온 이름처럼 자모가 나뉜 것을 가리지 않음 */
internal fun List<RecentItem>.matching(query: String?): List<RecentItem> {
    val needle = query?.trim().orEmpty().composed()
    return if (needle.isEmpty()) this else filter { it.name.composed().contains(needle, ignoreCase = true) }
}

private fun String.composed() = Normalizer.normalize(this, Normalizer.Form.NFC)

/** [uris] 차례로 고른 카드. 목록에 없는 것은 빠짐 */
internal fun List<RecentItem>.picked(uris: List<String>): List<RecentItem> = uris.mapNotNull { uri -> find { it.uri == uri } }

/** 카드 아래 「12쪽 · 오늘」의 날짜 부분 */
sealed interface OpenedDay {
    data object Today : OpenedDay

    data object Yesterday : OpenedDay

    data class ThisYear(
        val month: Int,
        val day: Int,
    ) : OpenedDay

    data class Earlier(
        val year: Int,
        val month: Int,
        val day: Int,
    ) : OpenedDay
}

internal fun openedDay(
    openedAt: Long,
    now: Long,
    zone: ZoneId,
): OpenedDay {
    val date = Instant.ofEpochMilli(openedAt).atZone(zone).toLocalDate()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    return when {
        date == today -> OpenedDay.Today
        date == today.minusDays(1) -> OpenedDay.Yesterday
        date.year == today.year -> OpenedDay.ThisYear(date.monthValue, date.dayOfMonth)
        else -> OpenedDay.Earlier(date.year, date.monthValue, date.dayOfMonth)
    }
}
