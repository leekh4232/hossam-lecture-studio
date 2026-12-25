package kr.hossam.lecturestudio.android.engine.api

import kr.hossam.lecturestudio.android.core.model.FloatRect
import kr.hossam.lecturestudio.android.core.model.InkStyle
import kr.hossam.lecturestudio.android.core.model.NoteKind
import kr.hossam.lecturestudio.android.core.model.NotePage
import kr.hossam.lecturestudio.android.core.model.NoteSize
import kr.hossam.lecturestudio.android.core.model.NoteStyle
import kr.hossam.lecturestudio.android.core.model.PenKind
import kr.hossam.lecturestudio.android.core.model.Pt
import kr.hossam.lecturestudio.android.core.model.ShapeKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentCommandTest {
    private val note = AnnotCommand.AddNote(page = 2, x = 10.5f, y = 20f, text = "첫 줄\n\"둘째\" 줄")

    @Test
    fun oneLineAndBack() {
        val line = note.encode()
        assertFalse('\n' in line)
        assertEquals(note, decodeCommand(line))
    }

    @Test
    fun everyCommandComesBack() {
        val line = listOf(Pt(1f, 2.5f), Pt(3f, 4f))
        val ink = AnnotCommand.Ink(0, listOf(line), InkStyle(0xFF0000, 2f, 0.5f), joinTo = 7)
        val commands =
            listOf(
                ink,
                ink.copy(lines = listOf(listOf(Pt(1f, 2f, 0.8f, 40f))), style = InkStyle(0, 1.5f, 1f, PenKind.PENCIL)),
                AnnotCommand.Highlight(line[0], line[1], orElse = ink.copy(joinTo = null)),
                AnnotCommand.Erase(1, line, 6f, part = true),
                AnnotCommand.Erase(1, line, 6f, part = true, marks = true),
                AnnotCommand.ClearInk(1),
                AnnotCommand.Move(1, 7, FloatRect(1f, 2f, 3f, 4f)),
                AnnotCommand.Turn(1, 7, 90f),
                AnnotCommand.Color(1, 7, 0x00FF00),
                AnnotCommand.Width(1, 7, 3f),
                AnnotCommand.Delete(1, 7),
                AnnotCommand.Mark(1, MarkKind.UNDERLINE, listOf(FloatRect(1f, 2f, 3f, 4f)), 0xFF0000),
                AnnotCommand.Write(1, FloatRect(1f, 2f, 3f, 4f), "글\n상자", 12f, 0x0000FF),
                AnnotCommand.Contents(1, 7, "고침", FloatRect(1f, 2f, 3f, 4f), size = 14f),
                AnnotCommand.Contents(1, 7, "메모"),
                AnnotCommand.Shape(1, ShapeKind.ARROW, line[0], line[1], 0x0000FF),
                AnnotCommand.Picture(1, FloatRect(1f, 2f, 3f, 4f), data = "iVBORw=="),
                AnnotCommand.Picture(1, FloatRect(1f, 2f, 3f, 4f), degrees = 90f, source = 12),
                AnnotCommand.Fill(1, 9, "홍길동"),
                AnnotCommand.Toggle(1, 9),
                AnnotCommand.Undo,
                AnnotCommand.Redo,
                PageCommand.Blank(at = 0),
                PageCommand.Delete(listOf(1, 2)),
                PageCommand.Rotate(listOf(1)),
                PageCommand.Move(listOf(1, 4), at = 0),
                PageCommand.Insert(at = 3, path = "/a/b.pdf"),
                PageCommand.Note(
                    at = 2,
                    NotePage(NoteStyle(NoteKind.WEEK, wide = true, mondayFirst = true, NoteSize.SCREEN), day = 20_810),
                ),
            )
        assertEquals(commands, commands.map { decodeCommand(it.encode()) })
    }

    /** 펜 종류와 필압이 없던 0.1.4까지의 임시 보관 기록 */
    @Test
    fun oldInkIsReadAsBallpoint() {
        val line = """{"type":"ink","page":0,"lines":[[{"x":1.0,"y":2.5}]],"style":{"color":255,"width":2.0,"opacity":1.0}}"""
        assertEquals(AnnotCommand.Ink(0, listOf(listOf(Pt(1f, 2.5f))), InkStyle(255, 2f, 1f)), decodeCommand(line))
        // 볼펜은 지금도 같은 꼴로 적음
        assertEquals(line, decodeCommand(line)?.encode())
    }

    @Test
    fun passwordStaysOutOfTheLog() {
        val insert = PageCommand.Insert(at = 3, path = "/a/b.pdf", password = "secret")
        assertFalse("secret" in insert.encode())
        assertEquals(insert.copy(password = null), decodeCommand(insert.encode()))
    }

    @Test
    fun moveCountsLandingWithoutMovedPages() {
        assertEquals(1, PageCommand.Move(listOf(0, 1), at = 3).landing)
        assertEquals(1, PageCommand.Move(listOf(3), at = 1).landing)
        assertTrue(PageCommand.Move(listOf(0, 2), at = 1).moves)
        assertFalse(PageCommand.Move(listOf(1, 2), at = 1).moves)
        assertFalse(PageCommand.Move(listOf(1, 2), at = 3).moves)
    }

    @Test
    fun undoneChangesAreNotCounted() {
        assertEquals(0, listOf(note, AnnotCommand.Undo).changeCount())
        assertEquals(1, listOf(note, AnnotCommand.Undo, AnnotCommand.Redo).changeCount())
        assertEquals(2, listOf(note, note, AnnotCommand.Undo, note).changeCount())
    }

    @Test
    fun brokenOrUnknownLineIsNull() {
        assertNull(decodeCommand(note.encode().dropLast(5)))
        assertNull(decodeCommand("""{"type":"later"}"""))
        assertNull(decodeCommand(""))
    }
}
