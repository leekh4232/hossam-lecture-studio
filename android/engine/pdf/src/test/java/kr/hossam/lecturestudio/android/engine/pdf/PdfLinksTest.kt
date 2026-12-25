package kr.hossam.lecturestudio.android.engine.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PdfLinksTest {
    @Test
    fun readsSchemeOfOutsideAddressOnly() {
        assertEquals("https", schemeOf("HTTPS://example.com/#page=3"))
        assertEquals("mailto", schemeOf("mailto:a@example.com"))
        assertEquals("javascript", schemeOf(" javascript:alert(1)"))
        assertNull(schemeOf("#page=3&zoom=100"))
        assertNull(schemeOf("#nameddest=a:b"))
        assertNull(schemeOf(""))
    }
}
