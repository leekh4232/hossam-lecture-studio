package kr.hossam.lecturestudio.android.feature.document.organize

import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File

/**
 * 쪽 정리 상태(S28~S29). 고른 쪽과 잘라낸 쪽은 쪽을 옮겨도 그대로인 번호([ids])로 기억해, 순서를 바꾸거나 실행 취소해도
 * 같은 쪽을 가리킴. 쪽은 ViewModel이 바꾸고 여기서는 고르기만 함. 메인 스레드에서만 씀
 */
@Stable
internal class PageOrganizer {
    /** 「쪽」 모드 */
    var on by mutableStateOf(false)
        private set

    /** 지금 쪽 차례의 번호 */
    var ids by mutableStateOf(emptyList<Int>())
        private set
    private var pickedIds by mutableStateOf(emptySet<Int>())
    private var cutIds by mutableStateOf(emptySet<Int>())

    /** 파일 고르기 창에서 고를 PDF를 넣을 자리 */
    var insertAt: Int? = null

    /** 고른 쪽. 작은 번호부터 */
    val picked: List<Int> get() = pagesOf(pickedIds)

    /** 고른 쪽이 있는지. 고를 때마다가 아니라 답이 바뀔 때만 다시 그리게 함 */
    val hasPicked by derivedStateOf { pickedIds.isNotEmpty() }

    /** 잘라낸 쪽. 붙여넣을 때 옮기고 그 전까지는 제자리에 있음 */
    val cut: List<Int> get() = pagesOf(cutIds)

    /** 자리를 고르지 않고 넣을 때의 자리: 고른 쪽 바로 뒤, 고른 쪽이 없으면 맨 끝 */
    val end: Int get() = picked.lastOrNull()?.let { it + 1 } ?: ids.size

    private fun pagesOf(set: Set<Int>) = if (set.isEmpty()) emptyList() else ids.indices.filter { ids[it] in set }

    fun isPicked(id: Int) = id in pickedIds

    fun isCut(id: Int) = id in cutIds

    fun show(next: Boolean) {
        on = next
        forget()
    }

    fun toggle(id: Int) {
        pickedIds = if (id in pickedIds) pickedIds - id else pickedIds + id
    }

    fun unpick() {
        pickedIds = emptySet()
    }

    fun cut(pages: List<Int>) {
        cutIds = pages.mapTo(HashSet()) { ids[it] }
        unpick()
    }

    /** [page]가 고른 쪽이면 고른 쪽 모두, 아니면 그 쪽만 */
    fun targets(page: Int): List<Int> = picked.takeIf { page in it } ?: listOf(page)

    /** 쪽이 바뀐 뒤 부름. 없어진 쪽은 놓음 */
    fun follow(next: List<Int>) {
        ids = next
        pickedIds = pickedIds intersect next.toSet()
        cutIds = emptySet()
    }

    /** 고른 것과 잘라낸 것을 놓음. 저장하면 쪽의 번호가 바뀌므로 그때도 부름 */
    fun forget() {
        unpick()
        cutIds = emptySet()
    }
}

/** 끼워 넣으려는 PDF가 암호를 물음. [at]은 넣을 자리, [file]은 앱 안에 둔 사본 */
data class InsertRequest(
    val at: Int,
    val file: File,
    val name: String,
    /** 글 복사를 막아 둔 문서라 소유자 암호가 있어야 함 */
    val owner: Boolean = false,
    /** 앞서 넣은 암호가 틀림 */
    val wrong: Boolean = false,
)
