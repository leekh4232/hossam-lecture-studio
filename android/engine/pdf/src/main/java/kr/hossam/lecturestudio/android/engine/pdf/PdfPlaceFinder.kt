package kr.hossam.lecturestudio.android.engine.pdf

import com.artifex.mupdf.fitz.Document
import com.artifex.mupdf.fitz.Font
import com.artifex.mupdf.fitz.Image
import com.artifex.mupdf.fitz.Matrix
import com.artifex.mupdf.fitz.Point
import com.artifex.mupdf.fitz.Quad
import com.artifex.mupdf.fitz.Rect
import com.artifex.mupdf.fitz.StructuredTextWalker
import kotlinx.coroutines.withContext
import kr.hossam.lecturestudio.android.core.model.PageSize
import kr.hossam.lecturestudio.android.core.model.lesson.Box
import kr.hossam.lecturestudio.android.core.model.lesson.FoundPlace
import kr.hossam.lecturestudio.android.core.model.lesson.Glyph
import kr.hossam.lecturestudio.android.core.model.lesson.PlaceFinder
import kr.hossam.lecturestudio.android.core.model.lesson.textPlaces
import kr.hossam.lecturestudio.android.core.model.lesson.wordsOf
import kotlin.math.floor

/** 강의 판서가 가리키는 글과 그림을 [page]에서 찾음. PC판의 `textPlaces`, `pageImages`와 같은 자리가 나와야 함 */
internal class PdfPlaceFinder(
    private val document: Document,
    private val page: Int,
    size: PageSize,
    private val isClosed: () -> Boolean,
) : PlaceFinder {
    override val whole = Box(0.0, 0.0, size.width.toDouble(), size.height.toDouble())

    override suspend fun texts(needle: String): List<FoundPlace> = textPlaces(lines(), needle)

    override suspend fun words(): List<Glyph> = wordsOf(lines())

    private suspend fun lines(): List<List<Glyph>> {
        val lines = mutableListOf<MutableList<Glyph>>()
        walk("") { sheet ->
            object : Walker() {
                override fun beginLine(
                    bbox: Rect,
                    wmode: Int,
                    dir: Point,
                ) {
                    lines += mutableListOf<Glyph>()
                }

                override fun onChar(
                    c: Int,
                    origin: Point,
                    font: Font,
                    size: Float,
                    quad: Quad,
                    argb: Int,
                    flags: Int,
                    bidi: Int,
                ) {
                    // 글자마다 글꼴 객체를 만들어 줌
                    font.destroy()
                    lines.lastOrNull()?.add(Glyph(String(Character.toChars(c)), quad.toRect().from(sheet)))
                }
            }
        }
        return lines
    }

    override suspend fun pictures(): List<FoundPlace> {
        val found = mutableListOf<FoundPlace>()
        walk("preserve-images") { sheet ->
            object : Walker() {
                override fun onImageBlock(
                    bbox: Rect,
                    transform: Matrix,
                    image: Image,
                ) {
                    image.destroy()
                    val box = bbox.from(sheet)
                    val size = "그림 ${floor(box.width + 0.5).toInt()}×${floor(box.height + 0.5).toInt()}pt"
                    found += FoundPlace(size, listOf(box))
                }
            }
        }
        return found
    }

    private suspend fun walk(
        options: String,
        walker: (sheet: Rect) -> StructuredTextWalker,
    ) = withContext(engineDispatcher) {
        check(!isClosed()) { "document closed" }
        document.loadPage(page).fitzUse {
            val text = it.toStructuredText(options)
            try {
                text.walk(walker(it.bounds))
            } finally {
                text.destroy()
            }
        }
    }

    /** 쪽([sheet])의 왼쪽 위에서 잰 자리 */
    private fun Rect.from(sheet: Rect): Box {
        val left = sheet.x0.toDouble()
        val top = sheet.y0.toDouble()
        return Box(x0 - left, y0 - top, x1 - left, y1 - top)
    }
}

/** 아무것도 하지 않는 것. 볼 것만 바꿔 씀 */
private open class Walker : StructuredTextWalker {
    override fun onImageBlock(
        bbox: Rect,
        transform: Matrix,
        image: Image,
    ) = image.destroy()

    override fun beginTextBlock(
        bbox: Rect,
        flags: Int,
    ) = Unit

    override fun endTextBlock() = Unit

    override fun beginLine(
        bbox: Rect,
        wmode: Int,
        dir: Point,
    ) = Unit

    override fun endLine() = Unit

    override fun onChar(
        c: Int,
        origin: Point,
        font: Font,
        size: Float,
        quad: Quad,
        argb: Int,
        flags: Int,
        bidi: Int,
    ) = font.destroy()

    override fun beginStruct(
        standard: String?,
        raw: String?,
        index: Int,
    ) = Unit

    override fun endStruct() = Unit

    override fun onVector(
        bbox: Rect,
        info: StructuredTextWalker.VectorInfo,
        argb: Int,
    ) = Unit
}
