package kr.hossam.lecturestudio.android.core.data.files

import org.junit.Assert.assertEquals
import org.junit.Test

class TextBytesTest {
    private val text = "# 똠방각하\n\nabc 가나다"

    @Test
    fun theTextIsTheSameInEveryEncoding() {
        val marked = "\uFEFF$text"
        for (bytes in listOf(
            text.toByteArray(),
            marked.toByteArray(),
            marked.toByteArray(Charsets.UTF_16LE),
            marked.toByteArray(Charsets.UTF_16BE),
            text.toByteArray(charset("windows-949")),
        )) {
            assertEquals(text, bytes.asText())
        }
        assertEquals("", ByteArray(0).asText())
    }

    @Test
    fun utf8WithABrokenByteKeepsItsOtherLetters() {
        assertEquals("가나다\uFFFD", ("가나다".toByteArray() + 0xFF.toByte()).asText())
    }
}
