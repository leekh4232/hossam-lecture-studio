package kr.hossam.lecturestudio.android.engine.pdf

import kr.hossam.lecturestudio.android.core.model.FloatRect
import kr.hossam.lecturestudio.android.core.model.Outcome
import kr.hossam.lecturestudio.android.engine.api.AnnotCommand
import kr.hossam.lecturestudio.android.engine.api.EditableDocument
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 지우거나 바꾼 글이 같은 파일에 저장한 뒤 파일 안에 남지 않는지 */
class TakenOutTest {
    /** 글 칸 하나가 있는 쪽 */
    private val form =
        pdfOf(
            "<< /Type /Catalog /Pages 2 0 R /AcroForm << /Fields [4 0 R] /DR << /Font << /Helv 5 0 R >> >> /DA (/Helv 12 Tf 0 g) >> >>",
            "<< /Type /Pages /Kids [3 0 R] /Count 1 /MediaBox [0 0 400 600] >>",
            "<< /Type /Page /Parent 2 0 R /Annots [4 0 R] >>",
            "<< /Type /Annot /Subtype /Widget /T (name) /FT /Tx /Rect [50 500 200 520] >>",
            "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
        )

    private suspend fun EditableDocument.run(command: AnnotCommand): Int = (annotator.run(command) as Outcome.Ok).value.ref ?: 0

    private suspend fun EditableDocument.note(text: String) = run(AnnotCommand.AddNote(0, 50f, 50f, text))

    private suspend fun EditableDocument.box(text: String) =
        run(AnnotCommand.Write(0, FloatRect(50f, 100f, 300f, 100f), text, 12f, 0, wrap = true))

    private suspend fun EditableDocument.first() = annotator.annots(0)[0].ref

    private suspend fun EditableDocument.fill(value: String) = run(AnnotCommand.Fill(0, annotator.fields(0)[0].ref, value))

    /** 고친 [file]을 저장한 파일에 `Secret`이 남지 않고, 덧붙였는지가 [appends]와 같은지 */
    private fun check(
        file: File,
        appends: Boolean,
        block: suspend (EditableDocument) -> Unit,
    ) {
        val saved =
            edit(file) {
                block(it)
                assertEquals(appends, it.canAppend())
            }
        assertFalse(saved.readText(Charsets.ISO_8859_1).contains("Secret"))
    }

    @Test
    fun whatWasNeverSavedLeavesNothing() {
        check(form, appends = false) { it.run(AnnotCommand.Delete(0, it.note("Secret"))) }
        check(form, appends = false) { it.run(AnnotCommand.Delete(0, it.box("Secret"))) }
        check(form, appends = false) { it.run(AnnotCommand.Contents(0, it.note("Secret"), "Open")) }
        check(form, appends = true) {
            it.note("Secret")
            it.run(AnnotCommand.Undo)
            it.note("Open")
        }
    }

    @Test
    fun whatTheFileHadLeavesNothing() {
        val noted = edit(form) { it.note("Secret") }
        check(noted, appends = false) { it.run(AnnotCommand.Delete(0, it.first())) }
        check(noted, appends = false) { it.run(AnnotCommand.Contents(0, it.first(), "Open")) }
        val boxed = edit(form) { it.box("Secret") }
        check(boxed, appends = false) { it.run(AnnotCommand.Contents(0, it.first(), "Open")) }
        val filled = edit(form) { it.fill("Secret") }
        check(filled, appends = false) { it.fill("") }
    }

    /** 답글이 가리켜 저장할 때 정리되지 않는 메모, 서식 있는 글이 함께 적힌 칸 */
    @Test
    fun whatOthersPointToLeavesNothing() {
        val answered =
            pdfOf(
                "<< /Type /Catalog /Pages 2 0 R >>",
                "<< /Type /Pages /Kids [3 0 R] /Count 1 /MediaBox [0 0 400 600] >>",
                "<< /Type /Page /Parent 2 0 R /Annots [4 0 R 5 0 R] >>",
                "<< /Type /Annot /Subtype /Text /Rect [50 500 66 516] /Contents (Secret) /RC (<body>Secret</body>) >>",
                "<< /Type /Annot /Subtype /Text /Rect [80 500 96 516] /Contents (Answer) /IRT 4 0 R >>",
            )
        check(answered, appends = false) { it.run(AnnotCommand.Delete(0, it.first())) }
        edit(answered) {
            it.run(AnnotCommand.Delete(0, it.first()))
            it.run(AnnotCommand.Undo)
            assertEquals("Secret", it.annotator.annots(0)[0].text)
        }
        val rich =
            pdfOf(
                "<< /Type /Catalog /Pages 2 0 R /AcroForm << /Fields [4 0 R] /DR << /Font << /Helv 5 0 R >> >> /DA (/Helv 12 Tf 0 g) >> >>",
                "<< /Type /Pages /Kids [3 0 R] /Count 1 /MediaBox [0 0 400 600] >>",
                "<< /Type /Page /Parent 2 0 R /Annots [4 0 R] >>",
                "<< /Type /Annot /Subtype /Widget /T (name) /FT /Tx /Ff 33554432 /Rect [50 500 200 520] /V (Secret) " +
                    "/RV (<body xmlns=\"http://www.w3.org/1999/xhtml\"><p>Secret</p></body>) >>",
                "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
            )
        check(rich, appends = false) { it.fill("Open") }
    }

    @Test
    fun whatOnlyAddsIsAppended() {
        val added =
            edit(form) {
                it.note("One")
                it.fill("Kim")
                it.run(AnnotCommand.Color(0, it.first(), 0))
                it.run(AnnotCommand.Delete(0, it.first()))
                it.run(AnnotCommand.Undo)
                assertTrue(it.canAppend())
            }
        assertTrue(added.readBytes().take(form.length().toInt()) == form.readBytes().toList())
    }
}
