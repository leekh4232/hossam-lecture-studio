package kr.hossam.lecturestudio.android

import kotlinx.coroutines.flow.emptyFlow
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
    fun openingSeveralShowsTheFirst() {
        tabs.open("a")
        tabs.openAll(listOf("b", "a", "c", "d").map { WantedTab(it, "$it.pdf", tabs.find(it)) })
        assertEquals(listOf("a", "b", "c", "d"), uris)
        assertEquals("b", tabs.shown?.uri)
        assertEquals("d.pdf", tabs.list.last().name)
    }

    /** 다음 탭을 보임. 화면이 바뀌면 앞 탭의 화면이 사라짐 */
    private fun look(tab: DocumentTab) {
        val before = tabs.shown
        tabs.show(tab)
        tab.onScreen = true
        if (before != null && before !== tab) tabs.leaveScreen(before)
    }

    @Test
    fun onlyTabsSeenLongAgoRest() {
        val names = ('a'..'f').map { it.toString() }
        names.forEach(tabs::open)
        val documents = tabs.list.map { Fake(restable = it.uri != "a").apply { it.document = this } }
        tabs.list.toList().forEach(::look)
        // 보는 f와 그 앞의 셋(c, d, e)은 그대로이고, a는 비울 수 없음
        assertEquals(listOf("b"), names.filterIndexed { i, _ -> documents[i].resting })
        look(tabs.list[1])
        assertEquals(listOf("c"), names.filterIndexed { i, _ -> documents[i].resting })
        // 함께 열어도 맨 앞에 보이는 것만 되살림
        tabs.openAll(listOf("d", "c").map { WantedTab(it, "", tabs.find(it)) })
        assertEquals(listOf("c"), names.filterIndexed { i, _ -> documents[i].resting })
    }

    private class Fake(
        override val asksOnLeave: Boolean = false,
        private val restable: Boolean = false,
    ) : TabDocument {
        val left = mutableListOf<String?>()
        var resting = false
        override val names = emptyFlow<String>()
        override val failed = false
        override val fingerprint = null
        override val losesMarks = false
        override val canRest get() = restable && !resting

        override fun leave(to: String?) {
            left += to
        }

        override suspend fun awaitIdle() = Unit

        override fun rest() {
            resting = true
        }

        override fun wake() {
            resting = false
        }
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
        tabs.open("a")
        val tab = tabs.list.single()
        assertTrue(tabs.mayClose(tab))
        val saved = Fake(asksOnLeave = false).also { tab.document = it }
        assertTrue(tabs.mayClose(tab))
        assertEquals(emptyList<String?>(), saved.left)
        val unsaved = Fake(asksOnLeave = true).also { tab.document = it }
        assertFalse(tabs.mayClose(tab))
        assertEquals(listOf<String?>(null), unsaved.left)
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
