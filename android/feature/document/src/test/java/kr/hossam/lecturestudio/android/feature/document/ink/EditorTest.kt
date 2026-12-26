package kr.hossam.lecturestudio.android.feature.document.ink

import kr.hossam.lecturestudio.android.core.model.FloatRect
import kr.hossam.lecturestudio.android.core.model.PageSize
import kr.hossam.lecturestudio.android.engine.api.AnnotCommand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorTest {
    /** 폭 400pt인 쪽의 x=300에 [width]pt만큼 쓴 새 글 상자 */
    private fun written(width: Float): AnnotCommand.Write {
        val editor = TextEditor(page = 0, FloatRect(300f, 50f, 400f, 50f), size = 12f, color = 0)
        editor.state.edit { append("글") }
        editor.laidOut = PageSize(width, 14f)
        return editor.command() as AnnotCommand.Write
    }

    @Test
    fun aNewTextBoxIsAsWideAsItsText() {
        val command = written(50f)
        assertFalse(command.wrap)
        assertEquals(355f, command.rect.right, 0.01f)
    }

    @Test
    fun aNewTextBoxBreaksItsLinesAtTheEndOfThePage() {
        val command = written(100f)
        assertTrue(command.wrap)
        assertEquals(400f, command.rect.right, 0.01f)
    }
}
