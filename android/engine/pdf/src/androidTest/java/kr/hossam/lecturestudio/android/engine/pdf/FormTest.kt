package kr.hossam.lecturestudio.android.engine.pdf

import kr.hossam.lecturestudio.android.core.model.Outcome
import kr.hossam.lecturestudio.android.engine.api.AnnotCommand
import kr.hossam.lecturestudio.android.engine.api.EditableDocument
import kr.hossam.lecturestudio.android.engine.api.Edited
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    /** 고르기 칸 [field] 하나가 있는 쪽. [form]은 양식에 더 적을 것 */
    private fun choice(
        field: String,
        form: String = "",
    ) = pdfOf(
        "<< /Type /Catalog /Pages 2 0 R /AcroForm << /Fields [4 0 R 5 0 R 6 0 R] $form " +
            "/DR << /Font << /Helv 7 0 R >> >> /DA (/Helv 12 Tf 0 g) >> >>",
        "<< /Type /Pages /Kids [3 0 R 8 0 R] /Count 2 /MediaBox [0 0 400 600] >>",
        "<< /Type /Page /Parent 2 0 R /Annots [4 0 R 5 0 R] >>",
        "<< /Type /Annot /Subtype /Widget /T (country) /FT /Ch /Ff 131072 /Rect [50 300 200 320] $field >>",
        "<< /Type /Annot /Subtype /Widget /T (name) /FT /Tx /Rect [50 500 200 520] /V (Kim) >>",
        "<< /Type /Annot /Subtype /Widget /T (home) /FT /Ch /Ff 131072 /Rect [50 300 200 320] /V (KR) /Opt [[(KR) (Korea)]] >>",
        "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
        "<< /Type /Page /Parent 2 0 R /Annots [6 0 R] >>",
    )

    @Test
    fun koreanExportValueStaysReadable() {
        // 「대한」과 「미국」
        val file = choice("/V <FEFFB300D55C> /Opt [[<FEFFB300D55C> (Korea)] [<FEFFBBF8AD6D> (America)]]")
        val filled =
            edit(file) {
                it.fill(0, "America")
                assertEquals("America", it.annotator.fields(0)[0].value)
            }
        val value =
            look(filled) { _, page ->
                page.widgets[0]
                    .`object`
                    .get("V")
                    .asByteString()
            }
        assertEquals(listOf(0xFE, 0xFF, 0xBB, 0xF8, 0xAD, 0x6D), value.map { it.toInt() and 0xFF })
    }

    @Test
    fun choiceIsDrawnAgainWhenItsTextIsTheOldExportValue() {
        val file =
            pdfOf(
                "<< /Type /Catalog /Pages 2 0 R /AcroForm << /Fields [5 0 R] /DR << /Font << /Helv 8 0 R >> >> /DA (/Helv 12 Tf 0 g) >> >>",
                "<< /Type /Pages /Kids [3 0 R 4 0 R] /Count 2 /MediaBox [0 0 400 600] >>",
                "<< /Type /Page /Parent 2 0 R /Annots [6 0 R] >>",
                "<< /Type /Page /Parent 2 0 R /Annots [7 0 R] >>",
                "<< /T (size) /FT /Ch /Ff 131072 /Kids [6 0 R 7 0 R] /V (0) /Opt [[(0) (1)] [(1) (2)]] >>",
                "<< /Type /Annot /Subtype /Widget /Parent 5 0 R /Rect [50 500 200 520] >>",
                "<< /Type /Annot /Subtype /Widget /Parent 5 0 R /Rect [50 400 200 420] >>",
                "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
            )
        val drawn = edit(file) { it.fill(0, "2") }
        assertEquals(listOf("2", "2"), listOf(0, 1).map { shownIn(drawn, it) })
        val filled = edit(drawn) { it.fill(0, "1") }
        assertEquals(listOf("1", "1"), listOf(0, 1).map { shownIn(filled, it) })
    }

    @Test
    fun formDrawnOnOpenShowsTheTextOfItsChoices() {
        val file = choice("/V (KR) /Opt [[(KR) (Korea)] [(US) (America)]]", form = "/NeedAppearances true")
        val opened = edit(file) { assertFalse(it.annotator.history.value.canUndo) }
        assertEquals(listOf("Korea", "Kim"), listOf(0, 1).map { shownIn(opened, page = 0, field = it) })
        val filled = edit(file) { assertEquals(0, it.fill(0, "America").page) }
        assertEquals(listOf("America", "Kim"), listOf(0, 1).map { shownIn(filled, page = 0, field = it) })
        assertEquals("Korea", shownIn(filled, page = 1))
        assertEquals(
            "KR",
            look(filled, page = 1) { _, page ->
                page.widgets[0]
                    .`object`
                    .get("V")
                    .asString()
            },
        )
    }
}
