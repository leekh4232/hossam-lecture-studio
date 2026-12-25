package kr.hossam.lecturestudio.android.feature.document.organize

import org.junit.Assert.assertEquals
import org.junit.Test

class PageOrganizerTest {
    private val organizer = PageOrganizer().apply { follow(listOf(0, 1, 2, 3)) }

    @Test
    fun pickedPagesFollowTheirPage() {
        organizer.toggle(1)
        organizer.toggle(3)
        organizer.follow(listOf(3, 0, 1, 2))
        assertEquals(listOf(0, 2), organizer.picked)
        // 지운 쪽은 놓아, 실행 취소로 돌아와도 고르지 않은 채로 둠
        organizer.follow(listOf(0, 1, 2))
        organizer.follow(listOf(0, 1, 2, 3))
        assertEquals(listOf(1), organizer.picked)
    }

    @Test
    fun menuActsOnPickedPagesOnlyWhenOpenedOnOne() {
        organizer.toggle(1)
        organizer.toggle(2)
        assertEquals(listOf(1, 2), organizer.targets(2))
        assertEquals(listOf(0), organizer.targets(0))
    }

    @Test
    fun insertsAfterPickedOrAtTheEnd() {
        assertEquals(4, organizer.end)
        organizer.toggle(1)
        assertEquals(2, organizer.end)
    }

    @Test
    fun cutIsForgottenWhenPagesChange() {
        organizer.cut(listOf(1, 2))
        assertEquals(listOf(1, 2), organizer.cut)
        organizer.follow(listOf(0, 1, 2, 3))
        assertEquals(emptyList<Int>(), organizer.cut)
    }
}
