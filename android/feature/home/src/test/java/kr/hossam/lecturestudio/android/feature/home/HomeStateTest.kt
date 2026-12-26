package kr.hossam.lecturestudio.android.feature.home

import kr.hossam.lecturestudio.android.core.data.recent.RecentDocument
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.text.Normalizer
import java.time.LocalDateTime
import java.time.ZoneId

class HomeStateTest {
    private val zone = ZoneId.of("Asia/Seoul")

    private fun item(name: String) = RecentItem("content://docs/$name", name, 0, 0, lost = false, persisted = true, null, 0)

    private fun at(text: String) =
        LocalDateTime
            .parse(text)
            .atZone(zone)
            .toInstant()
            .toEpochMilli()

    @Test
    fun matchingFindsNamePartIgnoringCase() {
        val items = listOf(item("회로이론_강의노트.pdf"), item("Data_Book.pdf"), item("2026_사업계획서.pdf"))
        assertEquals(listOf(items[0]), items.matching("강의"))
        assertEquals(listOf(items[1]), items.matching("  data "))
        assertEquals(emptyList<RecentItem>(), items.matching("없는이름"))
    }

    /** 맥에서 온 이름은 자모가 나뉘어 있어도 화면에는 똑같이 보임 */
    @Test
    fun matchingFindsDecomposedNames() {
        val split = item(Normalizer.normalize("강의노트.pdf", Normalizer.Form.NFD))
        assertEquals(listOf(split), listOf(split).matching("강의"))
        val whole = item("강의노트.pdf")
        assertEquals(listOf(whole), listOf(whole).matching(Normalizer.normalize("노트", Normalizer.Form.NFD)))
    }

    @Test
    fun blankOrClosedSearchKeepsAll() {
        val items = listOf(item("a.pdf"), item("b.pdf"))
        assertEquals(items, items.matching(null))
        assertEquals(items, items.matching("   "))
    }

    @Test
    fun pickedKeepsPickingOrderAndDropsVanished() {
        val items = listOf(item("a.pdf"), item("b.pdf"), item("c.pdf"))
        assertEquals(listOf(items[2], items[0]), items.picked(listOf(items[2].uri, "content://docs/gone.pdf", items[0].uri)))
        assertEquals(emptyList<RecentItem>(), items.picked(emptyList()))
    }

    @Test
    fun openedDayLabels() {
        val now = at("2026-12-19T10:24:00")
        assertEquals(OpenedDay.Today, openedDay(at("2026-12-19T00:00:00"), now, zone))
        assertEquals(OpenedDay.Yesterday, openedDay(at("2026-12-18T23:59:00"), now, zone))
        assertEquals(OpenedDay.ThisYear(12, 16), openedDay(at("2026-12-16T09:00:00"), now, zone))
        assertEquals(OpenedDay.Earlier(2025, 12, 31), openedDay(at("2025-12-31T09:00:00"), now, zone))
    }

    @Test
    fun recentDocumentBecomesCard() {
        val document =
            RecentDocument(
                uri = "content://docs/a.pdf",
                displayName = "a.pdf",
                size = 10,
                lastModified = null,
                fingerprint = "fp",
                page = 11,
                openedAt = 5,
                persisted = false,
            )
        val card = document.toItem(lost = true, thumbnail = null)
        assertEquals(RecentItem("content://docs/a.pdf", "a.pdf", 11, 5, lost = true, persisted = false, null, 0), card)
        assertNull(card.thumbnail)
    }
}
