package kr.hossam.lecturestudio.android.engine.pdf

import com.artifex.mupdf.fitz.Image
import com.artifex.mupdf.fitz.Matrix
import com.artifex.mupdf.fitz.PDFAnnotation
import com.artifex.mupdf.fitz.PDFDocument
import com.artifex.mupdf.fitz.PDFObject
import com.artifex.mupdf.fitz.PDFPage
import com.artifex.mupdf.fitz.Rect
import kr.hossam.lecturestudio.android.core.model.Pt
import kr.hossam.lecturestudio.android.engine.api.AnnotCommand
import java.util.Base64
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.round

// 넣은 그림은 도장(`Stamp`) 주석이고, PC판과 같은 `/HPVImage` 키에 그림과 자리를 적어 둠. 그래서 두 앱이 서로의 그림을 고침

/** 쪽에 놓인 그림. [width]와 [height]는 돌리기 전 크기, [degrees]는 시계 방향 */
internal data class PlacedPicture(
    val image: PDFObject,
    val width: Float,
    val height: Float,
    val degrees: Float,
    val center: Pt,
)

/** [annot]이 앱이나 PC판이 넣은 그림이면 그림과 자리 */
internal fun PDFPage.pictureOf(annot: PDFAnnotation): PlacedPicture? {
    val kept = annot.`object`.get(PICTURE_KEY)
    val image = kept?.get("Image")
    val numbers = kept?.get("Matrix")
    if (image?.isStream != true || numbers?.size() != 6) return null
    val (a, b, c, d, e) = List(5) { numbers.get(it).asFloat() }
    // 그림의 단위 사각형을 쪽 좌표로 옮기는 행렬. 첫 변이 그림의 윗변이라 그 기울기가 돌린 각도임
    val m = Matrix(Matrix(a, b, c, d, e, numbers.get(5).asFloat()), transform)
    return PlacedPicture(
        image,
        width = hypot(m.a, m.b),
        height = hypot(m.c, m.d),
        degrees = Math.toDegrees(atan2(m.b, m.a).toDouble()).toFloat(),
        center = Pt(m.e + (m.a + m.c) / 2, m.f + (m.b + m.d) / 2),
    )
}

/**
 * [picture]를 [annot]의 외형으로 그리고 주석 사각형을 거기에 맞춤(원본 `paint`). 외형은 그림을 보여 주는 폼을 보여 주는 폼임.
 * 그림만 있는 외형은 MuPDF가 자기가 만든 도장으로 알고 바뀔 때마다 똑바로 다시 그림
 */
internal fun PDFDocument.paint(
    page: PDFPage,
    annot: PDFAnnotation,
    picture: PlacedPicture,
) {
    val (image, width, height, degrees, center) = picture
    val upright = Matrix(width, 0f, 0f, -height, -width / 2, height / 2)
    val onPage = Matrix(Matrix(upright, Matrix.Rotate(degrees)), Matrix.Translate(center.x, center.y))
    val m = Matrix(onPage, Matrix.Inverted(page.transform))
    val placed = listOf(m.a, m.b, m.c, m.d, m.e, m.f).map { round(it * PRECISION) / PRECISION }
    val matrix = Matrix(placed[0], placed[1], placed[2], placed[3], placed[4], placed[5])
    val box = Rect(0f, 0f, 1f, 1f).transform(matrix)
    val inner = addForm("q ${matrix.toContent()} cm /I Do Q", box, "I", image)
    val kept = newDictionary()
    kept.put("Image", image)
    kept.put("Matrix", matrix)
    val looks = newDictionary()
    looks.put("N", addForm("/P Do", box, "P", inner))
    annot.`object`.run {
        // 외형의 상자처럼 PDF 사용자 좌표로 적음
        put("Rect", box)
        put("AP", looks)
        put(PICTURE_KEY, kept)
    }
}

/** 내용 흐름에 적을 여섯 수. 내용 흐름에는 1E-4 같은 수를 쓸 수 없음 */
internal fun Matrix.toContent() = listOf(a, b, c, d, e, f).joinToString(" ") { String.format(Locale.ROOT, "%.4f", it) }

/** [name]으로 [shown]을 보여 주는 폼 */
private fun PDFDocument.addForm(
    content: String,
    box: Rect,
    name: String,
    shown: PDFObject,
): PDFObject {
    val objects = newDictionary()
    objects.put(name, shown)
    val resources = newDictionary()
    resources.put("XObject", objects)
    val form = newDictionary()
    form.put("Type", newName("XObject"))
    form.put("Subtype", newName("Form"))
    form.put("BBox", box)
    form.put("Resources", resources)
    return addStream(content, form)
}

/** 새 그림이면 문서에 넣고, 복사한 그림이면 이미 든 것을 씀 */
internal fun PDFDocument.imageFor(command: AnnotCommand.Picture): PDFObject {
    val image = command.source?.let { newIndirect(it, 0) } ?: addPicture(Base64.getDecoder().decode(command.data.orEmpty()))
    // 복사한 그림은 넣은 것을 실행 취소하면 문서에서 사라짐
    check(image.isImage) { "no image" }
    return image
}

private fun PDFDocument.addPicture(bytes: ByteArray): PDFObject {
    val image = Image(bytes)
    try {
        // MuPDF는 같은 그림이면 전에 넣은 것을 돌려주는데, 실행 취소로 사라진 것도 돌려줌. 그때는 빈 문서에 넣어 옮겨 옴
        return addImage(image).takeIf { it.isImage } ?: addAnew(image)
    } finally {
        image.destroy()
    }
}

private fun PDFDocument.addAnew(image: Image): PDFObject {
    val scratch = PDFDocument()
    try {
        return graftObject(scratch.addImage(image))
    } finally {
        scratch.destroy()
    }
}

private val PDFObject.isImage get() = isStream && get("Subtype")?.asName() == "Image"

/** 넣은 그림의 도장 이름. MuPDF는 정해진 도장 이름이면 바뀔 때마다 도장을 새로 그림 */
internal const val PICTURE_NAME = "Image"
internal const val PICTURE_KEY = "HPVImage"
private const val PRECISION = 1e4f
