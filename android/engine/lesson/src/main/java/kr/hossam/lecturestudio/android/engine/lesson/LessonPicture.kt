package kr.hossam.lecturestudio.android.engine.lesson

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import kr.hossam.lecturestudio.android.core.model.lesson.LessonView
import kr.hossam.lecturestudio.android.core.model.lesson.PEN_UNIT
import kr.hossam.lecturestudio.android.core.model.lesson.PenLine
import kr.hossam.lecturestudio.android.core.model.lesson.Shape
import kr.hossam.lecturestudio.android.core.model.lesson.linesAt
import kotlin.math.floor

/**
 * 강의의 한 시각에 보이는 것: 바탕과 쪽, 그때까지 그려진 판서, 켰으면 자막(PC판 desktop/src/lesson/picture.ts를 옮김).
 * 재생과 영상이 이것 하나로 그림. 자리는 영상의 px
 */
class LessonPicture(
    private val opened: OpenedLesson,
    /** 자막을 쪽 위에 그릴지 */
    var captions: Boolean,
) {
    private val times = opened.times
    private val video = opened.lesson!!.video
    private var sheet: Sheet? = null

    /** 준비된 화면이 문서에서 보는 곳. 아직 없으면 null */
    private var view: LessonView? = null

    // 장면이 보는 곳. 앞 장면과 같으면 하나로 셈
    private val views = times.scenes.map { it.scene.view }.distinct()

    /** 준비된 화면의 차례. 아직 없으면 -1 */
    val screen get() = views.indexOf(view)

    /** 그 화면을 100%로 볼 때의 1pt가 영상에서 차지하는 px */
    val pxPerPt get() = sheet?.run { scale * unit / PEN_UNIT } ?: 1.0
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val letters =
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            textSize = round(video.height * 0.04).toFloat()
            typeface = Typeface.create(Typeface.SANS_SERIF, 600, false)
            textAlign = Paint.Align.CENTER
            color = Color.WHITE
        }

    /** [t]에 보일 화면이 준비됐는지 */
    fun has(t: Double) = view == viewAt(t)

    /** [t]에 보일 화면을 준비함 */
    suspend fun ready(t: Double) {
        val next = viewAt(t)
        if (next == view) return
        sheet = opened.sheet(next)
        view = next
    }

    /** [t] 다음 장면의 화면을 미리 읽어 둠 */
    suspend fun prepareAfter(t: Double) {
        times.scenes.getOrNull(times.sceneAt(t) + 1)?.let { opened.sheet(it.scene.view) }
    }

    /** [t]에 보이는 것. 같으면 그림도 같음 */
    fun keyAt(t: Double): Any {
        val scene = times.scenes[times.sceneAt(t)]
        return listOf(scene.scene.view, scene.marks.mapNotNull { mark -> mark.drawnAt(t)?.let { mark to it } }, captionAt(t))
    }

    /** [canvas]에 [t]를 그림. [ready]를 먼저 불러야 함 */
    fun draw(
        canvas: Canvas,
        t: Double,
    ) {
        val sheet = sheet ?: return
        paint.style = Paint.Style.FILL
        paint.color = OPAQUE or video.background
        canvas.drawRect(0f, 0f, video.width.toFloat(), video.height.toFloat(), paint)
        // 글자가 흐려지지 않게 px에 맞춰 놓음
        val left = round((video.width - sheet.picture.width) / 2.0).toFloat()
        val top = round((video.height - sheet.picture.height) / 2.0).toFloat()
        paint.color = Color.BLACK
        canvas.drawBitmap(sheet.picture, left, top, paint)
        canvas.save()
        canvas.translate(left, top)
        canvas.scale(sheet.scale.toFloat(), sheet.scale.toFloat())
        paint.style = Paint.Style.STROKE
        paint.strokeJoin = Paint.Join.ROUND
        for (mark in times.scenes[times.sceneAt(t)].marks) {
            val drawn = mark.drawnAt(t) ?: continue
            val isMarker = mark.shape == Shape.HIGHLIGHT
            paint.color = OPAQUE or mark.step.color
            paint.alpha = if (isMarker) MARKER_ALPHA else 255
            paint.strokeCap = if (isMarker) Paint.Cap.BUTT else Paint.Cap.ROUND
            linesAt(mark.shape, mark.boxes, mark.from, sheet.unit, mark.seed, drawn).forEach { canvas.draw(it) }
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

    private fun viewAt(t: Double) = times.scenes[times.sceneAt(t)].scene.view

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
