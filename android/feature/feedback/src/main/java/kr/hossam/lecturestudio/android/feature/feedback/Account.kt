package kr.hossam.lecturestudio.android.feature.feedback

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kr.hossam.lecturestudio.android.core.ui.R

internal enum class SignedIn {
    OUT,
    IN,

    /** 보관하지 못해 앱이 켜져 있는 동안만 */
    MEMORY,
}

/** 때는 1970년부터의 초이고, 끝이 없으면 0. 글로 바꿔도 토큰이 나오지 않게 data class로 두지 않음 */
@Serializable
internal class Tokens(
    val access: String,
    val accessUntil: Long,
    val refresh: String,
    val refreshUntil: Long,
)

/** 브라우저에 넣을 코드와 넣을 곳 */
internal data class LoginCode(
    val code: String,
    val page: String,
)

/** 앱의 GitHub 로그인: 기기 코드로 로그인하고 토큰을 갱신하고 보관함. IO 스레드에서 부름 */
internal class Account(
    private val gitHub: GitHub,
    private val store: TokenStore,
) {
    // 토큰을 바꾸는 동안 잡음. 갱신하면 옛 토큰이 무효가 되므로 한 번에 하나만 함
    private val turn = Any()
    private var tokens: Tokens? = null
    private var unsaved = false

    fun state(): SignedIn =
        synchronized(turn) {
            when {
                unsaved -> SignedIn.MEMORY
                held() != null -> SignedIn.IN
                else -> SignedIn.OUT
            }
        }

    /** 쓸 토큰. 곧 끝나면 갱신함. 로그인해야 하면 null */
    fun token(): String? =
        synchronized(turn) {
            val now = held() ?: return null
            if (isAlive(now.accessUntil, RENEW_EARLY)) return now.access
            val fresh = renew(now)
            keep(fresh)
            fresh?.access
        }

    /** 기기 코드로 로그인함. 받은 코드를 [show]로 알리고 사용자가 브라우저에서 마치기를 기다림 */
    fun signIn(
        sending: Sending,
        show: (LoginCode) -> Unit,
    ): String {
        val asked = now()
        val device = ask("/login/device/code")
        sending.check()
        val code = LoginCode(device.text("user_code"), device.text("verification_uri"))
        val secret = device.text("device_code")
        if (secret.isEmpty() || code.code.isEmpty() || !code.page.startsWith("$GITHUB/")) throw loginFailure(device.text("error"))
        val ends = asked + (device.number("expires_in") ?: DEFAULT_EXPIRY)
        var interval = device.number("interval") ?: DEFAULT_INTERVAL
        show(code)
        while (true) {
            sending.pause(interval)
            if (now() >= ends) throw loginFailure("expired_token")
            val answer =
                try {
                    ask(TOKEN, "device_code" to secret, "grant_type" to DEVICE_GRANT)
                } catch (e: FeedbackException) {
                    if (e.problem != Problem.UNREACHABLE) throw e
                    null
                }
            // 취소한 뒤에 온 토큰은 버림
            sending.check()
            when (val step = nextStep(answer, interval)) {
                is LoginStep.Wait -> interval = step.seconds
                is LoginStep.Done -> {
                    synchronized(turn) { keep(step.tokens) }
                    try {
                        sending.check()
                    } catch (e: FeedbackException) {
                        signOut()
                        throw e
                    }
                    return step.tokens.access
                }
            }
        }
    }

    /** 이 기기에 둔 로그인 정보를 지움. 지우지 못했으면 거짓 */
    fun signOut(): Boolean = synchronized(turn) { keep(null) }

    private fun held(): Tokens? = tokens ?: stored()?.also { tokens = it }

    private fun stored(): Tokens? =
        try {
            store.load()?.let { Json.decodeFromString<Tokens>(it) }
        } catch (_: SerializationException) {
            null
        }

    /** 토큰을 [next]로 바꿈. 보관하지 못한 새 토큰은 앱이 켜져 있는 동안만 두고, 이제 쓸 수 없는 옛것은 지움 */
    private fun keep(next: Tokens?): Boolean {
        val saved = next != null && store.save(Json.encodeToString(next))
        tokens = next
        unsaved = next != null && !saved
        return saved || store.delete()
    }

    /** GitHub이 거절했거나 갱신 토큰도 끝났으면 null. 물어보지 못했으면 옛 토큰을 둔 채 [FeedbackException] */
    private fun renew(old: Tokens): Tokens? {
        if (old.refresh.isEmpty() || !isAlive(old.refreshUntil)) return null
        return ask(TOKEN, "grant_type" to "refresh_token", "refresh_token" to old.refresh).tokens()
    }

    /** 로그인 서버에 물음. GitHub은 실패도 200과 `error`로 답하므로 그대로 돌려줌 */
    private fun ask(
        path: String,
        vararg fields: Pair<String, String>,
    ): JsonObject {
        val answer =
            try {
                gitHub.login(path, mapOf("client_id" to CLIENT_ID, *fields))
            } catch (_: NoAnswer) {
                throw FeedbackException(Problem.UNREACHABLE, Reason(R.string.fb_login_offline))
            }
        val status = answer.status
        if (status == 429 || status >= 500) throw FeedbackException(Problem.UNREACHABLE, Reason(R.string.fb_login_busy, "$status"))
        if (status != 200 && answer.json.text("error").isEmpty()) {
            throw FeedbackException(Problem.REFUSED, Reason(R.string.fb_login_http, "$status"))
        }
        return answer.json
    }

    private companion object {
        /** Hossam 앱이 함께 쓰는 GitHub App. 공개해도 되는 값 */
        const val CLIENT_ID = "Iv23li9tblDqvQfLGF2q"
        const val TOKEN = "/login/oauth/access_token"
        const val DEVICE_GRANT = "urn:ietf:params:oauth:grant-type:device_code"

        /** 끝나기 5분 전부터 갱신함 */
        const val RENEW_EARLY = 300L
        const val DEFAULT_EXPIRY = 900L
        const val DEFAULT_INTERVAL = 5L
    }
}

