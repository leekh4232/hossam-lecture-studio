package kr.hossam.lecturestudio.android.engine.pdf

import kr.hossam.lecturestudio.android.core.model.Outcome
import kr.hossam.lecturestudio.android.engine.api.AnnotCommand
import kr.hossam.lecturestudio.android.engine.api.EditableDocument
import kr.hossam.lecturestudio.android.engine.api.Edited
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class FormTest {
    /** 두 쪽에 한 칸씩 있는 이름 칸, 내보내기 값이 따로 있는 나라 칸 */
    private val form =
        pdfOf(
            "<< /Type /Catalog /Pages 2 0 R /AcroForm << /Fields [5 0 R 8 0 R] " +
                "/DR << /Font << /Helv 9 0 R >> >> /DA (/Helv 12 Tf 0 g) >> >>",
            "<< /Type /Pages /Kids [3 0 R 4 0 R] /Count 2 /MediaBox [0 0 400 600] >>",
            "<< /Type /Page /Parent 2 0 R /Annots [6 0 R 8 0 R] >>",
            "<< /Type /Page /Parent 2 0 R /Annots [7 0 R] >>",
            "<< /T (name) /FT /Tx /Kids [6 0 R 7 0 R] >>",
            "<< /Type /Annot /Subtype /Widget /Parent 5 0 R /Rect [50 500 200 520] >>",
            "<< /Type /Annot /Subtype /Widget /Parent 5 0 R /Rect [50 400 200 420] >>",
            "<< /Type /Annot /Subtype /Widget /T (country) /FT /Ch /Ff 131072 /Rect [50 300 200 320] " +
                "/V (KR) /Opt [[(KR) (Korea)] [(US) (America)] (Plain)] >>",
            "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
        )

    private suspend fun EditableDocument.run(command: AnnotCommand): Edited = (annotator.run(command) as Outcome.Ok).value

    private suspend fun EditableDocument.fill(
        field: Int,
        value: String,
    ) = run(AnnotCommand.Fill(0, annotator.fields(0)[field].ref, value))

    /** 칸의 외형에 그려진 글 */
    private fun shownIn(
        file: File,
        page: Int,
        field: Int = 0,
    ): String? =
        look(file, page) { _, sheet ->
            val look =
                sheet.widgets[field]
                    .`object`
                    .get("AP")
                    .get("N")
                    .readStream()
                    .decodeToString()
            Regex("""\((.*)\) Tj""").find(look)?.groupValues?.get(1)
        }

    @Test
    fun sameFieldChangesOnEveryPage() {
        val filled =
            edit(form) {
                assertNull(it.fill(0, "Kim").page)
                assertNull(it.fill(0, "Lee").page)
                assertEquals(Edited(page = null), it.run(AnnotCommand.Undo))
            }
        assertEquals(listOf("Kim", "Kim"), listOf(0, 1).map { shownIn(filled, it) })
    }

    @Test
    fun choiceKeepsItsExportValueAndShowsItsText() {
        val filled =
            edit(form) {
                assertEquals("Korea", it.annotator.fields(0)[1].value)
                assertEquals(0, it.fill(1, "America").page)
                assertEquals("America", it.annotator.fields(0)[1].value)
            }
        // 다시 열어 다른 칸을 채워도 그대로임
        val again = edit(filled) { it.fill(0, "Kim") }
        for (file in listOf(filled, again)) {
            assertEquals(
                "US",
                look(file) { _, page ->
                    page.widgets[1]
                        .`object`
                        .get("V")
                        .asString()
                },
            )
            assertEquals("America", shownIn(file, page = 0, field = 1))
        }
        val plain = edit(form) { it.fill(1, "Plain") }
        assertEquals(
            "Plain",
            look(plain) { _, page ->
                page.widgets[1]
                    .`object`
                    .get("V")
                    .asString()
            },
        )
    }
}
