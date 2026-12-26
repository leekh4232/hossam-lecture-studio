package kr.hossam.lecturestudio.android.engine.lesson

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import kr.hossam.lecturestudio.android.core.model.lesson.LessonVideo
import kr.hossam.lecturestudio.android.core.model.lesson.Quiz

/** 수식이 놓인 자리. [size]는 글자의 크기이고 [baseline]은 글의 밑줄 */
internal class Spot(
    val formula: Formula,
    val size: Float,
    val left: Float,
    val baseline: Float,
)

/** 멈춤 문제의 글. 차례는 [QuizTexts.of]가 받는 것과 같음 */
internal class QuizTexts(
    val question: QuizText,
    val choices: List<QuizText>,
    val explain: QuizText,
) {
    companion object {
        /** 문제, 보기, 설명의 차례로 적은 글 */
        fun written(quiz: Quiz) = listOf(quiz.question) + quiz.choices + quiz.explain

        fun of(texts: List<QuizText>) = QuizTexts(texts.first(), texts.subList(1, texts.lastIndex), texts.last())
    }
}

/** 누를 수 있는 보기의 상자와 화면 낭독이 읽을 이름 */
class Choice(
    val box: RectF,
    val name: String,
)

/** 수식만 그린 투명한 그림과 영상에서의 자리 */
internal class FormulaPicture(
    val picture: Bitmap,
    val place: RectF,
    /** 정답을 보일 때만 보이는지 */
    val answers: Boolean,
)

/**
 * 멈춤 문제의 화면(docs/LESSON.md 「멈춤 문제」). 영상에 남으므로 모양은 PC판과 같음. 자리는 영상의 px.
 * 정답과 설명의 자리까지 처음부터 비워 두어, 정답을 보일 때 문제와 보기가 움직이지 않음
 */
