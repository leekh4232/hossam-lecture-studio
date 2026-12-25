package kr.hossam.lecturestudio.android.feature.document.output

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PageRangeTest {
    @Test
    fun rangesBecomePagesInOrderOnceEach() {
        assertEquals(listOf(0, 1, 2, 4), pageRange("5, 1-3 2", 9))
        assertEquals(listOf(1, 2, 3), pageRange(" 2 ~ 4 ", 4))
        assertEquals(emptyList<Int>(), pageRange(" ", 9))
    }

    @Test
    fun pagesOutsideAndOddTextAreRefused() {
        for (text in listOf("0", "10", "3-2", "8-10", "1-", "a", "1.5", "99999999999")) assertNull(text, pageRange(text, 9))
    }
}
