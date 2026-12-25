package kr.hossam.lecturestudio.android.feature.feedback

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kr.hossam.lecturestudio.android.core.ui.R

internal data class Issue(
    val number: Long,
    val url: String,
)

/** 이슈 본문: 사용자가 쓴 글과 화면에 보여 준 한 줄 [about] */
internal fun issueText(
    body: String,
    about: String,
): String = "${body.trim()}\n\n---\n\n$about".trimStart()

/** 이슈를 등록함. 등록하지 못했거나 알 수 없으면 [FeedbackException] */
internal fun GitHub.register(
    token: String,
    title: String,
    body: String,
    about: String,
): Issue {
    val issue =
        buildJsonObject {
            put("title", title.trim())
            put("body", issueText(body, about))
        }
    val answer =
        try {
            createIssue(token, issue)
        } catch (e: NoAnswer) {
            throw if (e.sent) unknown() else FeedbackException(Problem.REFUSED, Reason(R.string.fb_not_sent))
        }
    // 5xx는 등록한 뒤에 났을 수도 있음
    if (answer.status >= 500) throw unknown()
    if (answer.status in 200..299) return answer.issue() ?: throw unknown()
    throw answer.refusal()
}

private fun unknown() = FeedbackException(Problem.UNKNOWN, Reason(R.string.fb_no_answer))

private fun Answer.issue(): Issue? {
    val number = json.number("number") ?: return null
    val url = json.text("html_url")
    return if (url.startsWith("$GITHUB/")) Issue(number, url) else null
}

private fun Answer.refusal(): FeedbackException {
    if (status == 401) return FeedbackException(Problem.UNAUTHORIZED, Reason(R.string.fb_unauthorized))
    val text =
        when {
            status == 429 || (status == 403 && limited) -> R.string.fb_limited
            status == 403 -> R.string.fb_forbidden
            status == 404 -> R.string.fb_not_found
            status == 410 -> R.string.fb_gone
            status == 422 -> R.string.fb_invalid
            else -> R.string.fb_refused
        }
    return FeedbackException(Problem.REFUSED, Reason(text, "$status", json.text("message").take(MAX_MESSAGE)))
}

private const val MAX_MESSAGE = 300
