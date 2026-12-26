package kr.hossam.lecturestudio.android.engine.lesson

import android.graphics.Bitmap
import kotlinx.coroutines.runBlocking
import kr.hossam.lecturestudio.android.core.model.lesson.Box
import kr.hossam.lecturestudio.android.core.model.lesson.LessonException
import kr.hossam.lecturestudio.android.core.model.lesson.LessonVideo
import kr.hossam.lecturestudio.android.core.model.lesson.Quiz
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class QuizSheetsTest {
    private val video = LessonVideo(1280, 720, 30, 0)

    private fun quiz(question: String) = Quiz(question, listOf("1", "2"), 1, "", 0.0, 0.0)

    /** `나쁨`이 든 글에서 멈추는 수식 화면 */
    private val stage =
        object : LessonStage {
            var opened = 0

            override suspend fun open(
                document: StageDocument,
                work: suspend (StageScreen) -> Unit,
            ) = error("쓰지 않음")

            override suspend fun openFormulas(
                video: LessonVideo,
                work: suspend (FormulaScreen) -> Unit,
            ) {
                opened++
                work(
                    object : FormulaScreen {
                        override suspend fun read(texts: List<String>): String {
                            if (texts.any { "나쁨" in it }) throw LessonException("멈춤")
                            return JSONArray(texts.map { JSONArray(listOf(it)) }).toString()
                        }

                        override suspend fun place(spots: String) = Unit

                        override suspend fun formulas(box: Box): Bitmap = error("쓰지 않음")
                    },
                )
            }
        }

    /** 고친 강의도 같은 것을 씀 */
    private val sheets = QuizSheets(stage, File("."))

    private fun prepare(vararg questions: String) = runBlocking { sheets.prepare(video, questions.map(::quiz)) }

    @Test
    fun troubleGoesWithTheQuestionThatHadIt() {
        assertNull(prepare("$1$"))
        assertEquals("멈춤", prepare("$1$", "\$나쁨$", "$2$"))
        // 고치지 않은 강의는 웹뷰를 다시 열지 않고 그대로 알림
        assertEquals("멈춤", prepare("$1$", "\$나쁨$", "$2$"))
        assertEquals(2, stage.opened)
        // 문제를 고치거나 지우면 함께 그리지 못한 뒤의 문제도 그림
        assertNull(prepare("$1$", "$3$", "$2$"))
        assertEquals(3, stage.opened)
        assertNull(prepare("$1$"))
    }
}
