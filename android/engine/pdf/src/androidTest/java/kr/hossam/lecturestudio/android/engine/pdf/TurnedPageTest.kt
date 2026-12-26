package kr.hossam.lecturestudio.android.engine.pdf

import com.artifex.mupdf.fitz.PDFObject
import kr.hossam.lecturestudio.android.core.model.FloatRect
import kr.hossam.lecturestudio.android.core.model.InkStyle
import kr.hossam.lecturestudio.android.core.model.PenKind
import kr.hossam.lecturestudio.android.core.model.Pt
import kr.hossam.lecturestudio.android.engine.api.AnnotCommand
import kr.hossam.lecturestudio.android.engine.api.EditableDocument
import kr.hossam.lecturestudio.android.engine.api.PageAnnot
import kr.hossam.lecturestudio.android.engine.api.PageCommand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

/** 쓴 뒤에 돌리거나 돌아가 있는 쪽의 주석 */
class TurnedPageTest {
    private val turn = PageCommand.Rotate(listOf(0))

    private suspend fun EditableDocument.only(): PageAnnot = annotator.annots(0).single()

    private suspend fun EditableDocument.run(command: AnnotCommand) = assertNull(execute(command))

    private fun pencil(): File =
        edit(blankPdf()) {
            val lines = listOf(100f, 200f).map { y -> listOf(Pt(50f, y), Pt(150f, y)) }
            it.run(AnnotCommand.Ink(0, lines, InkStyle(0, 4f, 1f, PenKind.PENCIL)))
        }

    /** 첫 획의 첫 그림 번호와, 주석의 PDF 좌표 자리 */
    private fun inkIn(file: File): Pair<Int, List<Float>> =
        look(file) { _, page ->
            val ink = page.annotations.single().`object`
            val picture =
                ink
                    .get("HPVPen")
                    .get("Strokes")
                    .get(0)
                    .get("P")
                    .get(0)
            picture.asIndirect() to ink.get("Rect").items().map(PDFObject::asFloat)
        }

    @Test
    fun pencilStaysOnItsLinesAfterThePageTurns() {
        val file = pencil()
        val recolored =
            edit(file) {
                it.execute(turn)
                it.run(AnnotCommand.Color(0, it.only().ref, 0xFF0000))
            }
        // 결을 다시 그리므로 한 칸(0.25pt)쯤 다를 수 있음
        inkIn(file).second.zip(inkIn(recolored).second).forEach { (was, now) -> assertEquals(was, now, 0.5f) }
        val erased =
            edit(file) {
                it.execute(turn)
                it.run(AnnotCommand.Erase(0, it.only().lines[0], 2f, part = false))
            }
        assertEquals(400f, inkIn(erased).second.let { (it[1] + it[3]) / 2 }, 0.5f)
    }

    @Test
    fun picturesAreKeptWhileThePageStays() {
        val file = pencil()
        val recolored = edit(file) { it.run(AnnotCommand.Color(0, it.only().ref, 0xFF0000)) }
        assertEquals(inkIn(file), inkIn(recolored))
        val turned =
            edit(file) {
                it.execute(turn)
                it.run(AnnotCommand.Color(0, it.only().ref, 0xFF0000))
            }
        assertNotEquals(inkIn(file).first, inkIn(turned).first)
    }

    @Test
    fun noteSitsWhereItWasPut() {
        for (rotation in 0..270 step 90) {
            edit(blankPdf(rotation)) {
                it.run(AnnotCommand.AddNote(0, 100f, 150f, "메모"))
                assertEquals("$rotation", FloatRect(100f, 150f, 116f, 166f), it.only().rect)
            }
        }
    }

    @Test
    fun turnedTextBoxKeepsWhereItsTextStarts() {
        edit(blankPdf()) {
            it.run(AnnotCommand.Write(0, FloatRect(100f, 200f, 200f, 220f), "one", 12f, 0))
            it.execute(turn)
            val before = it.only()
            it.run(AnnotCommand.Contents(0, before.ref, "one\ntwo\nthree\nfour", FloatRect(0f, 0f, 50f, 50f), 12f))
            val now = it.only().rect
            // 글이 위에서 아래로 가므로 줄은 왼쪽으로 늘어남
            assertEquals(before.rect.copy(left = now.left), now)
            assertEquals(true, now.width > 4 * 12f)
        }
    }

    @Test
    fun newTextBoxStaysOnThePage() {
        val seen = FloatRect(360f, 100f, 398f, 120f)
        edit(blankPdf()) {
            it.run(AnnotCommand.Write(0, seen, "가나다라마", 12f, 0, wrap = true))
            val rect = it.only().rect
            assertEquals(400f, rect.right, 0.01f)
            assertEquals(true, rect.width > 5 * 12f)
        }
        // 화면에서 한 줄에 들어간 글은 누른 자리에 그대로 둠
        edit(blankPdf()) {
            it.run(AnnotCommand.Write(0, seen, "가나다라마", 12f, 0))
            assertEquals(seen.left, it.only().rect.left, 0.01f)
        }
    }
}
