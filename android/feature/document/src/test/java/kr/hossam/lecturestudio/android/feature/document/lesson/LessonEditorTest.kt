package kr.hossam.lecturestudio.android.feature.document.lesson

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.serialization.json.JsonPrimitive
import kr.hossam.lecturestudio.android.core.model.lesson.LessonDraft
import kr.hossam.lecturestudio.android.core.ui.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 앞의 고침을 검사하는 동안 온 고침 */
class LessonEditorTest {
    private val text =
        """{"format":"hossam-lecture","version":1,"title":"강의","document":"a.md","scenes":[
            {"id":"a","text":"처음","steps":[{"do":"box"},{"do":"circle"},{"do":"arrow"}]},{"id":"b"}]}"""

    private var checking = CompletableDeferred<Unit>()
    private val said = mutableListOf<Int>()
    private var paused = 0
    private val screen =
        object : EditedScreen {
            override val ready = null
            override var scene = 0
            override val now = 0.0

            override suspend fun revise(
                draft: LessonDraft,
                scene: Int,
            ) {
                checking.await()
                this.scene = scene
            }

            override fun pause() {
                paused++
            }

            override fun say(text: Int) {
                said += text
            }
        }
    private val editor = LessonEditor(text, screen, CoroutineScope(Job() + Dispatchers.Unconfined))

    @Test
    fun whatIsTypedDuringACheckIsKept() {
        editor.setField("lead_ms", JsonPrimitive(500))
        editor.setText("고친 대본")
        editor.setField("chapter", JsonPrimitive("새 챕터"))
        assertTrue(editor.busy)
        checking.complete(Unit)
        assertFalse(editor.busy)
        val scene = editor.draft.scene(0)
        assertEquals(listOf("500", "\"고친 대본\"", "\"새 챕터\""), listOf("lead_ms", "text", "chapter").map { scene[it].toString() })
        // 되돌리기는 고친 것마다 하나임
        repeat(3) { editor.undo() }
        assertEquals(LessonDraft.of(text), editor.draft)
        assertFalse(editor.canUndo)
        assertEquals(emptyList<Int>(), said)
    }

    @Test
    fun aMarkRemovedTwiceDuringACheckTakesNoOtherMark() {
        editor.pick(1)
        editor.removeStep()
        editor.removeStep()
        checking.complete(Unit)
        assertEquals(listOf("box", "arrow"), List(editor.draft.stepCount(0)) { (editor.draft.step(0, it)["do"] as JsonPrimitive).content })
        assertEquals(listOf(R.string.edit_failed), said)
    }

    @Test
    fun aCheckThatFailsDoesNotStopTheNext() {
        checking.completeExceptionally(IllegalStateException("웹뷰"))
        editor.setText("검사하지 못함")
        assertEquals(listOf(R.string.edit_failed), said)
        checking = CompletableDeferred(Unit)
        editor.setText("다시")
        assertEquals("\"다시\"", editor.draft.scene(0)["text"].toString())
    }

    @Test
    fun typingStopsThePlaying() {
        editor.startTyping()
        assertEquals(1, paused)
    }
}