/** 사용자가 로그인을 마쳤는지 물은 뒤에 할 일 */
internal sealed interface LoginStep {
    class Done(
        val tokens: Tokens,
    ) : LoginStep

    data class Wait(
        val seconds: Long,
    ) : LoginStep
}

/** [answer]가 null이면 닿지 못한 것. 잠깐일 수 있으므로 코드가 끝날 때까지 더 천천히 물음. 그만둘 답이면 [FeedbackException] */
internal fun nextStep(
    answer: JsonObject?,
    interval: Long,
): LoginStep {
    if (answer == null) return LoginStep.Wait(interval + SLOWER)
    answer.tokens()?.let { return LoginStep.Done(it) }
    return when (val error = answer.text("error")) {
        "authorization_pending" -> LoginStep.Wait(interval)
        "slow_down" -> LoginStep.Wait(maxOf(interval + SLOWER, answer.number("interval") ?: 0L))
        else -> throw loginFailure(error)
    }
}

private fun loginFailure(error: String): FeedbackException {
    val reason =
        when (error) {
            "expired_token" -> Reason(R.string.fb_login_expired)
            "access_denied" -> Reason(R.string.fb_login_denied)
            "device_flow_disabled" -> Reason(R.string.fb_login_flow_off)
            "incorrect_client_credentials" -> Reason(R.string.fb_login_client)
            "" -> Reason(R.string.fb_login_failed)
            else -> Reason(R.string.fb_login_failed_as, error)
        }
    return FeedbackException(Problem.REFUSED, reason)
}

/** 토큰이 없는 답(오류)이면 null */
private fun JsonObject.tokens(): Tokens? {
    val until = { key: String -> number(key)?.let { now() + it } ?: 0L }
    val access = text("access_token").ifEmpty { return null }
    return Tokens(access, until("expires_in"), text("refresh_token"), until("refresh_token_expires_in"))
}

private fun now() = System.currentTimeMillis() / 1000

private fun isAlive(
    until: Long,
    early: Long = 0,
) = until == 0L || now() + early < until

/** 닿지 못했거나 천천히 물으라고 할 때 더하는 초 */
private const val SLOWER = 5L
