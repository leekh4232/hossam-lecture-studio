package kr.hossam.lecturestudio.android.feature.document.web

import android.webkit.ServiceWorkerClient
import android.webkit.ServiceWorkerController
import android.webkit.WebResourceRequest
import android.webkit.WebView
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import java.util.concurrent.Executor

/**
 * 앱에 인터넷 권한이 있어도 문서는 밖으로 연결하지 못하게 하는 울타리(ARCHITECTURE 「웹뷰의 외부 연결 막기」). 웹뷰에 주는 모든 답에 붙임.
 * CSP([policy])는 WebRTC와 `dns-prefetch`·`preconnect`를 막지 못하므로 `Connection-Allowlist`를 함께 씀.
 * 이 답을 보낸 출처와 [origins]에만 연결할 수 있음
 */
internal fun fence(
    policy: String,
    vararg origins: String,
): Map<String, String> {
    val allowed = listOf("response-origin") + origins.map { "\"$it\"" }
    return mapOf(
        "Content-Security-Policy" to policy,
        "Connection-Allowlist" to "(${allowed.joinToString(" ")});webrtc=block",
        "X-DNS-Prefetch-Control" to "off",
    )
}

/** `Connection-Allowlist`를 지키는 웹뷰인지. 문서의 스크립트를 돌리는 html은 이보다 낡은 웹뷰로 열지 않음 */
internal fun canFence(webView: String?): Boolean = (webView?.substringBefore('.')?.toIntOrNull() ?: 0) >= FENCED_SINCE

internal fun webViewVersion(): String? = WebView.getCurrentWebViewPackage()?.versionName

/** 서비스 워커의 요청은 [android.webkit.WebViewClient]를 거치지 않으므로 앱 전체에서 따로 막음 */
internal fun fenceServiceWorkers() {
    val controller = ServiceWorkerController.getInstance()
    controller.serviceWorkerWebSettings.apply {
        blockNetworkLoads = true
        allowFileAccess = false
        allowContentAccess = false
    }
    controller.setServiceWorkerClient(
        object : ServiceWorkerClient() {
            override fun shouldInterceptRequest(request: WebResourceRequest) = missing(request)
        },
    )
}

/**
 * 웹뷰가 스스로 하는 연결을 앱 전체에서 막고 [then]을 부름. 폼이 있으면 입력 칸의 종류를 구글에 묻는 자동 완성 질의는
 * 문서의 요청이 아니라 [fence]와 [android.webkit.WebViewClient]를 거치지 않으므로, 아무도 듣지 않는 프록시로 보내 끊음.
 * 앱의 새 판 확인과 「불편한 점 보내기」는 웹뷰를 쓰지 않아 그대로임
 */
internal fun fenceBrowser(
    executor: Executor,
    then: () -> Unit,
) {
    if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) return then()
    // 규칙에 없는 주소(기기 자신)도 빠져나가지 않게 함
    val nowhere =
        ProxyConfig
            .Builder()
            .addProxyRule(NOWHERE)
            .removeImplicitRules()
            .build()
    ProxyController.getInstance().setProxyOverride(nowhere, executor, then)
}

/** 1024보다 낮은 포트는 다른 앱이 열 수 없음 */
private const val NOWHERE = "127.0.0.1:1"

/** 크롬과 웹뷰가 `Connection-Allowlist`를 처음 넣은 판 */
private const val FENCED_SINCE = 152
