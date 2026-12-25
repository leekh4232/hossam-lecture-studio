package kr.hossam.lecturestudio.android.engine.api

import kr.hossam.lecturestudio.android.core.model.FloatRect
import kr.hossam.lecturestudio.android.core.model.Pt

/** 쪽의 글 고르기와 찾기(ARCHITECTURE 「목차, 작은 쪽, 찾기, 글 고르기」) */
interface TextSelector {
    /** 문서 권한이 글 복사를 허락하는지 */
    val canCopy: Boolean

    /** [from]과 [to] 사이 글. [words]면 낱말 단위로 넓힘. 글이 없거나 읽지 못하면 null */
    suspend fun select(
        page: Int,
        from: Pt,
        to: Pt,
        words: Boolean,
    ): SelectedText?

    /** [page]에서 [query]가 든 곳마다의 자리. 줄이 바뀌면 자리가 여럿임. 대소문자를 가리지 않음. 읽지 못하면 빈 목록 */
    suspend fun find(
        page: Int,
        query: String,
    ): List<List<FloatRect>>
}

/** 고른 글. [areas]는 줄마다 하나(쪽 좌표)이고 비어 있지 않음 */
data class SelectedText(
    val page: Int,
    val areas: List<FloatRect>,
    val text: String,
)
