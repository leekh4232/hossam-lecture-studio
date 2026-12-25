package kr.hossam.lecturestudio.android.feature.explorer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class FolderTreeTest {
    private val top = File("/storage/emulated/0")
    private val download = File(top, "Download")
    private val lecture = File(download, "강의")
    private val downloads = Place(PlaceKind.DOWNLOADS, download)
    private val volume = Place(PlaceKind.VOLUME, top, "내장 저장공간")
    private val places = listOf(downloads, volume)

    @Test
    fun staysUnderPickedRoot() {
        assertEquals(Node(downloads, lecture), nodeFor(lecture, places, now = null))
        assertEquals(Node(volume, lecture), nodeFor(lecture, places, now = volume))
        // 다운로드보다 위로 올라가면 내장 저장공간으로 옮김
        assertEquals(Node(volume, top), nodeFor(top, places, now = downloads))
        assertNull(nodeFor(File("/data"), places, now = null))
    }

    @Test
    fun ancestorsReachRoot() {
        assertEquals(listOf(top, download).map { Node(volume, it) }, ancestors(Node(volume, lecture)))
        assertEquals(emptyList<Node>(), ancestors(Node(downloads, download)))
    }

    @Test
    fun rowsFollowExpandedFolders() {
        val children = mapOf(download to listOf(lecture), lecture to emptyList())
        val rows = treeRows(places, setOf(Node(downloads, download)), children)
        assertEquals(listOf(download, lecture, top), rows.map { it.node.folder })
        assertEquals(listOf(0, 1, 0), rows.map { it.depth })
        assertEquals(listOf(true, false, true), rows.map { it.expandable })
    }

    @Test
    fun trailStartsAtVolume() {
        assertEquals(listOf(top, download, lecture), trail(lecture, top))
        assertEquals(listOf(top), trail(top, top))
    }
}
