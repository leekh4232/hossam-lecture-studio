package kr.hossam.lecturestudio.android.engine.pdf

import com.artifex.mupdf.fitz.ColorSpace
import com.artifex.mupdf.fitz.Image
import com.artifex.mupdf.fitz.Matrix
import com.artifex.mupdf.fitz.PDFDocument
import com.artifex.mupdf.fitz.Pixmap
import com.artifex.mupdf.fitz.Rect
import kr.hossam.lecturestudio.android.engine.api.Permission
import java.io.File
import kotlin.math.sqrt

// 인쇄할 PDF 만들기(ARCHITECTURE 「인쇄」). 모두 엔진 스레드에서만 부름

/**
 * [source]의 [pages]를 인쇄할 PDF를 [target]에 씀. 인쇄 서비스는 암호를 묻지 못하고 주석을 그리지 않기도 하므로,
 * 암호를 풀고 양식과 [marks]면 주석까지 쪽 내용에 그려 넣음. 고품질 인쇄를 막은 문서는 쪽을 그림으로 바꿈.
 * [checkActive]는 쪽마다 부르고, 던지면 멈춤
 */
internal fun printPdf(
    source: File,
    password: String?,
    pages: List<Int>,
    marks: Boolean,
    target: File,
    checkActive: () -> Unit,
) = withPdf(source, password) { document ->
    val access = document.readAccess()
    check(access.allows(Permission.PRINT)) { "printing is not allowed" }
    if (pages.size < document.countPages()) document.rearrangePages(pages.toIntArray())
    document.bake(marks, true)
    if (!marks) {
        for (page in 0 until document.countPages()) document.findPage(page).delete("Annots")
    }
    if (access.allows(Permission.PRINT_HQ)) {
        document.save(target.path, "garbage,encrypt=none")
    } else {
        val pictures = PDFDocument()
        try {
            for (page in 0 until document.countPages()) {
                checkActive()
                pictures.addPicture(document, page)
            }
            pictures.save(target.path, "compress")
        } finally {
            pictures.destroy()
        }
    }
}

/** [source]의 [page]쪽을 그린 그림 한 장짜리 쪽을 끝에 더함 */
private fun PDFDocument.addPicture(
    source: PDFDocument,
    page: Int,
) = source.loadPage(page).fitzUse { from ->
    val (width, height) = from.bounds.toPageSize()
    val pixmap = from.toPixmap(Matrix(printScale(width, height)), ColorSpace.DeviceRGB, false, true)
    val objects = newDictionary()
    objects.put("Im", addJpeg(pixmap))
    val resources = newDictionary()
    resources.put("XObject", objects)
    insertPage(-1, addPage(Rect(0f, 0f, width, height), 0, resources, "q $width 0 0 $height 0 0 cm /Im Do Q"))
}

/** 쪽마다 압축하지 않은 그림을 들고 있으면 메모리가 모자라므로 JPEG로 넣음. [pixmap]은 여기서 놓음 */
private fun PDFDocument.addJpeg(pixmap: Pixmap) =
    try {
        val jpeg = pixmap.asJPEG(JPEG_QUALITY, false)
        try {
            val image = Image(jpeg)
            try {
                addImage(image)
            } finally {
                image.destroy()
            }
        } finally {
            jpeg.destroy()
        }
    } finally {
        pixmap.destroy()
    }

/** 저품질 인쇄에서 1pt를 그릴 px. 아주 큰 쪽은 [MAX_PIXELS]를 넘지 않게 줄임(원본 `printScale`) */
internal fun printScale(
    width: Float,
    height: Float,
): Float = minOf(LOW_DPI / 72f, sqrt(MAX_PIXELS / (width * height)))

private const val LOW_DPI = 150
private const val MAX_PIXELS = 25_000_000f
private const val JPEG_QUALITY = 92
