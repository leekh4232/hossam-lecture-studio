package kr.hossam.lecturestudio.android.feature.document.search

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchSessionTest {
    // 4쪽부터 찾아 1쪽이 나중에 들어온 문서
    private val found = mapOf(4 to listOf("a", "b"), 9 to listOf("c"), 1 to listOf("d", "e", "f"))

    @Test
    fun movesInPageOrderAndWrapsAround() {
        assertEquals(Place(4, 1), found.neighbor(Place(4, 0), 1))
        assertEquals(Place(9, 0), found.neighbor(Place(4, 1), 1))
        assertEquals(Place(1, 0), found.neighbor(Place(9, 0), 1))
        assertEquals(Place(1, 2), found.neighbor(Place(4, 0), -1))
        assertEquals(Place(9, 0), found.neighbor(Place(1, 0), -1))
    }

    @Test
    fun countsFromTheFrontOfTheDocument() {
        assertEquals(1, found.numberOf(Place(1, 0)))
        assertEquals(5, found.numberOf(Place(4, 1)))
        assertEquals(6, found.numberOf(Place(9, 0)))
    }
}
