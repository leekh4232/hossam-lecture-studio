package kr.hossam.lecturestudio.android.engine.pdf

import com.artifex.mupdf.fitz.PDFDocument
import kotlinx.coroutines.runBlocking
import kr.hossam.lecturestudio.android.engine.api.AnnotCommand
import kr.hossam.lecturestudio.android.engine.api.EditableDocument
import kr.hossam.lecturestudio.android.engine.api.PageCommand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 지운 쪽의 글이 저장한 파일에 남지 않고, 남은 쪽의 태그와 양식은 그대로인지 */
class DeadPagesTest {
    private fun stream(text: String) =
        "BT /F 12 Tf 20 500 Td /P << /MCID 0 >> BDC ($text) Tj EMC ET".let { "<< /Length ${it.length} >>\nstream\n$it\nendstream" }

    /** 첫 쪽에는 `Open`, 둘째 쪽에는 `Secret`이 든 태그 달린 PDF. 문단 하나와 양식 칸 하나는 두 쪽에 걸침 */
    private val tagged =
        pdfOf(
            "<< /Type /Catalog /Pages 2 0 R /OpenAction [4 0 R /Fit] /StructTreeRoot 8 0 R /MarkInfo << /Marked true >> " +
                "/Threads [20 0 R] /AcroForm << /Fields [14 0 R 15 0 R 16 0 R] /CO [15 0 R] /DA (/F 12 Tf 0 g) " +
                "/DR << /Font << /F 7 0 R >> >> >> >>",
            "<< /Type /Pages /Kids [3 0 R 4 0 R] /Count 2 /MediaBox [0 0 400 600] /Resources << /Font << /F 7 0 R >> >> >>",
            "<< /Type /Page /Parent 2 0 R /Contents 5 0 R /StructParents 0 /Annots [14 0 R 17 0 R] /B [21 0 R] >>",
            "<< /Type /Page /Parent 2 0 R /Contents 6 0 R /StructParents 1 /Annots [15 0 R 18 0 R 19 0 R] /B [22 0 R] >>",
            stream("Open"),
            stream("Secret"),
            "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
            "<< /Type /StructTreeRoot /K 9 0 R /ParentTree << /Nums [0 [10 0 R] 1 [11 0 R]] >> >>",
            "<< /Type /StructElem /S /Document /P 8 0 R /K [10 0 R 11 0 R 12 0 R 13 0 R] >>",
            "<< /Type /StructElem /S /P /P 9 0 R /Pg 3 0 R /K 0 /ActualText (Open) >>",
            "<< /Type /StructElem /S /P /P 9 0 R /Pg 4 0 R /K [0] /ActualText (Secret) >>",
            "<< /Type /StructElem /S /P /P 9 0 R /Pg 3 0 R /K [0 << /Type /MCR /Pg 4 0 R /MCID 0 >>] /Alt (Open Secret) >>",
            "<< /Type /StructElem /S /Link /P 9 0 R /K << /Type /OBJR /Obj 19 0 R >> /Alt (Secret) >>",
            "<< /Type /Annot /Subtype /Widget /T (open) /FT /Tx /V (Open) /Rect [50 400 200 420] /P 3 0 R >>",
            "<< /Type /Annot /Subtype /Widget /T (secret) /FT /Tx /V (Secret) /Rect [50 400 200 420] /P 4 0 R >>",
            "<< /T (both) /FT /Tx /V (Both) /Kids [17 0 R 18 0 R] >>",
            "<< /Type /Annot /Subtype /Widget /Parent 16 0 R /Rect [50 300 200 320] /P 3 0 R >>",
            "<< /Type /Annot /Subtype /Widget /Parent 16 0 R /Rect [50 300 200 320] /P 4 0 R >>",
            "<< /Type /Annot /Subtype /Link /Rect [50 200 200 220] /Contents (Secret) /A << /S /URI /URI (https://example.com/Secret) >> >>",
            "<< /Type /Thread /F 21 0 R >>",
            "<< /Type /Bead /T 20 0 R /N 22 0 R /V 22 0 R /P 3 0 R /R [0 0 400 600] >>",
            "<< /Type /Bead /T 20 0 R /N 21 0 R /V 21 0 R /P 4 0 R /R [0 0 400 600] >>",
        )

    private fun File.has(text: String) = readText(Charsets.ISO_8859_1).contains(text)

    private fun PDFDocument.root(vararg path: String) = path.fold(trailer.get("Root")) { at, key -> at.get(key) }

    private suspend fun EditableDocument.deleteSecond() = assertNull(execute(PageCommand.Delete(listOf(1))))

    @Test
    fun deletedPageLeavesNothing() {
        val saved = edit(tagged) { it.deleteSecond() }
        assertFalse(saved.has("Secret"))
        look(saved) { document, _ ->
            assertEquals(1, document.countPages())
            assertTrue(document.root("OpenAction").isNull)
            val fields = document.root("AcroForm", "Fields").items()
            assertEquals(listOf("open", "both"), fields.map { it.get("T").asString() })
            assertEquals(1, fields[1].get("Kids").size())
            assertEquals("Both", fields[1].get("V").asString())
            val tags = document.root("StructTreeRoot", "K", "K").items()
            assertEquals(2, tags.size)
            assertEquals("Open", tags[0].get("ActualText").asString())
            assertEquals(1, tags[1].get("K").size())
        }
    }

    @Test
    fun deletedPageComesBack() {
        val saved =
            edit(tagged) {
                it.deleteSecond()
                assertNull(it.execute(AnnotCommand.Undo))
                assertEquals(2, it.pageCount)
            }
        assertTrue(saved.has("(Secret) Tj"))
    }

    @Test
    fun movedPageKeepsItsTags() {
        val saved = edit(tagged) { assertNull(it.execute(PageCommand.Move(listOf(1), 0))) }
        look(saved) { document, _ ->
            assertEquals(4, document.root("StructTreeRoot", "K", "K").size())
            assertEquals(3, document.root("AcroForm", "Fields").size())
        }
    }

    @Test
    fun taggedPagesAllDeletedLeaveNoTags() {
        val saved =
            edit(tagged) {
                assertNull(it.execute(PageCommand.Blank(0)))
                assertNull(it.execute(PageCommand.Delete(listOf(1, 2))))
            }
        assertFalse(saved.has("Open)") || saved.has("Secret"))
        look(saved) { document, _ -> assertTrue(document.root("StructTreeRoot").isNull) }
    }

    @Test
    fun extractedAndPrintedPagesBringNothingElse() =
        runBlocking {
            val engine = PdfEngine { null }
            val extracted = File.createTempFile("extracted", ".pdf", tagged.parentFile)
            assertNull(engine.extract(tagged, null, listOf(0), extracted))
            assertTrue(extracted.has("(Open) Tj") && !extracted.has("Secret"))
            val printed = File.createTempFile("printed", ".pdf", tagged.parentFile)
            assertNull(engine.print(tagged, null, listOf(0), marks = true, printed))
            assertTrue(printed.has("(Open) Tj") && !printed.has("Secret"))
        }
}
