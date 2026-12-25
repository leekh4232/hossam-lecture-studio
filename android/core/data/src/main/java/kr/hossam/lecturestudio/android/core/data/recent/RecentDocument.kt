package kr.hossam.lecturestudio.android.core.data.recent

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** 최근 문서 한 줄(DESIGN 「앱 안에 두는 것」의 `recent`) */
@Entity(tableName = "recent", indices = [Index("fingerprint")])
data class RecentDocument(
    @PrimaryKey val uri: String,
    val displayName: String,
    val size: Long,
    /** 문서 제공자가 알려 주지 않으면 null */
    val lastModified: Long?,
    val fingerprint: String,
    val page: Int = 0,
    /** 쪽 높이 대비 비율 */
    val offsetInPage: Float = 0f,
    /** 폭 맞춤 대비 확대 배율 */
    val zoom: Float = 1f,
    val openedAt: Long,
    /** 영구 권한을 받지 못했으면 false. 목록에 「다시 열려면 파일 열기로 고르세요」 표시 */
    val persisted: Boolean,
    /** 옆 파일을 읽으려고 사용자가 고른 폴더의 URI. html에만 씀 */
    val folder: String? = null,
)
