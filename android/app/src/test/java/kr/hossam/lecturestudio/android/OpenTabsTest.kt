package kr.hossam.lecturestudio.android

import kotlinx.coroutines.flow.emptyFlow
import kr.hossam.lecturestudio.android.core.data.settings.Settings
import kr.hossam.lecturestudio.android.feature.document.TabDocument
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenTabsTest {
    // 열고 닫은 차례
    private val held = mutableListOf<String>()
    private val tabs = OpenTabs(onOpened = { held += it }, onClosed = { held -= it })

    private val uris get() = tabs.list.map { it.uri }

    @Test
    fun newTabGoesLastAndIsShown() {
        tabs.open("a")
        tabs.open("b")
        assertEquals(listOf("a", "b"), uris)
        assertEquals("b", tabs.shown?.uri)
    }

    @Test
    fun freshNoteIsTakenOnce() {
        tabs.fresh = "a"
        assertEquals(listOf(false, true, false), listOf("b", "a", "a").map(tabs::takeFresh))
    }

    @Test
    fun openingSeveralFillsTheRoomAndShowsTheFirst() {
        tabs.open("a")
        val wanted = listOf("b", "a", "c", "d").map { WantedTab(it, "$it.pdf", tabs.find(it)) }
        assertEquals(1, tabs.openAll(wanted, Settings(tabs = true, maxTabs = 3)))
        assertEquals(listOf("a", "b", "c"), uris)
        assertEquals("b", tabs.shown?.uri)
        assertEquals("c.pdf", tabs.list.last().name)
    }

    @Test
    fun openingSeveralWithoutRoomKeepsTheShownOne() {
        listOf("a", "b").forEach { tabs.open(it) }
        assertEquals(1, tabs.openAll(listOf(WantedTab("c", "", null)), Settings(tabs = true, maxTabs = 2)))
        assertEquals("b", tabs.shown?.uri)
    }

    @Test
    fun closingShownTabShowsTheNextOne() {
        listOf("a", "b", "c").forEach(tabs::open)
        tabs.show(tabs.list[1])
        tabs.close(tabs.list[1])
        assertEquals("c", tabs.shown?.uri)
        tabs.close(tabs.list[1])
        assertEquals("a", tabs.shown?.uri)
        assertEquals(listOf("a"), held)
    }

    @Test
    fun unsavedDocumentIsAskedBeforeItCloses() {
        val left = mutableListOf<String?>()

        class Fake(
            override val asksOnLeave: Boolean,
        ) : TabDocument {
            override val names = emptyFlow<String>()
            override val failed = false
            override val fingerprint = null
            override val losesMarks = false

            override fun leave(to: String?) {
                left += to
            }

            override suspend fun awaitIdle() = Unit
        }
        tabs.open("a")
        val tab = tabs.list.single()
        assertTrue(tabs.mayClose(tab))
        tab.document = Fake(asksOnLeave = false)
        assertTrue(tabs.mayClose(tab))
        assertEquals(emptyList<String?>(), left)
        tab.document = Fake(asksOnLeave = true)
        assertFalse(tabs.mayClose(tab))
        assertEquals(listOf<String?>(null), left)
    }

    @Test
    fun closingHiddenTabKeepsTheShownOne() {
        listOf("a", "b").forEach(tabs::open)
        val shown = tabs.shown
        tabs.close(tabs.list[0])
        assertSame(shown, tabs.shown)
    }

    @Test
    fun movedTabStaysOpenUnderNewAddress() {
        listOf("a", "b").forEach(tabs::open)
        val tab = tabs.list[0]
        val key = tab.key
        tabs.move(tab, "c")
        assertSame(tab, tabs.find("c"))
        assertEquals(listOf("c", "b"), uris)
        assertEquals(key, tab.key)
        assertEquals(setOf("b", "c"), held.toSet())
    }

    @Test
    fun lastClosedTabStaysWhileItsScreenGoesAway() {
        tabs.open("a")
        val tab = tabs.list.single()
        tab.onScreen = true
        tabs.close(tab)
        assertEquals(emptyList<DocumentTab>(), tabs.list)
        assertSame(tab, tabs.shown)
    }

    @Test
    fun replacedTabKeepsItsPlace() {
        listOf("a", "b", "c").forEach(tabs::open)
        tabs.replace(tabs.list[1], "d")
        assertEquals(listOf("a", "d", "c"), uris)
        assertEquals("d", tabs.shown?.uri)
        assertEquals(setOf("a", "c", "d"), held.toSet())
    }

    @Test
    fun reopeningTheSameFileInItsPlaceKeepsItHeld() {
        tabs.open("a")
        val old = tabs.list.single()
        tabs.replace(old, "a")
        assertEquals(listOf("a"), uris)
        assertEquals(listOf("a"), held)
        assertNotSame(old, tabs.shown)
    }
}
