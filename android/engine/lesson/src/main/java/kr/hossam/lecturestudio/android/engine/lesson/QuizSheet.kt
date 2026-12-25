package kr.hossam.lecturestudio.android.engine.lesson

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import kr.hossam.lecturestudio.android.core.model.lesson.LessonVideo
import kr.hossam.lecturestudio.android.core.model.lesson.Quiz

/**
 * 멈춤 문제의 화면(docs/LESSON.md 「멈춤 문제」). 영상에 남으므로 모양은 PC판과 같음. 자리는 영상의 px.
 * 정답과 설명의 자리까지 처음부터 비워 두어, 정답을 보일 때 문제와 보기가 움직이지 않음
 */
internal class QuizSheet(
    private val video: LessonVideo,
    private val quiz: Quiz,
) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val layout: Layout = sizes().map(::Layout).run { firstOrNull { it.height <= room } ?: last() }

    private val room get() = video.height * ROOM

    /** 글자를 가장 작게 해도 넘치면 거짓 */
    val fits get() = layout.height <= room

    /** 보기의 상자 */
    val choices: List<RectF> get() = layout.boxes

    /** [left]는 보일 남은 시간(초). [answered]면 정답과 설명을 보임. [picked]는 앱에서 고른 보기(1부터) */
    fun draw(
        canvas: Canvas,
        left: Int?,
        answered: Boolean,
        picked: Int?,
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

    /** 줄을 바꾼 글 한 덩이 */
    private inner class Block(
        text: String,
        private val left: Float,
        private val top: Float,
        width: Float,
        private val size: Float,
        private val weight: Int = NORMAL,
        private val color: Int = INK,
    ) {
        private val lines: List<String>

        init {
            set(size, weight)
            lines = if (text.isEmpty()) emptyList() else text.split('\n').flatMap { paint.wrapped(it, width) }
        }

        val height = lines.size * size * LINE
        val bottom = top + height

        fun draw(canvas: Canvas) =
            lines.forEachIndexed { i, it -> canvas.write(it, left, top + size * LINE * (i + 0.5f), size, color, weight = weight) }
    }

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
            val question = Block(quiz.question, left, top, width, h * QUESTION, BOLD)
            val boxes = mutableListOf<RectF>()
            val choices = mutableListOf<Block>()
            val answer: Block
            val explain: Block

            init {
                set(small, NORMAL)
                val within = width - side * 3 - paint.measureText(PICKED)
                var next = question.bottom + h * GAP * 2
                quiz.choices.forEachIndexed { i, text ->
                    val block = Block("${i + 1}. $text", left + side, next + h * PAD, within, h * CHOICE)
                    choices += block
                    boxes += RectF(left, next, left + width, block.bottom + h * PAD)
                    next = boxes.last().bottom + h * GAP
                }
                answer = Block("정답 ${quiz.answer}번", left, next + h * GAP, width, h * CHOICE, BOLD, RIGHT.line)
                explain = Block(quiz.explain, left, answer.bottom, width, h * EXPLAIN)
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

/** 낱말 사이에서 줄을 바꾸고, 한 줄보다 긴 낱말은 글자 사이에서 바꿈 */
private fun Paint.wrapped(
    text: String,
    most: Float,
): List<String> {
    val lines = mutableListOf<String>()
    var line = ""
    for (word in text.split(' ')) {
        val longer = if (line.isEmpty()) word else "$line $word"
        if (measureText(longer) <= most) {
            line = longer
            continue
        }
        if (line.isNotEmpty()) lines += line
        line = word
        while (measureText(line) > most) {
            val count = breakText(line, true, most, null).coerceAtLeast(1)
            lines += line.take(count)
            line = line.drop(count)
        }
    }
    return lines + line
}
