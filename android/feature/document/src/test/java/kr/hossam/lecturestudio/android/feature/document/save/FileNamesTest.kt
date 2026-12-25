package kr.hossam.lecturestudio.android.feature.document.save

import org.junit.Assert.assertEquals
import org.junit.Test

class FileNamesTest {
    @Test
    fun copyNameAddsSuffixBeforeExtension() {
        assertEquals("강의노트-메모.pdf", copyName("강의노트.pdf"))
        assertEquals("강의노트-메모.pdf", copyName("강의노트.PDF"))
        assertEquals("download-메모.pdf", copyName("download"))
    }

    @Test
    fun extensionIsAddedOnce() {
        assertEquals("a.pdf", withPdfExtension(" a "))
        assertEquals("a.pdf", withPdfExtension("a.pdf"))
    }
}
