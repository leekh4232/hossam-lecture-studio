package kr.hossam.lecturestudio.android.engine.pdf

import kr.hossam.lecturestudio.android.core.model.InkStyle
import kr.hossam.lecturestudio.android.core.model.Pt
import kr.hossam.lecturestudio.android.engine.api.AnnotCommand
import kr.hossam.lecturestudio.android.engine.api.AnnotKind
import org.junit.Assert.assertEquals
import org.junit.Test

class HighlightTest {
    private val content = "BT /F 20 Tf 50 500 Td (One) Tj 0 -200 Td (Two) Tj ET"

    private val file =
        pdfOf(
            "<< /Type /Catalog /Pages 2 0 R >>",
            "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 400 600] /Contents 4 0 R /Resources << /Font << /F 5 0 R >> >> >>",
            "<< /Length ${content.length} >>\nstream\n$content\nendstream",
            "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
        )

    /** 글자에 맞추는 형광펜으로 [y] 높이를 가로로 그어 남은 것 */
    private fun drawn(y: Float): AnnotKind {
        val line = listOf(Pt(52f, y), Pt(80f, y))
        var kind: AnnotKind? = null
        edit(file) {
            it.annotator.run(
                AnnotCommand.Highlight(line.first(), line.last(), AnnotCommand.Ink(0, listOf(line), InkStyle(0xFFFF00, 12f, 0.5f))),
            )
            kind =
                it.annotator
                    .annots(0)
                    .single()
                    .kind
        }
        return checkNotNull(kind)
    }

    @Test
    fun betweenLinesTheStrokeStaysAsDrawn() {
        assertEquals(AnnotKind.MARK, drawn(95f))
        assertEquals(AnnotKind.INK, drawn(200f))
    }
}
