package kr.hossam.lecturestudio.android.engine.pdf

import com.artifex.mupdf.fitz.Buffer
import com.artifex.mupdf.fitz.Matrix
import com.artifex.mupdf.fitz.PDFAnnotation
import com.artifex.mupdf.fitz.PDFDocument
import com.artifex.mupdf.fitz.PDFObject
import com.artifex.mupdf.fitz.PDFPage
import kr.hossam.lecturestudio.android.core.model.FloatRect
import kr.hossam.lecturestudio.android.core.model.GrainMask
import kr.hossam.lecturestudio.android.core.model.GrainRaster
import kr.hossam.lecturestudio.android.core.model.GrainTile
import kr.hossam.lecturestudio.android.core.model.InkMath
import kr.hossam.lecturestudio.android.core.model.InkStyle
import kr.hossam.lecturestudio.android.core.model.PenKind
import kr.hossam.lecturestudio.android.core.model.PenLook
import kr.hossam.lecturestudio.android.core.model.Pt
import kr.hossam.lecturestudio.android.core.model.grow
import kr.hossam.lecturestudio.android.core.model.outline
import kr.hossam.lecturestudio.android.core.model.union
import java.io.ByteArrayOutputStream
import java.util.zip.DeflaterOutputStream
import kotlin.math.abs
import kotlin.math.round
import kotlin.math.roundToInt

// 볼펜이 아닌 펜은 `Ink` 주석의 `/HPVPen` 키에 종류를 적고, 외형을 앱이 그려 넣음. 다른 앱은 외형을 그대로 보여 줌.
// << /Kind /pencil /Strokes [ << /D (점마다 누르는 힘 %와 기울기 °) /P [ 결을 그린 그림 ] >> … ] >>
// `/Strokes`는 `/InkList`와 같은 차례이고, 필압이나 기울기를 쓰는 펜에만 있음. 그림에는 놓을 자리(`/HPVAt`)와 그린 때의
// 쪽 변환(`/HPVPage`)도 적음

/** 판서의 펜 종류. 종류가 적혀 있지 않으면(볼펜, 다른 앱의 판서) 볼펜 */
internal val PDFAnnotation.pen: PenKind get() = PenKind.of(`object`.get(PEN_KEY)?.get("Kind")?.asName())

private val PDFAnnotation.strokes: PDFObject? get() = `object`.get(PEN_KEY)?.get("Strokes")?.takeIf { it.isArray }

/** 더 이으면 파일의 주석 하나가 너무 커짐. 한 획을 더할 때마다 이 주석의 외형을 모두 다시 적음 */
internal val PDFAnnotation.hasManyPictures get() = (strokes?.size() ?: 0) >= MOST_STROKES

/** 새 판서에 펜 종류를 적음. 선을 넣기 전에 부름 */
internal fun PDFDocument.keepPen(
    annot: PDFAnnotation,
    pen: PenKind,
) {
    if (pen == PenKind.BALL) return
    val kept = newDictionary()
    kept.put("Kind", newName(pen.key))
    if (pen.look != PenLook.Line) kept.put("Strokes", newArray())
    annot.`object`.put(PEN_KEY, kept)
}

internal fun PDFAnnotation.lines(): List<List<Pt>> {
    val strokes = strokes
    return inkList.orEmpty().mapIndexed { i, line ->
        val feel =
            strokes
                ?.get(i)
                ?.get("D")
                ?.takeIf { it.isString }
                ?.asByteString()
        // 다른 앱이 선을 고쳐 점의 수가 달라졌으면 누르는 힘을 알 수 없음
        if (feel?.size == line.size * 2) {
            line.mapIndexed { k, p -> Pt(p.x, p.y, feel[k * 2] / 100f, feel[k * 2 + 1].toFloat()) }
        } else {
            line.map { Pt(it.x, it.y) }
        }
    }
}

internal fun PDFDocument.addLines(
    annot: PDFAnnotation,
    lines: List<List<Pt>>,
) {
    annot.addPoints(lines)
    annot.strokes?.let { strokes -> lines.forEach { strokes.append(newStroke(it)) } }
}

/** 선을 [lines]로 바꿈. 앞의 선 [before]에 든 것과 같은 객체인 선은 그려 둔 그림을 이어 씀 */
internal fun PDFDocument.setLines(
    annot: PDFAnnotation,
    lines: List<List<Pt>>,
    before: List<List<Pt>> = emptyList(),
) {
    annot.clearInkList()
    annot.addPoints(lines)
    val old = annot.strokes ?: return
    val strokes = newArray()
    for (line in lines) {
        val at = before.indexOfFirst { it === line }
        strokes.append(old.strokeAt(at) ?: newStroke(line))
    }
    annot.`object`.get(PEN_KEY).put("Strokes", strokes)
}

private fun PDFAnnotation.addPoints(lines: List<List<Pt>>) {
    for (line in lines) {
        addInkListStroke()
        for (p in line) addInkListStrokeVertex(p.x, p.y)
    }
}

