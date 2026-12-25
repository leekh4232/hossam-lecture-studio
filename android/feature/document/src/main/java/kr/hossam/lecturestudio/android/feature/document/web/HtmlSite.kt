package kr.hossam.lecturestudio.android.feature.document.web

import android.content.res.AssetManager
import android.net.Uri
import android.webkit.MimeTypeMap
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kr.hossam.lecturestudio.android.core.data.files.DocumentFolder
import kr.hossam.lecturestudio.android.core.model.classroom.callsFiles
import java.io.IOException
import java.io.InputStream
import java.io.SequenceInputStream
import java.util.UUID

/**
 * html 문서 하나만의 출처(ARCHITECTURE 「웹뷰 문서(html)」). 문서와 사용자가 고른 폴더 안의 파일만 돌려줌.
 * 문서를 열 때마다 새로 지은 이름이라 앱 화면이나 다른 문서와 출처가 겹치지 않음. `.invalid`는 실제로 쓰이지 않는 이름임
 */
internal class HtmlSite(
    private val assets: AssetManager,
    /** 문서의 스크립트보다 먼저 돌릴 앱의 스크립트(`assets/web`) */
    private val scripts: List<String> = listOf("html-bridge.js"),
) {
    private val host = "${UUID.randomUUID()}.invalid"
    val origin = "https://$host"

    // 아래 셋은 웹뷰의 다른 스레드에서도 읽음
    @Volatile
    var name = ""
        private set

    @Volatile
    var document = ByteArray(0)
        private set

    /** 문서를 열 경로. 하위 경로에 올리려고 빌드한 문서는 그 경로에서 열어야 제 쪽을 찾음 */
    @Volatile
    var base = "/"
        private set

    /** 사용자가 고른 폴더 */
    @Volatile
    var folder: DocumentFolder? = null
        private set

    /** 옆 파일을 찾았지만 아직 폴더를 고르지 않음 */
    var needsFolder by mutableStateOf(false)
        private set

    fun open(
        name: String,
        document: ByteArray,
    ) {
        this.name = name
        this.document = document
        base = basePath(document.front())
    }

    /** [folder]에 이 문서가 바로 들어 있으면 쓰고 참을 돌려줌. 파일을 읽으므로 IO 스레드에서 부름 */
    fun use(folder: DocumentFolder): Boolean {
        val same = folder.holds(name, document)
        if (same) {
            this.folder = folder
            needsFolder = false
        }
        return same
    }

    /** 문서가 고른 폴더의 다른 파일을 부르는지. 파일을 찾으므로 IO 스레드에서 부름 */
    fun callsFiles(): Boolean {
        val folder = folder ?: return false
        return callsFiles(document.decodeToString(), base) { path -> path != listOf(name) && folder.open(path)?.use { true } == true }
    }

    // ---------- 요청에 답하기. 웹뷰의 다른 스레드에서 부름 ----------

    fun owns(request: WebResourceRequest) = request.url.host == host

    fun answer(request: WebResourceRequest): WebResourceResponse {
        val path = request.url.pathSegments
        // 고른 폴더가 [base]의 자리임
        val above = Uri.parse(base).pathSegments
        val inside = if (path.take(above.size) == above) path.drop(above.size) else path
        if (inside.isEmpty() || inside == listOf(name)) return page(document)
        val script = request.url.path?.removePrefix(SCRIPTS_AT)
        if (script in scripts) return found("text/javascript", assets.open("web/$script"))
        // [base]와 이름이 같은 폴더가 있을 수 있어 적힌 경로를 먼저 봄
        val beside = beside(path) ?: if (inside == path) null else beside(inside)
        return when {
            beside != null -> beside
            // 쪽 번호가 주소인 Slidev의 쪽
            inside.size == 1 && inside[0].all(Char::isDigit) -> page(document)
            else -> {
                if (folder == null) needsFolder = true
                missing(request)
            }
        }
    }

    /** 고른 폴더 안의 파일 */
    private fun beside(path: List<String>): WebResourceResponse? {
        val type = typeOf(path.last())
        return if (type == HTML) folder?.read(path)?.let(::page) else folder?.open(path)?.let { found(type, it) }
    }

    private fun page(html: ByteArray) = found(HTML, html.withScripts(scripts.map { SCRIPTS_AT + it }))

    // 글자 코드는 적지 않아 웹뷰가 문서에 적힌 대로 읽게 함
    private fun found(
        type: String,
        content: InputStream,
    ) = WebResourceResponse(type, null, 200, "OK", HEADERS, content)

    private companion object {
        const val HTML = "text/html"

        /** 앱의 스크립트를 둘, 문서의 파일과 겹치지 않을 자리 */
        const val SCRIPTS_AT = "/__hossam-lecture-studio/"

        /** 문서의 스크립트와 스타일은 살리되 이 출처 밖은 부르지 못하게 함 */
        val HEADERS = fence("default-src 'self' 'unsafe-inline' 'unsafe-eval' data: blob:; form-action 'self'")

        /** 기기가 모를 수 있는 형식. 형식이 틀리면 스크립트가 돌지 않음 */
        val SCRIPTS = mapOf("js" to "text/javascript", "mjs" to "text/javascript", "wasm" to "application/wasm")

        fun typeOf(name: String): String {
            val extension = name.substringAfterLast('.', "").lowercase()
            return SCRIPTS[extension] ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "application/octet-stream"
        }
    }
}

