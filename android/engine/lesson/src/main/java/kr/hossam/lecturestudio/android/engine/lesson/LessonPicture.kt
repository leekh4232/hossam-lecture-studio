package kr.hossam.lecturestudio.android.engine.lesson

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import kr.hossam.lecturestudio.android.core.model.lesson.Box
import kr.hossam.lecturestudio.android.core.model.lesson.LessonMark
import kr.hossam.lecturestudio.android.core.model.lesson.PEN_UNIT
import kr.hossam.lecturestudio.android.core.model.lesson.PenLine
import kr.hossam.lecturestudio.android.core.model.lesson.Shape
import kr.hossam.lecturestudio.android.core.model.lesson.TimedScene
import kotlin.math.ceil
import kotlin.math.floor

/** 문서가 영상에 놓인 자리(px). [scale]은 문서의 1이 차지하는 px이고, [whole]은 문서에서 보이는 네모 */
class Spread(
    val left: Float,
    val top: Float,
    val scale: Double,
    /** 문서를 100%로 볼 때 화면 점 하나의 크기 */
    val unit: Double,
    val whole: Box,
)

/** 장면 편집에서 쥔 [mark]를 옮겨 놓은 자리 */
class Held(
    val mark: LessonMark,
    val boxes: List<Box>,
    val from: Box?,
)

/**
 * 강의의 한 시각에 보이는 것: 바탕과 쪽, 그때까지 그려진 판서, 켰으면 자막(PC판 desktop/src/lesson/picture.ts를 옮김).
 * 재생과 영상이 이것 하나로 그림. 자리는 영상의 px
 */