private fun PDFDocument.newStroke(line: List<Pt>): PDFObject {
    val feel = line.flatMap { listOf((it.pressure * 100).roundToInt().toByte(), it.tilt.roundToInt().toByte()) }
    return newDictionary().also { it.put("D", newByteString(feel.toByteArray())) }
}

/** 그려 둔 그림을 버려 다음 [paintPen]이 모두 다시 그리게 함 */
internal fun PDFAnnotation.forgetPictures() = eachStroke { it.delete("P") }

/** 다른 앱이 외형을 새로 그렸으면 선이나 굵기를 바꾼 것이라 그려 둔 그림을 쓸 수 없음 */
internal fun PDFAnnotation.forgetPicturesIfRedrawn() {
    val form = `object`.get("AP")?.get("N")
    if (pen.look !is PenLook.Grain || form?.isStream != true) return
    if (!form.readStream().decodeToString().startsWith(MARK)) forgetPictures()
}

/** 그려 둔 그림의 색을 바꿈. 색은 한 칸짜리 바탕에만 있고 결은 마스크에 있음 */
internal fun PDFAnnotation.tintPictures(color: Int) =
    eachStroke { it.get("P").items().forEach { picture -> picture.writeStream(colorOf(color)) } }

private fun PDFAnnotation.eachStroke(block: (PDFObject) -> Unit) =
    strokes
        ?.items()
        .orEmpty()
        .filter { it.isDictionary }
        .forEach(block)

/** 다른 앱이 선을 고쳐 없을 수도 있음 */
private fun PDFObject.strokeAt(i: Int): PDFObject? = if (i in 0 until size()) get(i).takeIf { it.isDictionary } else null

/** MuPDF가 보통 선으로 그린 외형 [form]을 펜의 모양으로 바꾸고 주석 사각형을 거기에 맞춤 */
internal fun PDFDocument.paintPen(
    page: PDFPage,
    annot: PDFAnnotation,
    form: PDFObject,
) {
    val toPdf = Matrix.Inverted(page.transform)
    val content = StringBuilder(MARK)
    val resources = newDictionary()
    val box =
        when (val look = annot.pen.look) {
            PenLook.Line -> return
            is PenLook.Nib -> paintNib(annot, look, toPdf, content, resources)
            is PenLook.Grain -> paintGrain(annot, look, toPdf, content, resources)
        }
    val rect = box.toRect().transform(toPdf)
    form.put("Filter", newName("FlateDecode"))
    form.writeRawStream(deflated(content.toString().toByteArray(Charsets.ISO_8859_1)))
    form.put("BBox", rect)
    form.put("Resources", resources)
    annot.`object`.run {
        put("Rect", rect)
        // MuPDF가 적은 보통 선의 여백
        delete("RD")
    }
}

/** 윤곽을 채워 그림. 그린 자리(쪽 좌표)를 돌려줌 */
private fun PDFDocument.paintNib(
    annot: PDFAnnotation,
    look: PenLook.Nib,
    toPdf: Matrix,
    content: StringBuilder,
    resources: PDFObject,
): FloatRect {
    val opacity = newDictionary()
    opacity.put("ca", annot.opacity)
    val states = newDictionary()
    states.put("A", opacity)
    resources.put("ExtGState", states)
    val shapes = annot.lines().flatMap { look.outline(it, annot.borderWidth) }
    content.append("/A gs")
    for (part in annot.color.toRgb().toPdfColor()) content.append(' ').append(rounded(part, 1_000))
    content.append(" rg\n")
    for (shape in shapes) {
        shape.forEachIndexed { i, p ->
            content.append(rounded(p.x * toPdf.a + p.y * toPdf.c + toPdf.e, 100)).append(' ')
            content.append(rounded(p.x * toPdf.b + p.y * toPdf.d + toPdf.f, 100)).append(if (i == 0) " m\n" else " l\n")
        }
    }
    content.append('f')
    return InkMath.bounds(shapes.flatten()).grow(1f)
}

/** 획마다 그림을 놓음. 이어 쓸 그림이 없는 획만 새로 그림. 그린 자리(쪽 좌표)를 돌려줌 */
private fun PDFDocument.paintGrain(
    annot: PDFAnnotation,
    look: PenLook.Grain,
    toPdf: Matrix,
    content: StringBuilder,
    resources: PDFObject,
): FloatRect {
    val style = InkStyle(annot.color.toRgb(), annot.borderWidth, annot.opacity)
    val lines = annot.lines()
    val images = newDictionary()
    resources.put("XObject", images)
    var box = InkMath.bounds(lines.flatten()).grow(1f)
    val strokes = annot.strokes ?: return box
    var count = 0
    lines.forEachIndexed { i, line ->
        val stroke = strokes.strokeAt(i) ?: newStroke(line).also { strokes.put(i, it) }
        val kept = stroke.get("P")?.takeIf { pictures -> pictures.isArray && pictures.items().all { it.isDrawnOn(toPdf) } }
        val pictures = kept ?: drawGrain(line, style, look, toPdf).also { stroke.put("P", it) }
        pictures.items().forEach { picture ->
            val place = picture.placeOnPage()
            val name = "P${count++}"
            images.put(name, picture)
            content.append("q ${place.on(toPdf)} cm /$name Do Q\n")
            box = box.union(place)
        }
    }
    return box
}

