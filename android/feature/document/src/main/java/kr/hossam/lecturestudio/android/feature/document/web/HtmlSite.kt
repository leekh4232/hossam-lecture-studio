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
import kr.hossam.lecturestudio.android.core.model.spellings
import kr.hossam.lecturestudio.android.core.model.unescaped
import java.io.FileInputStream
import java.io.FilterInputStream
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
        base = basePath(document.inUtf8().front())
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
        return callsFiles(document.inUtf8().decodeToString(), base) { path ->
            path != listOf(name) &&
                folder.find(path)?.use { true } == true
        }
    }

    // ---------- 요청에 답하기. 웹뷰의 다른 스레드에서 부름 ----------

    fun owns(request: WebResourceRequest) = request.url.host == host

    fun answer(request: WebResourceRequest): WebResourceResponse {
        val path =
            request.url.encodedPath
                .orEmpty()
                .split('/')
                .filter { it.isNotEmpty() }
                .map(::unescaped)
        // 고른 폴더가 [base]의 자리임
        val above = Uri.parse(base).pathSegments
        val inside = if (path.take(above.size) == above) path.drop(above.size) else path
        if (inside.isEmpty() || inside == listOf(name)) return page(document)
        val script = request.url.path?.removePrefix(SCRIPTS_AT)
        if (script in scripts) return found("text/javascript", assets.open("web/$script"))
        // [base]와 이름이 같은 폴더가 있을 수 있어 적힌 경로를 먼저 봄
        val range =
            request.requestHeaders.entries
                .firstOrNull { it.key.equals("Range", ignoreCase = true) }
                ?.value
        val beside = beside(path, range) ?: if (inside == path) null else beside(inside, range)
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

    /** 고른 폴더 안의 파일. [range]는 문서가 청한 부분 */
    private fun beside(
        path: List<String>,
        range: String?,
    ): WebResourceResponse? {
        val type = typeOf(path.last())
        if (type == HTML) return folder?.read(path)?.let(::page)
        val file = folder?.find(path) ?: return null
        val part = partOf(range, file.length()) ?: return found(type, file)
        // 앞부분은 웹뷰가 `Range`를 보고 스스로 건너뜀(웹뷰 162). 여기서도 건너뛰면 두 번이 됨
        return WebResourceResponse(type, null, 206, "Partial Content", HEADERS + part.headers, Front(file, part.last + 1))
    }

    private fun page(html: ByteArray) = found(HTML, html.inUtf8().withScripts(scripts.map { SCRIPTS_AT + it }))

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

private val STARTS =
    listOf("<head(\\s[^>]*)?>", "<html(\\s[^>]*)?>", "<!doctype[^>]*>", "^\u00EF\u00BB\u00BF").map {
        Regex(it, RegexOption.IGNORE_CASE)
    }

/** UTF-16으로 저장한 문서(BOM으로 가림)를 BOM이 있는 UTF-8로. 그 밖에는 그대로 */
internal fun ByteArray.inUtf8(): ByteArray {
    val wide = size >= 2 && setOf(this[0].toInt() and 0xFF, this[1].toInt() and 0xFF) == setOf(0xFF, 0xFE)
    return if (wide) "\uFEFF${toString(Charsets.UTF_16)}".toByteArray() else this
}

/** 문서가 청한 파일의 부분. 끝도 든 것으로 셈. 동영상과 소리는 이 답을 받아야 자리를 옮길 수 있음 */
internal class Part(
    val first: Long,
    val last: Long,
    val size: Long,
) {
    val headers get() =
        mapOf(
            "Accept-Ranges" to "bytes",
            "Content-Range" to "bytes $first-$last/$size",
            "Content-Length" to "${last - first + 1}",
        )
}

/** [file]의 앞 [left]바이트까지만 읽히는 흐름 */
internal class Front(
    file: InputStream,
    private var left: Long,
) : FilterInputStream(file) {
    override fun available() = left.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

    override fun skip(count: Long) = super.skip(minOf(count, left)).also { left -= it }

    override fun read(): Int = if (left <= 0) -1 else super.read().also { if (it >= 0) left-- }

    override fun read(
        to: ByteArray,
        offset: Int,
        length: Int,
    ): Int {
        if (left <= 0) return -1
        return super.read(to, offset, minOf(length.toLong(), left).toInt()).also { if (it > 0) left -= it }
    }
}

/** `Range` 머리글 [asked]가 크기 [size]인 파일에서 청한 부분. 하나로 이어진 부분이 아니면 null */
internal fun partOf(
    asked: String?,
    size: Long,
): Part? {
    val (from, to) = asked?.let(RANGE::matchEntire)?.destructured ?: return null
    if (size <= 0) return null
    val first = from.toLongOrNull() ?: (size - (to.toLongOrNull() ?: return null)).coerceAtLeast(0)
    val last = if (from.isEmpty()) size - 1 else (to.toLongOrNull() ?: Long.MAX_VALUE).coerceAtMost(size - 1)
    return if (first <= last) Part(first, last, size) else null
}

private val RANGE = Regex("bytes=(\\d*)-(\\d*)")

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

/** 한글을 모으거나 풀어 적은 이름으로도 찾음 */
private fun DocumentFolder.find(path: List<String>): InputStream? =
    spellings(path.joinToString("/")).firstNotNullOfOrNull { open(it.split('/')) }

/** 파일이 아니라 흘러 오는 것이면 0 */
private fun InputStream.length(): Long =
    try {
        (this as? FileInputStream)?.channel?.size() ?: 0
    } catch (_: IOException) {
        0
    }

private fun DocumentFolder.read(path: List<String>): ByteArray? =
    try {
        find(path)?.use { it.readBytes() }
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
