package kr.hossam.lecturestudio.android.engine.pdf

import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import com.artifex.mupdf.fitz.Document
import com.artifex.mupdf.fitz.PDFDocument
import com.artifex.mupdf.fitz.PDFPage
import kotlinx.coroutines.runBlocking
import kr.hossam.lecturestudio.android.engine.api.EditableDocument
import kr.hossam.lecturestudio.android.engine.api.OpenResult
import kr.hossam.lecturestudio.android.engine.api.OpenSource
import org.junit.Assert.assertNull
import java.io.File

private val folder: File get() = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir

/** [objects]가 1번 객체부터 차례로 든 PDF. 1번은 문서의 뿌리 */
internal fun pdfOf(vararg objects: String): File {
    val text = StringBuilder("%PDF-1.7\n")
    val starts =
        objects.mapIndexed { i, body ->
            text.length.also { text.append("${i + 1} 0 obj\n$body\nendobj\n") }
        }
    val xref = text.length
    text.append("xref\n0 ${objects.size + 1}\n0000000000 65535 f \n")
    starts.forEach { text.append("%010d 00000 n \n".format(it)) }
    text.append("trailer\n<< /Size ${objects.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
    return File.createTempFile("test", ".pdf", folder).also { it.writeText(text.toString(), Charsets.ISO_8859_1) }
}

/** 엔진으로 [file]을 열어 [block]을 하고, 저장한 사본을 돌려줌 */
internal fun edit(
    file: File,
    block: suspend (EditableDocument) -> Unit,
): File =
    runBlocking {
        val opened =
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use {
                PdfEngine { null }.open(OpenSource(it), null) {}
            }
        ((opened as OpenResult.Opened).document as EditableDocument).use { document ->
            block(document)
            File.createTempFile("saved", ".pdf", folder).also { assertNull(document.writeCopy(it, null, false) {}) }
        }
    }

/** 저장한 [file]의 [page]를 MuPDF로 봄 */
internal fun <R> look(
    file: File,
    page: Int = 0,
    block: (PDFDocument, PDFPage) -> R,
): R =
    runBlocking(engineDispatcher) {
        val document = Document.openDocument(file.path) as PDFDocument
        try {
            document.loadPage(page).fitzUse { block(document, it as PDFPage) }
        } finally {
            document.destroy()
        }
    }

/** 400×600pt인 빈 쪽 하나. [rotation]만큼 돌아가 있음 */
internal fun blankPdf(rotation: Int = 0): File =
    pdfOf(
        "<< /Type /Catalog /Pages 2 0 R >>",
        "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
        "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 400 600] /Rotate $rotation >>",
    )