/** 문서의 스크립트보다 먼저 돌도록 [scripts]를 `<head>` 첫머리에 넣음. 앞에 넣으면 문서 형식 선언이 밀려 모양이 바뀜 */
internal fun ByteArray.withScripts(scripts: List<String>): InputStream {
    val front = front()
    val at = STARTS.firstNotNullOfOrNull { it.find(front)?.run { range.last + 1 } } ?: 0
    val added = scripts.joinToString("") { "<script src=\"$it\"></script>" }.toByteArray()
    return SequenceInputStream(SequenceInputStream(inputStream(0, at), added.inputStream()), inputStream(at, size - at))
}

private val STARTS = listOf("<head(\\s[^>]*)?>", "<html(\\s[^>]*)?>", "<!doctype[^>]*>").map { Regex(it, RegexOption.IGNORE_CASE) }

/** `<head>`가 있을 앞부분. 글자 코드를 모르므로 바이트를 그대로 글자로 봄 */
private fun ByteArray.front() = String(this, 0, minOf(size, 64 * 1024), Charsets.ISO_8859_1)

/** 빌드할 때 정한 하위 경로(Slidev와 Vite의 `--base /이름/`). 스크립트와 스타일의 주소 `/이름/assets/…`에서 읽고, 없으면 `/` */
internal fun basePath(html: String): String = BUILT.find(html)?.groupValues?.get(1) ?: "/"

private val BUILT = Regex("""<(?:script|link)\s[^>]*?(?:src|href)=["'](/(?:[^"'/?#\\\s]+/)+)assets/""", RegexOption.IGNORE_CASE)

private fun DocumentFolder.holds(
    name: String,
    content: ByteArray,
): Boolean =
    try {
        open(listOf(name))?.buffered()?.use { file -> content.all { file.read() == it.toInt() and 0xFF } && file.read() < 0 } == true
    } catch (_: IOException) {
        false
    }

private fun DocumentFolder.read(path: List<String>): ByteArray? =
    try {
        open(path)?.use { it.readBytes() }
    } catch (_: IOException) {
        null
    }

/** 화면을 옮기려는 요청이면 보던 문서를 그대로 두게 하고(204), 그 밖에는 없다고 답함. 이 답도 틀 안의 문서가 될 수 있어 울타리를 두름 */
internal fun missing(request: WebResourceRequest): WebResourceResponse {
    val moves = request.requestHeaders["Accept"]?.startsWith("text/html") == true
    val (code, reason) = if (moves) 204 to "No Content" else 404 to "Not Found"
    return WebResourceResponse("text/plain", "utf-8", code, reason, MISSING_HEADERS, ByteArray(0).inputStream())
}

private val MISSING_HEADERS = fence("default-src 'none'")
