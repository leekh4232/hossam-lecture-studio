package kr.hossam.lecturestudio.android.feature.update

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.security.DigestOutputStream
import java.security.MessageDigest

/** 새 판을 묻고 받음. GET만 보내고, 앱 이름과 판([agent]) 말고는 싣지 않음. IO 스레드에서 부름 */
internal class GitHub(
    private val agent: String,
) {
    /** Android판의 가장 새 릴리스. 하나도 없으면 null */
    fun latest(): Release? {
        val connection = open(RELEASES, "application/vnd.github+json")
        try {
            connection.checkOk()
            val json = ByteArrayOutputStream()
            if (!connection.inputStream.copyUpTo(MAX_JSON, json)) throw UpdateException(UpdateProblem.RELEASE)
            return readLatest(json.toString("UTF-8"))
        } finally {
            connection.disconnect()
        }
    }

    /** [target]에 받고 크기와 sha256을 견줌. [onBytes]는 지금까지 받은 양을 받고, 예외를 던지면 그만둠 */
    fun download(
        release: Release,
        target: File,
        onBytes: (Long) -> Unit,
    ) {
        val connection = open(release.url, "application/octet-stream")
        try {
            connection.checkOk()
            val digest = MessageDigest.getInstance("SHA-256")
            val fits =
                DigestOutputStream(target.outputStream(), digest).use { to ->
                    connection.inputStream.copyUpTo(release.size, to, onBytes)
                }
            val sha256 = digest.digest().toHexString()
            if (!fits || target.length() != release.size || sha256 != release.sha256) throw UpdateException(UpdateProblem.DAMAGED)
        } finally {
            connection.disconnect()
        }
    }

    private fun HttpURLConnection.checkOk() {
        if (responseCode != HttpURLConnection.HTTP_OK) throw UpdateException(UpdateProblem.SERVER)
    }

    /** 넘겨진 주소도 허락한 곳인지 보려고 직접 따라감 */
    private fun open(
        start: URI,
        accept: String,
    ): HttpURLConnection {
        var uri = start
        repeat(MAX_HOPS) {
            if (!isAllowed(uri)) throw UpdateException(UpdateProblem.RELEASE)
            val connection = uri.toURL().openConnection() as HttpURLConnection
            connection.instanceFollowRedirects = false
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            // 적지 않으면 안드로이드가 기기 이름과 판을 실음
            connection.setRequestProperty("User-Agent", agent)
            connection.setRequestProperty("Accept", accept)
            if (connection.responseCode !in REDIRECTS) return connection
            val next = connection.getHeaderField("Location")?.let(::uriOf)
            connection.disconnect()
            uri = next?.let(uri::resolve) ?: throw UpdateException(UpdateProblem.RELEASE)
        }
        throw UpdateException(UpdateProblem.RELEASE)
    }

    private companion object {
        // PC판과 저장소를 함께 써서 `releases/latest`는 PC판의 것일 수 있음. 100은 한 번에 받을 수 있는 가장 많은 수
        val RELEASES = URI("https://api.github.com/repos/leekh4232/hossam-lecture-studio/releases?per_page=100")
        val REDIRECTS = setOf(301, 302, 303, 307, 308)
        const val MAX_HOPS = 5
        const val TIMEOUT_MS = 20_000
        const val MAX_JSON = 8L * 1024 * 1024
    }
}

/** [limit]바이트를 넘으면 멈추고 거짓 */
internal fun InputStream.copyUpTo(
    limit: Long,
    to: OutputStream,
    onBytes: (Long) -> Unit = {},
): Boolean {
    val buffer = ByteArray(64 * 1024)
    var total = 0L
    while (true) {
        val count = read(buffer)
        if (count < 0) return true
        total += count
        if (total > limit) return false
        to.write(buffer, 0, count)
        onBytes(total)
    }
}
