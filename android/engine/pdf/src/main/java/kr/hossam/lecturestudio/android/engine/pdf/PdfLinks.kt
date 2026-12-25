package kr.hossam.lecturestudio.android.engine.pdf

import com.artifex.mupdf.fitz.Document
import com.artifex.mupdf.fitz.Page
import kr.hossam.lecturestudio.android.engine.api.LinkTarget
import kr.hossam.lecturestudio.android.engine.api.PageLink

/** [page]에서 따라갈 수 있는 링크. 엔진 스레드에서 부름 */
internal fun Document.linksOn(page: Page): List<PageLink> =
    page.links.orEmpty().mapNotNull { link ->
        try {
            targetOf(link.uri.orEmpty())?.let { PageLink(link.bounds.toFloatRect(), it) }
        } finally {
            link.destroy()
        }
    }

private fun Document.targetOf(uri: String): LinkTarget? =
    when (schemeOf(uri)) {
        null -> placeOf(uri)
        in FOLLOWED -> LinkTarget.Web(uri)
        else -> null
    }

/** 문서 안을 가리키는 주소가 가는 자리. 문서 안의 쪽으로 가지 않으면 null */
internal fun Document.placeOf(uri: String): LinkTarget.Place? =
    try {
        // 바깥 주소나 없는 자리는 쪽 번호가 음수로 옴
        val to = resolveLinkDestination(uri)?.takeIf { it.page >= 0 }
        val page = to?.let { pageNumberFromLocation(it) } ?: -1
        // 높이를 정하지 않은 목적지는 y가 NaN
        if (to == null || page < 0) null else LinkTarget.Place(page, if (to.y.isNaN()) 0f else to.y)
    } catch (_: RuntimeException) {
        null
    }

/** 주소 앞의 `https` 같은 이름(소문자). 문서 안의 주소(`#page=3`)면 null */
internal fun schemeOf(uri: String): String? =
    SCHEME
        .find(uri)
        ?.groupValues
        ?.get(1)
        ?.lowercase()

private val SCHEME = Regex("^\\s*([a-zA-Z][a-zA-Z0-9+.-]*):")

/** PC판과 같게 웹과 메일만 따라감. 문서가 `javascript:`나 `file:`, 다른 앱의 주소를 열게 하지 않음 */
private val FOLLOWED = setOf("http", "https", "mailto")
