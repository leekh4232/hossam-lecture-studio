package kr.hossam.lecturestudio.android.engine.lesson

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.RectF
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kr.hossam.lecturestudio.android.core.model.lesson.Box
import kr.hossam.lecturestudio.android.core.model.lesson.LessonException
import kr.hossam.lecturestudio.android.core.model.lesson.LessonVideo
import kr.hossam.lecturestudio.android.core.model.lesson.Quiz
import org.json.JSONArray
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** 멈춤 문제의 화면들. 수식은 웹뷰로 그려 [work] 폴더에 두고, 재생과 영상이 같은 그림을 씀 */
internal class QuizSheets(
    private val stage: LessonStage,
    private val work: File,
) {
    private class Drawn(
        val sheet: QuizSheet,
        val pictures: List<Saved>,
        /** 수식을 그리지 못해 적은 글로 보이는 까닭. 모두 그렸으면 null */
        val trouble: String? = null,
    )

    private class Saved(
        val file: File,
        val place: RectF,
        val answers: Boolean,
    )

    private val sheets = ConcurrentHashMap<Pair<LessonVideo, Quiz>, Drawn>()
    private val pictures =
        Kept<Drawn, List<FormulaPicture>>({}) { drawn ->
            drawn.pictures.map {
                val picture = BitmapFactory.decodeFile(it.file.path) ?: throw IOException("수식 그림을 읽지 못했습니다")
                FormulaPicture(picture, it.place, it.answers)
            }
        }
    private var saved = 0

    /** [quizzes]의 화면을 준비함. 수식이 없으면 웹뷰를 열지 않음. 수식을 그리지 못했으면 그 까닭을 돌려줌 */
    suspend fun prepare(
        video: LessonVideo,
        quizzes: List<Quiz>,
    ): String? {
        val trouble = { quizzes.firstNotNullOfOrNull { sheets[video to it]?.trouble } }
        val (written, plain) = quizzes.filter { !sheets.containsKey(video to it) }.partition { QuizTexts.written(it).any(::mayHaveFormula) }
        for (quiz in plain) drawn(video, quiz)
        if (written.isEmpty()) return trouble()
        // 앞서 다른 문제 때문에 함께 그리지 못한 것도 다시 그림
        val waiting = (written + quizzes.filter { sheets[video to it]?.trouble != null }).distinct().toMutableList()
        try {
            stage.openFormulas(video) { screen ->
                for (quiz in waiting.toList()) {
                    val texts = quizTextsIn(screen.read(QuizTexts.written(quiz)))
                    val sheet = QuizSheet(video, quiz, QuizTexts.of(texts))
                    sheets[video to quiz] = Drawn(sheet, draw(screen, video, sheet))
                    waiting -= quiz
                }
            }
        } catch (e: LessonException) {
            // 수식을 못 그려도 강의는 엶. 적은 글 그대로 보임
            for (quiz in waiting) sheets[video to quiz] = Drawn(QuizSheet(video, quiz), emptyList(), e.message)
        }
        return trouble()
    }

    fun get(
        video: LessonVideo,
        quiz: Quiz,
    ): QuizSheet = drawn(video, quiz).sheet

    /** 준비하지 못한 문제는 적은 글 그대로 */
    private fun drawn(
        video: LessonVideo,
        quiz: Quiz,
    ) = sheets.getOrPut(video to quiz) { Drawn(QuizSheet(video, quiz), emptyList()) }

    suspend fun formulas(
        video: LessonVideo,
        quiz: Quiz,
    ): List<FormulaPicture> = withContext(Dispatchers.IO) { pictures.get(drawn(video, quiz)) }

    /** 수식을 모두 제자리에 놓고, 처음부터 보이는 것과 정답을 보일 때 보이는 것을 나누어 받음 */
    private suspend fun draw(
        screen: FormulaScreen,
        video: LessonVideo,
        sheet: QuizSheet,
    ): List<Saved> {
        val spots = sheet.asked + sheet.explained
        if (spots.isEmpty()) return emptyList()
        val css = FORMULA_LONG / maxOf(video.width, video.height)
        val placed = spots.map { JSONArray(listOf(it.formula.index, it.size * css, it.left * css, it.baseline * css)) }
        screen.place(JSONArray(placed).toString())
        val bottomMost = video.height.toFloat()
        val split = sheet.split.coerceIn(0f, bottomMost)
        val areas =
            listOf(
                Triple(sheet.asked, 0f..split, false),
                Triple(sheet.explained, split..bottomMost, true),
            )
        return areas.mapNotNull { (inside, range, answers) ->
            if (inside.isEmpty()) return@mapNotNull null
            // 획이 수식의 자리 밖으로 조금 나갈 수 있음
            val top = inside.minOf { it.baseline - (it.formula.up + SPARE) * it.size }.coerceIn(range)
            val bottom = inside.maxOf { it.baseline + (it.formula.down + SPARE) * it.size }.coerceIn(range)
            // 화면을 넘친 설명
            if (bottom - top < 1) return@mapNotNull null
            val place = RectF(0f, top, video.width.toFloat(), bottom)
            val picture = screen.formulas(Box(0.0, top * css, video.width * css, bottom * css))
            val file = File(work, "formula-${saved++}.png")
            save(picture, file)
            Saved(file, place, answers)
        }
    }

    private companion object {
        const val SPARE = 0.3f
    }
}

/** 투명한 곳에 그린 그림. 흰 바탕과 검은 바탕에 그린 둘을 견주어 얼마나 비치는지 셈 */
fun clearOf(
    onWhite: Bitmap,
    onBlack: Bitmap,
): Bitmap {
    val (width, height) = onWhite.width to onWhite.height
    val light = IntArray(width * height).also { onWhite.getPixels(it, 0, width, 0, 0, width, height) }
    val dark = IntArray(width * height).also { onBlack.getPixels(it, 0, width, 0, 0, width, height) }
    for (i in light.indices) light[i] = clearOf(light[i], dark[i])
    return Bitmap.createBitmap(light, width, height, Bitmap.Config.ARGB_8888)
}

/** 흰 바탕의 [light]와 검은 바탕의 [dark]로 보인 점의 색과 비치는 정도 */
internal fun clearOf(
    light: Int,
    dark: Int,
): Int {
    fun part(
        color: Int,
        shift: Int,
    ) = color shr shift and 0xFF
    val alpha = (255 - SHIFTS.sumOf { part(light, it) - part(dark, it) } / 3).coerceIn(0, 255)
    if (alpha == 0) return 0
    return SHIFTS.fold(alpha shl 24) { color, shift -> color or ((part(dark, shift) * 255 / alpha).coerceAtMost(255) shl shift) }
}

private val SHIFTS = listOf(16, 8, 0)
