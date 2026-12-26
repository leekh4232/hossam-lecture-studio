package kr.hossam.lecturestudio.android.feature.document

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kr.hossam.lecturestudio.android.core.data.files.COPY_FOLDER
import kr.hossam.lecturestudio.android.feature.document.look.OpenTab

/** 탭 하나에 연 문서를 앱이 다루는 모양. PDF와 웹뷰 문서가 같음 */
interface TabDocument {
    /** 파일 이름. 아직 읽지 못했으면 빈 글 */
    val names: Flow<String>

    /** 따르는 파일의 주소. 넘겨받은 주소로 열었다가 실제 파일을 찾거나 새 파일에 저장하면 문서를 닫지 않은 채 바뀜 */
    val addresses: Flow<String> get() = emptyFlow()

    /** 열 수 없는 문서인지 */
    val failed: Boolean

    /** 연 파일의 지문. 주소가 달라도 같은 파일인지 볼 때 씀. 읽기 전이면 null */
    val fingerprint: String?

    /** 닫기 전에 묻거나 기다릴 것이 있는지 */
    val asksOnLeave: Boolean

    /** 지금 앱이 꺼지면 되살리지 못할 판서나 변경이 있는지 */
    val losesMarks: Boolean

    /** 문서를 떠남. 물을 것이 있으면 물은 뒤 [DocumentHost.onLeave]로 감. [to]는 이어서 열 문서, 없으면 닫기만 함 */
    fun leave(to: String?)

    /** 화면에 없는 동안 메모리를 비울 수 있는지. 되살릴 수 없는 것이 있거나 이미 비웠으면 거짓 */
    val canRest: Boolean get() = false

    /** 되살릴 것을 옮겨 두고 메모리를 비움. 화면에 없고 [canRest]일 때 부름 */
    fun rest() = Unit

    /** 다시 보이기 바로 전. [rest]로 비운 것을 되살림 */
    fun wake() = Unit

    /** 화면을 떼면 안 되는 일(저장, 내보내기)이 끝나기를 기다림 */
    suspend fun awaitIdle()

    /** 저장한 파일의 쪽 번호 [page]로 감 */
    fun showPage(page: Int) = Unit
}

/** 문서 화면이 앱에 시키는 일과, 앱이 문서 화면의 막대에 넣는 것. PDF와 웹뷰 문서가 같음 */
class DocumentHost(
    /** 저장하지 않은 변경을 물은 뒤에 부름(이어서 열 문서, 없으면 닫기) */
    val onLeave: (String?) -> Unit,
    /** 원래 자리에 쓸 수 없어 [COPY_FOLDER]에 이 이름으로 사본을 저장함 */
    val onCopied: (String) -> Unit,
    /** S25 「다시 찾기」: 파일을 고르게 하고, 고른 문서가 이 화면을 바꿈 */
    val onPickFile: () -> Unit,
    /** 이 화면 위에 설정을 엶. 돌아오면 문서는 그대로임 */
    val onSettings: () -> Unit,
    /** 이 화면 위에 「불편한 점 보내기」를 엶 */
    val onFeedback: () -> Unit,
    /** 문서를 닫지 않고 첫 화면으로 감. null이면 뒤로 갈 때 문서를 닫음 */
    val onHome: (() -> Unit)?,
    /** 열린 문서 모두 */
    val tabs: List<OpenTab>,
    /** 탭 줄을 민 자리와, 한 줄 정리의 도구 줄을 접었는지. 탭을 바꿔도 지키게 앱이 들고 있음 */
    val tabScroll: LazyListState,
    val folded: MutableState<Boolean>,
    /** 녹화 단추. 발표 모드의 도구 막대와 전체 페이지 모드에도 둠 */
    val record: @Composable () -> Unit,
    /** 「더 보기」의 「화면 녹화」. 메뉴를 닫는 함수를 받음 */
    val recordItem: @Composable (close: () -> Unit) -> Unit,
)
