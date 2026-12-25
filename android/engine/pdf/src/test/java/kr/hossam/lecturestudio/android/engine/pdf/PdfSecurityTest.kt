package kr.hossam.lecturestudio.android.engine.pdf

import kr.hossam.lecturestudio.android.engine.api.Permission
import kr.hossam.lecturestudio.android.engine.api.SecurityChange
import org.junit.Assert.assertEquals
import org.junit.Test

class PdfSecurityTest {
    @Test
    fun keepingAddsNothing() {
        assertEquals("", saveOption(null))
        assertEquals(",encrypt=none", saveOption(SecurityChange.Remove))
    }

    @Test
    fun passwordsAreQuotedAndReadingAloudStaysAllowed() {
        val lock = SecurityChange.Lock("a,b", "c\"d", setOf(Permission.PRINT, Permission.COPY))
        assertEquals(",encrypt=aes-256,user-password=\"a,b\",owner-password=\"c\"\"d\",permissions=532", saveOption(lock))
    }

    @Test(expected = IllegalArgumentException::class)
    fun emptyOwnerPasswordIsRefused() {
        saveOption(SecurityChange.Lock("a", "", emptySet()))
    }
}
