package kr.hossam.lecturestudio.android.engine.api

import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.flow.StateFlow
import kr.hossam.lecturestudio.android.core.model.AppError
import kr.hossam.lecturestudio.android.core.model.FloatRect
import kr.hossam.lecturestudio.android.core.model.IntRect
import kr.hossam.lecturestudio.android.core.model.NotePage
import kr.hossam.lecturestudio.android.core.model.PageSize
import kr.hossam.lecturestudio.android.core.model.lesson.PlaceFinder
import java.io.File

/** 문서 종류 하나를 맡는 엔진(ARCHITECTURE 「문서 종류 확장점」) */
interface DocumentEngine {
    /**
     * 비밀번호가 필요한데 [password]가 null이면 [OpenResult.NeedsPassword]. 그때는 같은 [source]로 다시 부름.
     * 열기 암호가 없는 문서에 소유자 암호를 주면 권한이 풀린 채로 엶
     */
    suspend fun open(
        source: OpenSource,
        password: String?,
        progress: (OpenProgress) -> Unit,
    ): OpenResult

    /** [source] 파일의 메모·판서를 쪽 내용에 그려 넣은 사본을 [target]에 씀. 암호는 원래대로 둠 */
    suspend fun flatten(
        source: File,
        password: String?,
        target: File,
    ): AppError?

    /** [source] 파일에서 [pages]만 남긴 새 PDF를 [target]에 씀. 암호와 권한은 원래대로 둠 */
    suspend fun extract(
        source: File,
        password: String?,
        pages: List<Int>,
        target: File,
    ): AppError?

    /** [source] 파일에서 [pages]만 인쇄할 암호 없는 PDF를 [target]에 씀. [marks]면 메모와 판서도 넣음 */
    suspend fun print(
        source: File,
        password: String?,
        pages: List<Int>,
        marks: Boolean,
        target: File,
    ): AppError?

    /** [source]의 쪽을 다른 문서에 넣을 수 있는지 봄 */
    suspend fun checkInsert(
        source: File,
        password: String?,
    ): InsertCheck

    /** [page] 한 쪽짜리 새 PDF를 [target]에 씀 */
    suspend fun writeNote(
        page: NotePage,
        target: File,
    ): AppError?
}

/** 열 파일. [descriptor]는 부르는 쪽이 닫음. 엔진은 복제해 쓰므로 문서보다 먼저 닫아도 됨 */
class OpenSource(
    val descriptor: ParcelFileDescriptor,
)

/** 열면서 읽은 바이트. 같은 곳을 다시 읽어도 [total]을 넘지 않음 */
data class OpenProgress(
    val read: Long,
    val total: Long,
)

sealed interface OpenResult {
    data class Opened(
        val document: OpenDocument,
    ) : OpenResult

    data object NeedsPassword : OpenResult

    /** [AppError.Lost], [AppError.NotPdf], [AppError.Broken], [AppError.WrongPassword], [AppError.Engine] */
    data class Failed(
        val error: AppError,
    ) : OpenResult
}

interface OpenDocument : AutoCloseable {
    /** [EditableDocument.execute]로 쪽을 바꾸면 함께 바뀜 */
    val pageCount: Int

    /**
     * 연 뒤 크기를 읽은 쪽 수(앞에서부터). 처음에는 1이고, 나머지 쪽은 첫 쪽과 같은 크기로 놓은 채
     * 엔진이 뒤에서 읽어 늘림. 값이 바뀌면 쪽 자리를 다시 셈. [isNote]도 함께 읽음
     */
    val sizesKnown: StateFlow<Int>

    /** 깨진 곳을 엔진이 고쳐서 열었으면 참. 그대로 보여 주기 전에 사용자에게 물음(S25 「고쳐서 열기」) */
    val repaired: Boolean

    val access: Access

    /** 쪽이 줄어든 뒤 옛 번호로 물으면 첫 쪽 크기 */
    fun pageSize(index: Int): PageSize

    /** 앱이 만든 노트나 플래너 쪽인지. 읽기 테마를 따르지 않고 늘 원래 색으로 보임 */
    fun isNote(index: Int): Boolean = false

    /** 쪽을 옮겨도 그대로인 번호. 연 파일에 있던 쪽은 그 파일에서의 쪽 번호이고, 그 뒤에 넣은 쪽은 음수 */
    fun pageId(index: Int): Int = index

    /** 쪽이 시계 방향으로 돌아간 만큼(90도가 1, 0~3). [pageSize]와 판서의 자리는 이만큼 돌린 것임 */
    fun turns(index: Int): Int = 0

    fun renderer(): PageRenderer

    val annotator: Annotator

    val textSelector: TextSelector

    /** 강의 파일의 판서가 가리키는 것을 [page]에서 찾음 */
    fun finder(page: Int): PlaceFinder

    /** 문서에 든 목차를 위에서부터 펼친 것. 없거나 읽지 못하면 빈 목록 */
    suspend fun outline(): List<OutlineItem>

    /** [page]에서 따라갈 수 있는 링크. 없거나 읽지 못하면 빈 목록 */
    suspend fun links(page: Int): List<PageLink>
}

/** 쪽 위의 링크. [area]는 쪽 좌표 */
data class PageLink(
    val area: FloatRect,
    val target: LinkTarget,
)

sealed interface LinkTarget {
    /** 문서 안의 자리. [page]는 0부터, [y]는 쪽 안에서 갈 높이(pt) */
    data class Place(
        val page: Int,
        val y: Float,
    ) : LinkTarget

    /** 웹이나 메일 주소 */
    data class Web(
        val uri: String,
    ) : LinkTarget
}

/** 목차 한 줄. 가장 바깥 줄의 [depth]가 0 */
data class OutlineItem(
    val title: String,
    val depth: Int,
    /** 가는 쪽(0부터). 문서 안의 쪽으로 가지 않으면 null */
    val page: Int?,
    /** 쪽 안에서 갈 높이(pt) */
    val y: Float = 0f,
)

interface PageRenderer {
    /**
     * [page]를 [scale]배(1.0이면 1pt = 1px)로 그린 그림에서 [clip] 부분을 [target]의 왼쪽 위부터 칠함.
     * [target]은 바꿀 수 있는 ARGB_8888 비트맵이고 [clip]보다 작으면 안 됨. 바탕은 흰색. 그렸으면 null, 못 그렸으면 [AppError.Engine].
     * 취소하면 그리던 일을 멈추고 돌아옴. 돌아온 뒤에는 [target]을 다시 써도 됨.
     * [keep]이 거짓이면 이번에 만든 그리기 준비물을 담아 두지 않음(작은 쪽처럼 한 번 그리고 마는 그림)
     */
    suspend fun render(
        page: Int,
        scale: Float,
        clip: IntRect,
        target: Bitmap,
        annots: Boolean,
        keep: Boolean = true,
    ): AppError?

    /** 엔진이 쪽마다 담아 둔 그리기 준비물(PDF는 표시 목록) 가운데 [keep] 밖의 쪽 것을 버림. 메모리가 모자랄 때 부름 */
    fun trim(keep: IntRange)
}
