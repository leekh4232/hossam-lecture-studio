package kr.hossam.lecturestudio.android.feature.document.web

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HtmlSiteTest {
    private fun ByteArray.framed() = inUtf8().withScripts(listOf("/a.js")).readBytes().decodeToString()

    @Test
    fun scriptsGoFirstInTheHead() {
        assertEquals(
            "<!doctype html><head><script src=\"/a.js\"></script><title>가</title>",
            "<!doctype html><head><title>가</title>".toByteArray().framed(),
        )
        assertEquals("\uFEFF<script src=\"/a.js\"></script><p>가", "\uFEFF<p>가".toByteArray().framed())
    }

    @Test
    fun utf16BecomesUtf8() {
        val page = "<html><head><title>한글</title></head></html>"
        val framed = "\uFEFF" + page.replace("<head>", "<head><script src=\"/a.js\"></script>")
        assertEquals(framed, "\uFEFF$page".toByteArray(Charsets.UTF_16LE).framed())
        assertEquals(framed, "\uFEFF$page".toByteArray(Charsets.UTF_16BE).framed())
    }

    @Test
    fun otherEncodingsStayAsTheyAre() {
        for (bytes in listOf("가".toByteArray(charset("EUC-KR")), "가".toByteArray(), ByteArray(0), byteArrayOf(-1))) {
            assertArrayEquals(bytes, bytes.inUtf8())
        }
    }

    private fun range(asked: String?) = partOf(asked, 100)?.run { "$first-$last/$size" }

    @Test
    fun partsOfAFile() {
        assertEquals("0-99/100", range("bytes=0-"))
        assertEquals("40-99/100", range("bytes=40-"))
        assertEquals("40-49/100", range("bytes=40-49"))
        assertEquals("40-99/100", range("bytes=40-500"))
        assertEquals("90-99/100", range("bytes=-10"))
        assertEquals("0-99/100", range("bytes=-500"))
        for (asked in listOf(null, "", "bytes=-", "bytes=100-", "bytes=9-3", "bytes=0-1,5-6", "items=0-1")) assertNull(asked, range(asked))
        // 크기를 모름
        assertNull(partOf("bytes=0-", 0))
    }

    /** 웹뷰는 [Front.available]을 파일의 크기로 보고 앞부분을 [Front.skip]으로 건너뜀 */
    @Test
    fun aPartEndsWhereItWasAsked() {
        val file = Front(ByteArray(100) { it.toByte() }.inputStream(), 50)
        assertEquals(50, file.available())
        assertEquals(40L, file.skip(40))
        assertArrayEquals(ByteArray(10) { (40 + it).toByte() }, file.readBytes())
        assertEquals(-1, file.read())
        assertEquals(0L, file.skip(5))
    }
}
