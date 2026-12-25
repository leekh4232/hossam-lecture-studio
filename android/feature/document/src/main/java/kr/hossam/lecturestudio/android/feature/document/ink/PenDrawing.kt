package kr.hossam.lecturestudio.android.feature.document.ink

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import kr.hossam.lecturestudio.android.core.model.FloatRect
import kr.hossam.lecturestudio.android.core.model.GrainRaster
import kr.hossam.lecturestudio.android.core.model.GrainTile
import kr.hossam.lecturestudio.android.core.model.InkMath
import kr.hossam.lecturestudio.android.core.model.InkStyle
import kr.hossam.lecturestudio.android.core.model.InkTrace
import kr.hossam.lecturestudio.android.core.model.PenLook
import kr.hossam.lecturestudio.android.core.model.Pt
import kr.hossam.lecturestudio.android.core.model.grow
import kr.hossam.lecturestudio.android.core.model.outline
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * 연필이나 만년필처럼 Ink의 붓으로 그릴 수 없는 선 하나. 긋는 스레드(메인)가 점을 넣고, 판서 층의 그리는 스레드가 [update]로 받아 그림.
 * 손을 뗀 뒤에는 쪽 그림이 나올 때까지 메인 스레드가 같은 것을 그대로 그림. 자리는 쪽 좌표(pt)이고 [toView]가 판서 층의 px로 옮김
 */
internal class PenDrawing private constructor(
    private val picture: PenPicture,
    gap: Float,
    val toView: Matrix,
) {
    private val trace = InkTrace(gap)
    private var sent = 0
    private val coming = ConcurrentLinkedQueue<Pt>()

    fun add(p: Pt) {
        trace.add(p)
        send()
    }

    /** 펜을 뗌. 문서에 넣을 선을 돌려줌 */
    fun finish(): List<Pt> {
        trace.finish()
        send()
        return trace.points
    }

    private fun send() {
        while (sent < trace.points.size) coming += trace.points[sent++]
    }

    /** 넣은 점을 그림. [done]이면 더 올 점이 없음. 바뀐 자리를 돌려주고, 없으면 null */
    fun update(done: Boolean): FloatRect? = picture.update(generateSequence(coming::poll).toList(), done)

    /** [canvas]의 좌표는 pt여야 함 */
    fun draw(canvas: Canvas) = picture.draw(canvas)

    companion object {
        /** [style]이 Ink의 붓으로 그릴 수 없는 펜이면 새 선. [origin]은 쪽 왼쪽 위의 자리, [scale]은 1pt의 px */
        fun of(
            style: InkStyle,
            gap: Float,
            origin: Offset,
            scale: Float,
        ): PenDrawing? {
            val picture =
                when (val look = style.pen.look) {
                    PenLook.Line -> return null
                    is PenLook.Nib -> NibPicture(look, style.width, paintOf(style.color, style.opacity))
                    is PenLook.Grain -> GrainPicture(GrainRaster(style, look), paintOf(style.color, opacity = 1f))
                }
            val toView = Matrix()
            toView.setScale(scale, scale)
            toView.postTranslate(origin.x, origin.y)
            return PenDrawing(picture, gap, toView)
        }

        private fun paintOf(
            rgb: Int,
            opacity: Float,
        ) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { color = inkColor(rgb, opacity).toArgb() }
    }
}

private sealed interface PenPicture {
    fun update(
        points: List<Pt>,
        done: Boolean,
    ): FloatRect?

    fun draw(canvas: Canvas)
}

/** 결이 있는 선. 투명도는 [GrainRaster]가 셈 */
private class GrainPicture(
    raster: GrainRaster,
    private val paint: Paint,
) : PenPicture {
    // 다 그린 뒤에는 그림만 남기고 버림
    private var raster: GrainRaster? = raster

    /** 조각의 왼쪽 위 칸과 그림 */
    private val bitmaps = LinkedHashMap<Pair<Int, Int>, Bitmap>()

    override fun update(
        points: List<Pt>,
        done: Boolean,
    ): FloatRect? {
        val raster = raster ?: return null
        points.forEach(raster::add)
        if (done) {
            raster.finish()
            this.raster = null
        }
        val changed = raster.settle() ?: return null
        for (tile in raster.tiles.filter { it.changed }) {
            bitmaps
                .getOrPut(tile.left to tile.top) { Bitmap.createBitmap(GrainTile.SIDE, GrainTile.SIDE, Bitmap.Config.ALPHA_8) }
                .copyPixelsFromBuffer(ByteBuffer.wrap(tile.alpha))
        }
        return changed
    }

    override fun draw(canvas: Canvas) {
        for ((corner, bitmap) in bitmaps) {
            val (left, top) = corner
            val box = RectF(0f, 0f, SIDE_PT, SIDE_PT)
            box.offset(left.toFloat() / GrainRaster.PER_PT, top.toFloat() / GrainRaster.PER_PT)
            canvas.drawBitmap(bitmap, null, box, paint)
        }
    }

    private companion object {
        const val SIDE_PT = GrainTile.SIDE.toFloat() / GrainRaster.PER_PT
    }
}

private class NibPicture(
    private val look: PenLook.Nib,
    private val width: Float,
    private val paint: Paint,
) : PenPicture {
    private val line = mutableListOf<Pt>()
    private var path = Path()

    override fun update(
        points: List<Pt>,
        done: Boolean,
    ): FloatRect? {
        if (points.isEmpty()) return null
        // 새 점이 앞 점의 꺾임도 바꾸므로 두 점 앞부터 다시 그림
        val from = (line.size - 2).coerceAtLeast(0)
        line += points
        path = Path()
        for (shape in look.outline(line, width)) {
            shape.forEachIndexed { i, p -> if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y) }
            path.close()
        }
        val changed = line.subList(from, line.size)
        return InkMath.bounds(changed).grow(changed.maxOf { look.half(width, it) } + 1)
    }

    override fun draw(canvas: Canvas) = canvas.drawPath(path, paint)
}
