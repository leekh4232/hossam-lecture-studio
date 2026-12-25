package kr.hossam.lecturestudio.android.engine.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kr.hossam.lecturestudio.android.core.model.NotePage

/**
 * 쪽을 바꾸는 명령 하나(ARCHITECTURE 「쪽 정리」). 실행 취소 한 단계이고, 다시 저장할 때 파일 전체를 새로 씀.
 * 쪽 번호는 0부터이고 목록은 작은 번호부터 한 번씩만 둠. 넣을 자리 `at`은 그 번호의 쪽 앞이고, 쪽 수와 같으면 맨 끝
 */
@Serializable
sealed interface PageCommand : DocumentCommand {
    /** 빈 쪽. 크기는 바로 앞 쪽이 보이는 크기이고, 맨 앞이면 첫 쪽 크기 */
    @Serializable
    @SerialName("page_blank")
    data class Blank(
        val at: Int,
    ) : PageCommand

    /** 줄 노트나 플래너 같은 A4 노트 쪽. 문서의 다른 쪽 크기와 상관없음 */
    @Serializable
    @SerialName("page_note")
    data class Note(
        val at: Int,
        val page: NotePage,
    ) : PageCommand

    /** 모든 쪽을 지울 수는 없음 */
    @Serializable
    @SerialName("page_delete")
    data class Delete(
        val pages: List<Int>,
    ) : PageCommand

    /** 시계 방향으로 90° 돌림 */
    @Serializable
    @SerialName("page_rotate")
    data class Rotate(
        val pages: List<Int>,
    ) : PageCommand

    /** [pages]를 [at] 자리로 옮김. [at]은 옮기기 전의 번호로 셈 */
    @Serializable
    @SerialName("page_move")
    data class Move(
        val pages: List<Int>,
        val at: Int,
    ) : PageCommand {
        /** 옮긴 뒤 첫 쪽의 번호 */
        val landing get() = at - pages.count { it < at }

        /** 거짓이면 모두 제자리라 할 일이 없음 */
        val moves get() = pages.withIndex().any { (k, page) -> page != landing + k }
    }

    /**
     * 다른 PDF [path]의 모든 쪽. [path]는 앱 안에 둔 사본이고 임시 보관 기록과 함께 지움.
     * [password]는 기록에 남기지 않음(DESIGN 「보안」)
     */
    @Serializable
    @SerialName("page_insert")
    data class Insert(
        val at: Int,
        val path: String,
        @Transient val password: String? = null,
    ) : PageCommand
}

/** 끼워 넣을 PDF를 열어 본 결과 */
sealed interface InsertCheck {
    /** [locked]면 여는 데 암호가 있어야 함. [leavesOut]이면 함께 옮기지 않는 양식 칸이나 안쪽 링크가 있음 */
    data class Ready(
        val locked: Boolean,
        val leavesOut: Boolean,
    ) : InsertCheck

    /** 열기 암호가 없거나 틀림 */
    data object NeedsPassword : InsertCheck

    /** 글 복사를 막아 두어 소유자 암호가 있어야 함(원본 주인 결정 2026-12-18) */
    data object NeedsOwner : InsertCheck

    /** 깨졌거나 PDF가 아님 */
    data object Broken : InsertCheck
}