class LessonPicture(
    private val opened: OpenedLesson,
    /** 자막을 쪽 위에 그릴지 */
    var captions: Boolean,
    /** 고치기 전의 강의의 그림. 화면의 차례를 이어 셈 */
    before: LessonPicture? = null,
) {
    /** 앱의 재생인지. 멈춤 문제에서 답을 기다리므로 남은 시간을 보이지 않음 */
    var asks = false

    /** 앱에서 고른 보기(1부터) */
    var picked: Int? = null
    private val times = opened.times
    private val video = opened.lesson!!.video
    private var sheet: Sheet? = null

    /** 준비된 멈춤 문제의 수식 */
    private var formulas = emptyList<FormulaPicture>()

    /** 준비된 화면. 아직 없으면 null */
    private var shown: Any? = null

    // 문서에서 보는 곳이 같은 장면은 화면 하나로 세고, 멈춤 문제는 저마다 하나임
    private val screens: List<Any> = (before?.screens.orEmpty() + times.scenes.map(::screenOf)).distinct()

    /** 준비된 화면의 차례. 아직 없으면 -1 */
    val screen get() = screens.indexOf(shown)

    /** 준비된 화면에 문서가 놓인 자리. 문서를 보이지 않으면 null */
    val spread get() = sheet?.let(::spreadOf)

    /** 그 화면을 100%로 볼 때의 1pt가 영상에서 차지하는 px */
    val pxPerPt get() = sheet?.run { scale * unit / PEN_UNIT } ?: (maxOf(video.width, video.height) / LONG / PEN_UNIT)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val letters =
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            textSize = round(video.height * 0.04).toFloat()
            typeface = Typeface.create(Typeface.SANS_SERIF, 600, false)
            textAlign = Paint.Align.CENTER
            color = Color.WHITE
        }

    /** [t]에 보일 화면이 준비됐는지 */
    fun has(t: Double) = shown == screenOf(sceneAt(t))

    /** [t]에 보일 화면을 준비함 */
    suspend fun ready(t: Double) {
        val next = sceneAt(t)
        if (has(t)) return
        val isQuiz = next.scene.quiz != null
        sheet = if (isQuiz) null else opened.sheet(next.scene.view)
        formulas = if (isQuiz) opened.formulas(next.scene) else emptyList()
        shown = screenOf(next)
    }

    /** [t] 다음 장면의 화면을 미리 읽어 둠 */
    suspend fun prepareAfter(t: Double) {
        times.scenes
            .getOrNull(times.sceneAt(t) + 1)
            ?.let { if (it.scene.quiz == null) opened.sheet(it.scene.view) else opened.formulas(it.scene) }
    }

    /** [t]에 보이는 것. 같으면 그림도 같음 */
    fun keyAt(t: Double): Any {
        val scene = sceneAt(t)
        val asking = scene.scene.quiz?.let { Triple(leftAt(scene, t), t >= scene.answered, picked) }
        return listOf(screenOf(scene), asking, scene.marks.mapNotNull { mark -> mark.drawnAt(t)?.let { mark to it } }, captionAt(t))
    }

    // 글자가 흐려지지 않게 px에 맞춰 놓음
    private fun spreadOf(sheet: Sheet) =
        Spread(
            left = round((video.width - sheet.picture.width) / 2.0).toFloat(),
            top = round((video.height - sheet.picture.height) / 2.0).toFloat(),
            scale = sheet.scale,
            unit = sheet.unit,
            whole = Box(0.0, 0.0, sheet.picture.width / sheet.scale, sheet.picture.height / sheet.scale),
        )

    /** [canvas]에 [t]를 그림. [ready]를 먼저 불러야 함. [held]는 때와 상관없이 다 그려 보임 */
    fun draw(
        canvas: Canvas,
        t: Double,
        held: Held? = null,
    ) {
        val scene = sceneAt(t)
        if (scene.scene.quiz != null) {
            quizOf(scene).draw(canvas, leftAt(scene, t), t >= scene.answered, picked, formulas)
            captionAt(t)?.let { drawCaption(canvas, it) }
            return
        }
        val sheet = sheet ?: return
        paint.style = Paint.Style.FILL
        paint.color = OPAQUE or video.background
        canvas.drawRect(0f, 0f, video.width.toFloat(), video.height.toFloat(), paint)
        val spread = spreadOf(sheet)
        paint.color = Color.BLACK
        canvas.drawBitmap(sheet.picture, spread.left, spread.top, paint)
        canvas.save()
        canvas.translate(spread.left, spread.top)
        canvas.scale(sheet.scale.toFloat(), sheet.scale.toFloat())
        paint.style = Paint.Style.STROKE
        paint.strokeJoin = Paint.Join.ROUND
        for (mark in scene.marks) {
            val isMarker = mark.shape == Shape.HIGHLIGHT
            paint.color = OPAQUE or mark.step.color
            paint.alpha = if (isMarker || mark.step.ink?.isMarker == true) MARKER_ALPHA else 255
            paint.strokeCap = if (isMarker) Paint.Cap.BUTT else Paint.Cap.ROUND
            canvas.save()
            // 쪽 밖으로 나간 획은 보이지 않음
            if (mark.step.ink != null) canvas.clipRect(0f, 0f, short(mark.boxes[0].width), short(mark.boxes[0].height))
            val lines = if (mark == held?.mark) mark.linesIn(held.boxes, held.from, sheet.unit) else mark.linesAt(t, sheet.unit)
            lines.forEach { canvas.draw(it) }
            canvas.restore()
        }
        canvas.restore()
        captionAt(t)?.let { drawCaption(canvas, it) }
    }

    private fun Canvas.draw(line: PenLine) {
        val path = Path()
        line.points.forEachIndexed { i, (x, y) -> if (i == 0) path.moveTo(short(x), short(y)) else path.lineTo(short(x), short(y)) }
        // 점 하나로는 그려지지 않음
        if (line.points.size == 1) path.lineTo(short(line.points[0].x + 0.01), short(line.points[0].y))
        paint.strokeWidth = line.width.toFloat()
        drawPath(path, paint)
    }

    /** [t]에 답을 고를 수 있는 보기 */
    fun choicesAt(t: Double): List<Choice> = times.askedAt(t)?.let { quizOf(it).choices }.orEmpty()

    private fun sceneAt(t: Double) = times.scenes[times.sceneAt(t)]

    private fun screenOf(timed: TimedScene): Any = if (timed.scene.quiz != null) timed.scene.id else timed.scene.view

    private fun quizOf(timed: TimedScene) = opened.quiz(timed.scene)

    /** 영상에서 답을 생각하는 동안의 남은 시간(초) */
    private fun leftAt(
        timed: TimedScene,
        t: Double,
    ): Int? = if (!asks && t >= timed.asked && t < timed.answered) ceil((timed.answered - t) / 1000 - 1e-9).toInt() else null

    private fun captionAt(t: Double): String? = if (captions) times.captions.find { t >= it.startMs && t < it.endMs }?.text else null

    /** 아래쪽의 어두운 상자에 흰 글로 씀 */
    private fun drawCaption(
        canvas: Canvas,
        text: String,
    ) {
        val size = letters.textSize
        val line = round(size * 1.4)
        val lines = text.split('\n').flatMap { wrapped(it, video.width * 0.84f) }
        val wide = lines.maxOf(letters::measureText) + size * 1.2f
        val high = lines.size * line + size * 0.5
        val top = video.height * 0.95 - high
        paint.style = Paint.Style.FILL
        paint.color = CAPTION_BACK
        val left = (video.width - wide) / 2
        canvas.drawRect(left, top.toFloat(), left + wide, (top + high).toFloat(), paint)
        val middle = (letters.ascent() + letters.descent()) / 2
        lines.forEachIndexed { i, it ->
            canvas.drawText(it, video.width / 2f, (top + size * 0.25 + line * (i + 0.5)).toFloat() - middle, letters)
        }
    }

    /** 낱말 사이에서 줄을 바꿔 [most]를 넘지 않게 함 */
    private fun wrapped(
        text: String,
        most: Float,
    ): List<String> {
        val lines = mutableListOf<String>()
        var kept = ""
        for (word in text.split(AFTER_SPACE)) {
            if (kept.isNotEmpty() && letters.measureText(kept + word) > most) {
                lines += kept.trim()
                kept = ""
            }
            kept += word
        }
        return lines + kept.trim()
    }

    private companion object {
        const val OPAQUE = 0xFF shl 24

        /** 문서를 배치하는 화면의 긴 변(CSS px) */
        const val LONG = 1280.0

        /** PC판의 형광펜 투명도 0.35 */
        const val MARKER_ALPHA = 89

        /** 검정 72% */
        const val CAPTION_BACK = 184 shl 24
        val AFTER_SPACE = Regex("(?<=\\s)")

        fun round(v: Double) = floor(v + 0.5).toInt()

        fun round(v: Float) = round(v.toDouble())

        /** PC판처럼 0.01pt에서 끊음 */
        fun short(v: Double) = (floor(v * 100 + 0.5) / 100).toFloat()
    }
}
