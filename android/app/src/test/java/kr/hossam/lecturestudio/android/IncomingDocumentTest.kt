package kr.hossam.lecturestudio.android

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IncomingDocumentTest {
    private val uri = "content://com.example.files/document/a.pdf"

    @Test
    fun viewTakesData() {
        assertEquals(uri, incomingDocument(Intent.ACTION_VIEW, uri, stream = null, flags = 0))
    }

    @Test
    fun sendTakesStream() {
        assertEquals(uri, incomingDocument(Intent.ACTION_SEND, data = null, stream = uri, flags = 0))
    }

    @Test
    fun launcherAndOtherActionsAreIgnored() {
        assertNull(incomingDocument(Intent.ACTION_MAIN, data = null, stream = null, flags = 0))
        assertNull(incomingDocument(Intent.ACTION_EDIT, uri, stream = null, flags = 0))
        assertNull(incomingDocument(Intent.ACTION_SEND, uri, stream = null, flags = 0))
    }

    @Test
    fun onlyContentUris() {
        assertNull(incomingDocument(Intent.ACTION_VIEW, "file:///sdcard/a.pdf", stream = null, flags = 0))
        assertNull(incomingDocument(Intent.ACTION_SEND, data = null, stream = "https://example.com/a.pdf", flags = 0))
    }

    /** 닫은 문서를 최근 앱에서 켤 때 또 열지 않음 */
    @Test
    fun relaunchFromRecentsIsIgnored() {
        val flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY
        assertNull(incomingDocument(Intent.ACTION_VIEW, uri, stream = null, flags))
        assertEquals(uri, incomingDocument(Intent.ACTION_VIEW, uri, stream = null, Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
