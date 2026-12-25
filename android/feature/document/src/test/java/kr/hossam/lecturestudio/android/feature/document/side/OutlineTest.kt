package kr.hossam.lecturestudio.android.feature.document.side

import kr.hossam.lecturestudio.android.engine.api.OutlineItem
import org.junit.Assert.assertEquals
import org.junit.Test

class OutlineTest {
    @Test
    fun findsLastChapterStartingAtOrBeforePage() {
        val outline =
            listOf(
                OutlineItem("1장", 0, page = 2),
                OutlineItem("바깥 링크", 1, page = null),
                OutlineItem("2장", 0, page = 10),
                OutlineItem("2.1", 1, page = 10),
            )
        assertEquals(-1, outline.indexAt(0))
        assertEquals(0, outline.indexAt(9))
        assertEquals(3, outline.indexAt(10))
    }
}
