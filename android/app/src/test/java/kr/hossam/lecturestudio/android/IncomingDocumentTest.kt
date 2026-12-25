package kr.hossam.lecturestudio.android

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IncomingDocumentTest {
    private val uri = "content://com.example.files/document/a.pdf"

    @Test
    fun viewTakesData() {
        assertEquals(uri, incomingDocument(Intent.ACTION_VIEW, uri, stream = null))
    }

    @Test
    fun sendTakesStream() {
        assertEquals(uri, incomingDocument(Intent.ACTION_SEND, data = null, stream = uri))
    }

    @Test
    fun launcherAndOtherActionsAreIgnored() {
        assertNull(incomingDocument(Intent.ACTION_MAIN, data = null, stream = null))
        assertNull(incomingDocument(Intent.ACTION_EDIT, uri, stream = null))
        assertNull(incomingDocument(Intent.ACTION_SEND, uri, stream = null))
    }

    @Test
    fun onlyContentUris() {
        assertNull(incomingDocument(Intent.ACTION_VIEW, "file:///sdcard/a.pdf", stream = null))
        assertNull(incomingDocument(Intent.ACTION_SEND, data = null, stream = "https://example.com/a.pdf"))
    }
}
