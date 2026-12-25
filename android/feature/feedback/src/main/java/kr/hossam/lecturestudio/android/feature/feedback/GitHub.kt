package kr.hossam.lecturestudio.android.feature.feedback

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import java.io.IOException
import java.net.HttpRetryException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder

internal const val GITHUB = "https://github.com"

internal class Answer(
    val status: Int,
    /** 머리글이 요청이 너무 많다고 알림 */
    val limited: Boolean,
    body: String,
) {
    /** JSON이 아니면 빈 것 */
    val json: JsonObject =
        try {
            Json.parseToJsonElement(body) as? JsonObject
        } catch (_: SerializationException) {
            null
        } ?: JsonObject(emptyMap())
}

internal fun JsonObject.text(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

internal fun JsonObject.number(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull

/** 답이 오지 않음. [sent]가 거짓이면 요청이 나가지 않은 것이 확실함 */
internal class NoAnswer(
    val sent: Boolean,
) : IOException()

/** 「불편한 점 보내기」의 HTTP. IO 스레드에서 부름. [web]과 [api]는 시험에서만 가짜 서버로 바꿈 */
internal class GitHub(
    private val agent: String,
    private val web: String = GITHUB,
    private val api: String = "https://api.github.com",
) {
    /** 로그인 서버에 [fields]를 보냄 */
    fun login(
        path: String,
        fields: Map<String, String>,
    ): Answer {
        val body = fields.entries.joinToString("&") { (key, value) -> "$key=${URLEncoder.encode(value, "UTF-8")}" }
        return post(web + path, body, mapOf("Accept" to "application/json", "Content-Type" to "application/x-www-form-urlencoded"))
    }

    fun createIssue(
        token: String,
        issue: JsonObject,
    ): Answer {
        val headers =
            mapOf(
                "Authorization" to "Bearer $token",
                "Accept" to "application/vnd.github+json",
                "Content-Type" to "application/json",
                "X-GitHub-Api-Version" to "2026-03-10",
            )
        return post("$api/repos/$REPOSITORY/issues", issue.toString(), headers)
    }

    /** 토큰이 다른 주소로 가지 않게 넘겨진 주소를 따라가지 않음 */
    private fun post(
        url: String,
        body: String,
        headers: Map<String, String>,
    ): Answer {
        val bytes = body.toByteArray()
        val connection = URI(url).toURL().openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.instanceFollowRedirects = false
            connection.connectTimeout = CONNECT_MS
            connection.readTimeout = ANSWER_MS
            connection.doOutput = true
            // 길이를 정해 바로 흘려보내야 연결이 끊겼을 때 HttpURLConnection이 같은 요청을 스스로 다시 보내지 않음
            connection.setFixedLengthStreamingMode(bytes.size)
            // 적지 않으면 안드로이드가 기기 이름과 판을 실음
            connection.setRequestProperty("User-Agent", agent)
            connection.setRequestProperty("Connection", "close")
            headers.forEach(connection::setRequestProperty)
            try {
                connection.connect()
            } catch (_: IOException) {
                throw NoAnswer(sent = false)
            }
            return try {
                connection.outputStream.use { it.write(bytes) }
                connection.answer()
            } catch (_: IOException) {
                throw NoAnswer(sent = true)
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun HttpURLConnection.answer(): Answer {
        val status =
            try {
                responseCode
            } catch (e: HttpRetryException) {
                // 흘려보낸 요청이 401을 받으면 답 대신 이 예외가 올 수 있음
                return Answer(e.responseCode(), limited = false, body = "")
            }
        if (status < 0) throw IOException()
        val body =
            try {
                (if (status >= 400) errorStream else inputStream)?.use { it.readBytes().decodeToString() }.orEmpty()
            } catch (e: IOException) {
                // 성공이 아니면 상태 코드만으로 까닭을 앎
                if (status in 200..299) throw e else ""
            }
        val limited = getHeaderField("Retry-After") != null || getHeaderField("X-RateLimit-Remaining") == "0"
        return Answer(status, limited, body)
    }

    companion object {
        /** 이슈를 등록할 저장소 */
        const val REPOSITORY = "leekh4232/hossam-viewer-for-android"

        // 연결 한도를 답의 한도와 나누어, 연결하지 못한 요청은 나가지 않았음을 앎
        private const val CONNECT_MS = 15_000
        private const val ANSWER_MS = 45_000
    }
}
