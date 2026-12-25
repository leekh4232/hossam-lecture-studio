package kr.hossam.lecturestudio.android.feature.feedback

import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.util.Collections
import kotlin.concurrent.thread

/** [body]가 null이면 답하지 않고 연결을 끊음. [before]는 요청을 다 받은 뒤 답하기 전에 부름 */
internal class Reply(
    val status: Int,
    val body: String?,
    val header: String = "",
    val before: () -> Unit = {},
)

internal class Request(
    val line: String,
    /** 이름은 소문자 */
    val headers: Map<String, String>,
    val body: String,
)

/** 127.0.0.1의 가짜 GitHub. [replies]로 차례대로 답하고 받은 요청을 [requests]에 남김 */
internal class FakeGitHub(
    replies: List<Reply>,
) {
    private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    private val address = "http://127.0.0.1:${server.localPort}"
    val requests: MutableList<Request> = Collections.synchronizedList(mutableListOf())
    val client = GitHub("test", web = address, api = address)

    init {
        thread(isDaemon = true) {
            server.use {
                for (reply in replies) {
                    server.accept().use { socket ->
                        requests += socket.getInputStream().buffered().request()
                        reply.before()
                        if (reply.body != null) {
                            val body = reply.body.toByteArray()
                            val status = "HTTP/1.1 ${reply.status} Reply\r\n"
                            val headers = "Content-Length: ${body.size}\r\nConnection: close\r\n${reply.header}\r\n"
                            socket.getOutputStream().write((status + headers).toByteArray() + body)
                        }
                    }
                }
            }
        }
    }

    private fun InputStream.request(): Request {
        val first = line()
        val headers =
            generateSequence { line().ifEmpty { null } }
                .map { it.split(": ", limit = 2) }
                .associate { (name, value) -> name.lowercase() to value }
        val body = readNBytes(headers["content-length"]?.toInt() ?: 0)
        return Request(first, headers, body.decodeToString())
    }

    private fun InputStream.line(): String =
        generateSequence { read().takeIf { it >= 0 && it != '\n'.code } }
            .map { it.toChar() }
            .joinToString("")
            .trimEnd('\r')
}

/** 기기의 Keystore 대신 메모리에 둠 */
internal class MemoryTokens(
    var text: String? = null,
    /** Keystore를 쓸 수 없는 기기 */
    private val refuses: Boolean = false,
) : TokenStore {
    override fun load() = text

    override fun save(text: String): Boolean {
        if (!refuses) this.text = text
        return !refuses
    }

    override fun delete(): Boolean {
        text = null
        return true
    }
}
