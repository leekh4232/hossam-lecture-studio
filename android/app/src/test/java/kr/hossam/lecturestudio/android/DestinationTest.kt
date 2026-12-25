package kr.hossam.lecturestudio.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DestinationTest {
    @Test
    fun documentGoesAboveHomeOnce() {
        val stack = mutableListOf<Destination>(Destination.Home)
        stack.showDocument()
        stack.showDocument()
        assertEquals(listOf(Destination.Home, Destination.Document), stack)
    }

    @Test
    fun documentClosesWhatIsAboveIt() {
        val stack =
            mutableListOf(Destination.Home, Destination.Document, Destination.Explorer, Destination.Settings, Destination.Feedback)
        stack.showDocument()
        assertEquals(listOf(Destination.Home, Destination.Document), stack)
    }

    @Test
    fun emptyStackGetsHomeBelow() {
        val stack = mutableListOf<Destination>()
        stack.showDocument()
        assertEquals(listOf(Destination.Home, Destination.Document), stack)
    }

    @Test
    fun settingsOpenOnceAboveDocument() {
        val stack = mutableListOf<Destination>(Destination.Home, Destination.Document)
        stack.showSettings()
        stack.showSettings()
        assertEquals(listOf(Destination.Home, Destination.Document, Destination.Settings), stack)
    }

    @Test
    fun encodeAndDecodeRoundTrip() {
        val all = listOf(Destination.Home, Destination.Document, Destination.Settings, Destination.Explorer, Destination.Feedback)
        for (destination in all) {
            assertEquals(destination, decodeDestination(destination.encode()))
        }
        assertNull(decodeDestination("unknown"))
    }
}
