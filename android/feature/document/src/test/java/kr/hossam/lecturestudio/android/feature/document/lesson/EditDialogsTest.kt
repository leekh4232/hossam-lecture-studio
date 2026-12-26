package kr.hossam.lecturestudio.android.feature.document.lesson

import androidx.compose.foundation.layout.size
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kr.hossam.lecturestudio.android.core.model.lesson.parseLesson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class EditDialogsTest {
    @get:Rule
    val compose = createComposeRule()

    private val restoring = StateRestorationTester(compose)

    /** 창이 넘긴 것. 넘기지 않았으면 빈 목록 */
    private val done = mutableListOf<JsonElement?>()

    private fun show(content: @Composable () -> Unit) = restoring.setContent(content)

    private fun field(text: String) = compose.onNode(hasText(text) and hasSetTextAction())

    private fun tap(text: String) = compose.onNodeWithText(text).performClick()

    private fun json(text: String) = Json.parseToJsonElement(text) as JsonObject

    private val quiz = """{"question":"문제?","choices":["가","나","다"],"answer":2}"""

    private fun showQuiz() {
        val lesson =
            """{"format":"hossam-lecture","version":1,"title":"강의","document":"a.pdf","scenes":[{"id":"q","page":1,"quiz":$quiz}]}"""
        val read = parseLesson(lesson).lesson!!.scenes[0].quiz
        show { QuizDialog(json(quiz), read, hidesMarks = false, onClose = {}) { done += it } }
    }

    @Test
    fun whatWasTypedStaysWhenTheScreenTurns() {
        showQuiz()
        field("문제?").performTextReplacement("적던 문제")
        field("나").performTextReplacement("적던 보기")
        restoring.emulateSavedInstanceStateRestore()
        tap("확인")
        assertEquals(listOf<JsonElement?>(json("""{"question":"적던 문제","choices":["가","적던 보기","다"],"answer":2}""")), done)
    }

    @Test
    fun theAnswerIsPickedAgainWhenItsChoiceIsRemoved() {
        showQuiz()
        compose.onAllNodesWithContentDescription("보기 지우기")[1].performClick()
        for (at in 1..2) compose.onNodeWithContentDescription("보기 ${at}을(를) 정답으로").assertIsNotSelected()
        compose.onNodeWithText("정답인 보기를 다시 고르세요").assertExists()
        compose.onNodeWithText("확인").assertIsNotEnabled()
        compose.onNodeWithContentDescription("보기 2을(를) 정답으로").performClick()
        compose.onNodeWithText("확인").assertIsEnabled()
        tap("확인")
        assertEquals(listOf<JsonElement?>(json("""{"question":"문제?","choices":["가","다"],"answer":2}""")), done)
    }

    @Test
    fun theAnswerFollowsItsChoiceWhenAnotherIsRemoved() {
        showQuiz()
        compose.onAllNodesWithContentDescription("보기 지우기")[0].performClick()
        tap("확인")
        assertEquals(listOf<JsonElement?>(json("""{"question":"문제?","choices":["나","다"],"answer":1}""")), done)
    }

    @Test
    fun noCaptionsOfItsOwnLeavesTheScriptAsTheCaption() {
        show { CaptionsDialog(json("""{"id":"a","text":"대본"}"""), voiceMs = 3000.0, onClose = {}) { done += it } }
        tap("자막을 따로 적기")
        tap("확인")
        assertEquals(emptyList<JsonElement?>(), done)
    }

    @Test
    fun captionsLeftOutOnPurposeAreLeftAlone() {
        show { CaptionsDialog(json("""{"id":"a","text":"대본","captions":[]}"""), voiceMs = 3000.0, onClose = {}) { done += it } }
        tap("확인")
        assertEquals(emptyList<JsonElement?>(), done)
    }

    /** 가로 화면을 세로로 돌림 */
    @Test
    fun whatIsTypedInThePaneStaysWhenThePaneMoves() {
        var room by mutableStateOf(DpSize(400.dp, 300.dp))
        show {
            EditRoom(Modifier.size(room), stage = {}) {
                var text by rememberSaveable { mutableStateOf("적기 전") }
                TextField(text, { text = it })
            }
        }
        field("적기 전").performTextReplacement("적던 글")
        room = DpSize(300.dp, 400.dp)
        field("적던 글").assertExists()
        restoring.emulateSavedInstanceStateRestore()
        field("적던 글").assertExists()
    }

    @Test
    fun captionsAllRemovedStayRemovedWhenTheScreenTurns() {
        val scene = json("""{"id":"a","text":"대본","captions":[{"start_ms":0,"end_ms":1000,"text":"지울 글"}]}""")
        show { CaptionsDialog(scene, voiceMs = 3000.0, onClose = {}) { done += it } }
        compose.onNodeWithContentDescription("자막 지우기").performScrollTo().performClick()
        restoring.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("지울 글").assertDoesNotExist()
        tap("확인")
        assertNull(done.single())
    }
}