/** 선 하나를 그린 그림들 */
private fun PDFDocument.drawGrain(
    line: List<Pt>,
    style: InkStyle,
    look: PenLook.Grain,
    toPdf: Matrix,
): PDFObject {
    val raster = GrainRaster(style, look)
    line.forEach(raster::add)
    raster.finish()
    raster.settle()
    val pictures = newArray()
    raster.tiles.mapNotNull(GrainTile::crop).forEach { pictures.append(addGrain(it, style.color, toPdf)) }
    return pictures
}

/** 한 칸짜리 색 그림에 [mask]를 씌운 그림. 색을 바꿀 때 큰 마스크를 다시 만들지 않음 */
private fun PDFDocument.addGrain(
    mask: GrainMask,
    color: Int,
    toPdf: Matrix,
): PDFObject {
    val shape = newPicture(mask.width, mask.height, "DeviceGray")
    shape.put("Filter", newName("FlateDecode"))
    // 크게 확대해도 칸이 네모나게 보이지 않게 함
    shape.put("Interpolate", true)
    val picture = newPicture(1, 1, "DeviceRGB")
    picture.put("SMask", addRawStream(deflated(mask.alpha), shape))
    val corner = newArray()
    corner.append(newInteger(mask.left))
    corner.append(newInteger(mask.top))
    picture.put(CORNER_KEY, corner)
    val drawnOn = newArray()
    toPdf.values().forEach(drawnOn::push)
    picture.put(PAGE_KEY, drawnOn)
    return addStream(colorOf(color), picture)
}

private fun PDFDocument.newPicture(
    width: Int,
    height: Int,
    colors: String,
): PDFObject =
    newDictionary().also {
        it.put("Type", newName("XObject"))
        it.put("Subtype", newName("Image"))
        it.put("Width", width)
        it.put("Height", height)
        it.put("ColorSpace", newName(colors))
        it.put("BitsPerComponent", 8)
    }

/**
 * [addGrain]이 넣은 그림을 [toPdf]인 쪽에 이어 쓸 수 있는지. 쪽을 돌리거나 보이는 범위를 바꾸면 그림의 자리와 결이 획과 어긋남.
 * 적혀 있지 않으면(옛 판의 그림) 알 수 없으므로 다시 그림
 */
private fun PDFObject.isDrawnOn(toPdf: Matrix): Boolean {
    val drawnOn = get(PAGE_KEY).items().map { it.asFloat() }
    val now = toPdf.values()
    return drawnOn.size == now.size && now.indices.all { abs(drawnOn[it] - now[it]) < SAME_PAGE }
}

private fun Matrix.values() = listOf(a, b, c, d, e, f)

/** [addGrain]이 넣은 그림의 자리(쪽 좌표) */
private fun PDFObject.placeOnPage(): FloatRect {
    val corner = get(CORNER_KEY)
    val mask = get("SMask")
    val left = corner.get(0).asInteger()
    val top = corner.get(1).asInteger()
    val at = { cell: Int -> cell.toFloat() / GrainRaster.PER_PT }
    return FloatRect(at(left), at(top), at(left + mask.get("Width").asInteger()), at(top + mask.get("Height").asInteger()))
}

/**
 * 그림의 단위 사각형을 이 자리에 놓는 행렬. 아주 조금 기울임: MuPDF는 똑바로 놓인 그림을 화면의 칸에 맞춰 늘려서,
 * 결이 확대할 때마다 어긋나고 이웃한 그림 사이가 벌어짐
 */
private fun FloatRect.on(toPdf: Matrix) = Matrix(Matrix(width, SKEW, 0f, -height, left, bottom), toPdf).toContent()

private fun colorOf(color: Int) = bufferOf(byteArrayOf((color shr 16).toByte(), (color shr 8).toByte(), color.toByte()))

private fun deflated(bytes: ByteArray): Buffer {
    val packed = ByteArrayOutputStream()
    DeflaterOutputStream(packed).use { it.write(bytes) }
    return bufferOf(packed.toByteArray())
}

private fun bufferOf(bytes: ByteArray) = Buffer().also { it.writeBytes(bytes) }

/** 내용 흐름에 적을 수. 1E-4처럼 적히지 않는 자리까지만 남김 */
private fun rounded(
    v: Float,
    scale: Int,
) = round(v * scale) / scale

private const val PEN_KEY = "HPVPen"

/** 그림의 왼쪽 위 자리(쪽 왼쪽 위에서 센 칸) */
private const val CORNER_KEY = "HPVAt"

/** 그림을 그린 때의 쪽 변환(쪽 좌표에서 PDF 좌표로) */
private const val PAGE_KEY = "HPVPage"

/** 쪽 변환의 수가 이보다 덜 다르면 같은 쪽 모양으로 봄 */
private const val SAME_PAGE = 0.05f

/** 앱이 그린 외형의 첫 줄 */
private const val MARK = "%HPVPen\n"
private const val MOST_STROKES = 100
private const val SKEW = 1e-3f
