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
}
