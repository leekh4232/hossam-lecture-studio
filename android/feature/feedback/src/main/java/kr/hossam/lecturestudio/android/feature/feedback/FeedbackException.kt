package kr.hossam.lecturestudio.android.feature.feedback

import androidx.annotation.StringRes

/** 사용자에게 보일 까닭. [arg]는 글의 `%1$s` 자리에 들어감. 토큰과 `device_code`는 넣지 않음 */
internal data class Reason(
    @param:StringRes val text: Int,
    val arg: String = "",
    /** GitHub이 답한 `message` */
    val github: String = "",
)

/** 이슈가 등록되지 않은 까닭 */
internal class FeedbackException(
    val problem: Problem,
    val reason: Reason? = null,
) : Exception()

internal enum class Problem {
    /** 등록되지 않은 것이 확실함 */
    REFUSED,

    /** 등록됐을 수도 있음. 스스로 다시 보내지 않음 */
    UNKNOWN,

    CANCELLED,

    /** 로그인 서버에 닿지 못했거나 잠시 답하지 않음 */
    UNREACHABLE,

    /** 토큰을 더 받지 않음(401) */
    UNAUTHORIZED,
}
