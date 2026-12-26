package kr.hossam.lecturestudio.android.feature.document.web

import android.annotation.SuppressLint
import android.content.res.AssetManager
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import androidx.webkit.WebViewMediaIntegrityApiStatusConfig
import java.io.IOException

// 문서를 보이는 웹뷰와 강의를 그리는 웹뷰가 함께 쓰는 것

/** 앱 자산을 보여 주는 주소. 구글이 이 쓰임으로 비워 둔 이름이라 실제 사이트와 겹치지 않음 */
internal const val ORIGIN = "https://appassets.androidplatform.net"

/** 스크립트와 스타일, 글꼴은 앱 자산만, 그림은 문서에 든 것만 받음. 스타일 속성은 md의 형광펜 색에 씀 */
internal const val POLICY =
    "default-src 'none'; script-src 'self'; style-src 'self'; style-src-attr 'unsafe-inline'; img-src data:; font-src 'self'; " +
        "base-uri 'none'; form-action 'none'"

private val TYPES = mapOf("html" to "text/html", "js" to "text/javascript", "css" to "text/css", "woff2" to "font/woff2")

/** `assets/web`의 화면 파일로 답함. 그 밖에는 없다고 답함 */
internal fun AssetManager.answer(
    request: WebResourceRequest,
    headers: Map<String, String>,
): WebResourceResponse {
    val url = request.url.toString()
    val type = TYPES[url.substringAfterLast('.')]
    if (!url.startsWith("$ORIGIN/") || type == null) return missing(request)
    return try {
        WebResourceResponse(type, "utf-8", 200, "OK", headers, open("web" + url.removePrefix(ORIGIN)))
    } catch (_: IOException) {
        missing(request)
    }
}

/** 네트워크와 기기 파일에 닿지 못하게 하고, 글자 크기는 앱에서 정하게 함 */
@SuppressLint("SetJavaScriptEnabled")
internal fun WebView.fenceIn() {
    fenceServiceWorkers()
    settings.javaScriptEnabled = true
    settings.allowFileAccess = false
    settings.allowContentAccess = false
    settings.blockNetworkLoads = true
    settings.setGeolocationEnabled(false)
    // 기기의 글자 크기까지 곱해지지 않게 함
    settings.textZoom = 100
    settings.setSupportZoom(false)
    // 문서가 구글에 이 기기와 앱의 진짜 여부를 묻는 길(window.android.webview)
    if (WebViewFeature.isFeatureSupported(WebViewFeature.WEBVIEW_MEDIA_INTEGRITY_API_STATUS)) {
        val disabled =
            WebViewMediaIntegrityApiStatusConfig.Builder(
                WebViewMediaIntegrityApiStatusConfig.WEBVIEW_MEDIA_INTEGRITY_API_DISABLED,
            )
        WebSettingsCompat.setWebViewMediaIntegrityApiStatus(settings, disabled.build())
    }
    // 기기의 자동 완성 서비스에 문서의 입력 칸을 넘기지 않음. 구글에 묻는 것은 fenceBrowser가 막음
    importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
}

/** 웹뷰는 처음에 8px보다 작은 글자를 키워 그림. 폭에 맞춰 줄인 수식이 다시 넘치지 않게 md와 ipynb에서 품 */
internal fun WebView.allowSmallText() {
    settings.minimumFontSize = 1
    settings.minimumLogicalFontSize = 1
}

/** 열려 있는 html 문서 */
private val openSites = mutableSetOf<Any>()

/** html 문서를 여는 웹뷰를 앞서 연 문서와 떼어 놓음. [owner]는 닫을 때 [forgetSite]에 넘김 */
internal fun WebView.keepSiteApart(owner: Any) {
    // 내려놓았다가 다시 여는 문서는 저장해 둔 것을 그대로 씀
    if (owner !in openSites) clearStorage(owner)
    openSites += owner
    CookieManager.getInstance().setAcceptCookie(false)
    // 저장이 막히면 멈추는 문서가 많음
    settings.domStorageEnabled = true
    settings.defaultTextEncodingName = "utf-8"
}

internal fun forgetSite(owner: Any) {
    openSites -= owner
    clearStorage(owner)
}

/** 앱 전체의 것을 비우므로 다른 html이 열려 있으면 두었다가 마지막 것을 닫을 때 비움. 그동안에도 출처가 달라 서로 읽지 못함 */
private fun clearStorage(owner: Any) {
    if ((openSites - owner).isEmpty()) WebStorage.getInstance().deleteAllData()
}