internal class QuizSheet(
    private val video: LessonVideo,
    private val quiz: Quiz,
    private val texts: QuizTexts = QuizTexts.of(QuizTexts.written(quiz).map(::QuizText)),
) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
    private val layout: Layout = sizes().map(::Layout).run { firstOrNull { it.height <= room } ?: last() }

    private val room get() = video.height * ROOM

    /** 글자를 가장 작게 해도 넘치면 거짓 */
    val fits get() = layout.height <= room

    /** 보기의 상자 */
    val choices: List<Choice> get() = layout.boxes.mapIndexed { i, box -> Choice(box, layout.choices[i].text.spoken) }

    /** 문제와 보기에 든 수식의 자리 */
    val asked get() = (layout.choices + layout.question).flatMap { it.spots }

    /** 설명에 든 수식의 자리 */
    val explained get() = layout.explain.spots

    /** 문제와 보기의 수식과 설명의 수식을 가르는 높이. 둘 사이에 「정답 N번」이 있음 */
    val split get() = (layout.answer.top + layout.answer.bottom) / 2

    /** [formulas]는 [asked]와 [explained]의 자리에 그린 수식. [left]는 보일 남은 시간(초). [answered]면 정답과 설명을 보임. [picked]는 앱에서 고른 보기(1부터) */
    fun draw(
        canvas: Canvas,
        left: Int?,
        answered: Boolean,
        picked: Int?,
        formulas: List<FormulaPicture>,
    ) {
        canvas.drawColor(Color.WHITE)
        layout.question.draw(canvas)
        layout.boxes.forEachIndexed { i, box ->
            val tone =
                when {
                    answered && i + 1 == quiz.answer -> RIGHT
                    answered && i + 1 == picked -> WRONG
                    else -> PLAIN
                }
            paint.style = Paint.Style.FILL
            paint.color = tone.back
            canvas.drawRect(box, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = video.height * BORDER
            paint.color = tone.line
            canvas.drawRect(box, paint)
            layout.choices[i].draw(canvas)
            if (tone === WRONG) canvas.write(PICKED, box.right - layout.side, box.centerY(), layout.small, tone.line, Paint.Align.RIGHT)
        }
        if (answered) {
            layout.answer.draw(canvas)
            layout.explain.draw(canvas)
        }
        for (drawn in formulas) if (answered || !drawn.answers) canvas.drawBitmap(drawn.picture, null, drawn.place, smooth)
        if (left != null) {
            val size = video.height * COUNT
            canvas.write("남은 시간 ${left}초", video.width - size, size * 1.5f, size, INK, Paint.Align.RIGHT)
        }
    }

    /** 가운데의 높이가 [middle]인 한 줄 */
    private fun Canvas.write(
        text: String,
        x: Float,
        middle: Float,
        size: Float,
        color: Int,
        align: Paint.Align = Paint.Align.LEFT,
        weight: Int = NORMAL,
    ) {
        set(size, weight)
        paint.style = Paint.Style.FILL
        paint.color = color
        paint.textAlign = align
        drawText(text, x, middle - (paint.ascent() + paint.descent()) / 2, paint)
    }

    private fun set(
        size: Float,
        weight: Int,
    ) {
        paint.textSize = size
        paint.typeface = Typeface.create(Typeface.SANS_SERIF, weight, false)
    }

    /** 줄을 바꾼 글 한 덩이. [width]보다 넓은 수식은 그것만 줄임 */
    private inner class Block(
        val text: QuizText,
        private val left: Float,
        val top: Float,
        private val width: Float,
        private val size: Float,
        private val weight: Int = NORMAL,
        private val color: Int = INK,
    ) {
        private val lines: List<Line>
        val bottom: Float

        /** 수식이 놓인 자리 */
        val spots = mutableListOf<Spot>()

        init {
            set(size, weight)
            val words = text.text
            val wrapped = if (words.isEmpty()) emptyList() else words.split('\n').flatMap { wrapped(it, width, ::measure, ::fitting) }
            // 줄의 가운데에서 밑줄까지
            val drop = -(paint.ascent() + paint.descent()) / 2
            // 줄보다 높은 수식 때문에 더 벌어진 만큼
            var extra = 0f
            lines =
                wrapped.mapIndexed { i, line ->
                    val runs = text.runs(line)
                    val sizes = runs.mapNotNull { run -> formulaOf(run)?.let { it to sizeOf(it) } }
                    extra += sizes.maxOfOrNull { (it, size) -> it.up * size - (this.size * LINE / 2 + drop) }?.coerceAtLeast(0f) ?: 0f
                    val middle = top + size * LINE * (i + 0.5f) + extra
                    extra += sizes.maxOfOrNull { (it, size) -> it.down * size - (this.size * LINE / 2 - drop) }?.coerceAtLeast(0f) ?: 0f
                    var x = left
                    val pieces = mutableListOf<Pair<String, Float>>()
                    for (run in runs) {
                        val formula = formulaOf(run)
                        if (formula == null) pieces += run to x else spots += Spot(formula, sizeOf(formula), x, middle + drop)
                        x += widthOf(run)
                    }
                    Line(pieces, middle)
                }
            bottom = top + (lines.size * size * LINE + extra)
        }

        private fun formulaOf(run: String) = text.formulas[run[0]]

        private fun sizeOf(formula: Formula) = minOf(size, width / formula.width)

        private fun widthOf(run: String) = formulaOf(run)?.let { minOf(it.width * size, width) } ?: paint.measureText(run)

        private fun measure(line: String) = text.runs(line).map(::widthOf).sum()

        private fun fitting(line: String): Int =
            if (text.formulas.isEmpty()) {
                paint.breakText(line, true, width, null)
            } else {
                (line.length downTo 1).firstOrNull { !line[it - 1].isHighSurrogate() && measure(line.take(it)) <= width } ?: 1
            }

        fun draw(canvas: Canvas) =
            lines.forEach { line -> line.pieces.forEach { (run, x) -> canvas.write(run, x, line.middle, size, color, weight = weight) } }
    }

    private class Line(
        val pieces: List<Pair<String, Float>>,
        val middle: Float,
    )

    /** 모든 글자를 [scale]배로 했을 때의 자리 */
    private inner class Layout(
        scale: Float,
    ) {
        private val h = video.height * scale
        private val left = video.width * (1 - WIDTH) / 2
        private val width = video.width * WIDTH
        val side = h * SIDE
        val small = h * SMALL

        /** 처음부터 끝까지의 높이. 자리를 정하려면 먼저 알아야 하므로 0에서 한 번 놓아 봄 */
        val height: Float
        val question: Block
        val boxes: List<RectF>
        val choices: List<Block>
        val answer: Block
        val explain: Block

        init {
            val trial = Rows(0f)
            height = trial.explain.bottom
            val rows = Rows((video.height - height) / 2)
            question = rows.question
            boxes = rows.boxes
            choices = rows.choices
            answer = rows.answer
            explain = rows.explain
        }

        private inner class Rows(
            top: Float,
        ) {
            val question = Block(texts.question, left, top, width, h * QUESTION, BOLD)
            val boxes = mutableListOf<RectF>()
            val choices = mutableListOf<Block>()
            val answer: Block
            val explain: Block

            init {
                set(small, NORMAL)
                val within = width - side * 3 - paint.measureText(PICKED)
                var next = question.bottom + h * GAP * 2
                texts.choices.forEachIndexed { i, choice ->
                    val numbered = QuizText("${i + 1}. ${choice.text}", choice.formulas)
                    val block = Block(numbered, left + side, next + h * PAD, within, h * CHOICE)
                    choices += block
                    boxes += RectF(left, next, left + width, block.bottom + h * PAD)
                    next = boxes.last().bottom + h * GAP
                }
                answer = Block(QuizText("정답 ${quiz.answer}번"), left, next + h * GAP, width, h * CHOICE, BOLD, RIGHT.line)
                explain = Block(texts.explain, left, answer.bottom, width, h * EXPLAIN)
            }
        }
    }

    private class Tone(
        val back: Int,
        val line: Int,
    )

    private companion object {
        const val INK = 0xFF1F2937.toInt()
        val PLAIN = Tone(Color.WHITE, 0xFFCBD5E1.toInt())
        val RIGHT = Tone(0xFFDCFCE7.toInt(), 0xFF16A34A.toInt())
        val WRONG = Tone(0xFFFEE2E2.toInt(), 0xFFDC2626.toInt())
        const val PICKED = "고른 답"
        const val NORMAL = 400
        const val BOLD = 700

        /** 폭과 높이에서 쓰는 만큼. 위쪽은 남은 시간의 자리 */
        const val WIDTH = 0.8f
        const val ROOM = 0.82f

        // 영상의 높이에 견준 크기
        const val QUESTION = 0.055f
        const val CHOICE = 0.042f
        const val EXPLAIN = 0.036f
        const val COUNT = 0.036f
        const val SMALL = 0.03f
        const val GAP = 0.02f
        const val PAD = 0.014f
        const val SIDE = 0.024f
        const val BORDER = 0.003f

        /** 글자의 크기에 견준 줄의 높이 */
        const val LINE = 1.4f

        /** 넘치면 5%씩 절반까지 줄임 */
        fun sizes() = (20 downTo 10).map { it / 20f }.asSequence()
    }
}
