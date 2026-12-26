package kr.hossam.lecturestudio.android.feature.document.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebFenceTest {
    @Test
    fun onlyOwnAndGivenOriginsAreAllowed() {
        assertEquals("(response-origin);webrtc=block", fence("default-src 'none'")["Connection-Allowlist"])
        assertEquals("(response-origin \"https://a.invalid\");webrtc=block", fence("", "https://a.invalid")["Connection-Allowlist"])
    }

    @Test
    fun oldOrUnknownWebViewCannotFence() {
        assertTrue(canFence("152.0.7977.85"))
        assertTrue(canFence("160.0.8195.60"))
        assertFalse(canFence("151.0.7922.176"))
        assertFalse(canFence(""))
        assertFalse(canFence(null))
    }

    @Test
    fun textsNeedALessNewWebView() {
        fun agent(version: String) = "Mozilla/5.0 (Linux; Android 10; wv) AppleWebKit/537.36 Version/4.0 Chrome/$version Safari/537.36"
        assertTrue(canDraw(agent("88.0.4324.93")))
        assertTrue(canDraw(agent("152.0.0.0")))
        assertFalse(canDraw(agent("87.0.4280.141")))
        assertFalse(canDraw(agent("74.0.3729.185")))
        // 판을 말하지 않는 웹뷰
        assertTrue(canDraw("Mozilla/5.0"))
    }
}
