package kr.hossam.lecturestudio.android.engine.pdf

import org.junit.Assert.assertEquals
import org.junit.Test
import java.text.Normalizer

class FindTest {
    private val apart = Normalizer.normalize(WORD, Normalizer.Form.NFD)

    private fun String.hex() = map { "%04X".format(it.code) }.joinToString("", "<", ">")

    private fun stream(content: String) = "<< /Length ${content.length} >>\nstream\n$content\nendstream"

    /** 글자마다 너비 10인 글꼴로 [content]를 쓴 쪽. [unicode]는 글자 번호를 유니코드로 바꾸는 표 */
    private fun page(
        content: String,
        unicode: String,
    ) = pdfOf(
        "<< /Type /Catalog /Pages 2 0 R >>",
        "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
        "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 400 600] /Contents 4 0 R /Resources << /Font << /F 5 0 R >> >> >>",
        stream(content),
        "<< /Type /Font /Subtype /Type0 /BaseFont /X /Encoding /Identity-H /ToUnicode 7 0 R /DescendantFonts [6 0 R] >>",
        "<< /Type /Font /Subtype /CIDFontType2 /BaseFont /X /DW 500 /FontDescriptor 8 0 R " +
            "/CIDSystemInfo << /Registry (Adobe) /Ordering (Identity) /Supplement 0 >> >>",
        stream(
            "begincmap 1 begincodespacerange <0000> <FFFF> endcodespacerange $unicode endcmap",
        ),
        "<< /Type /FontDescriptor /FontName /X /Flags 4 /FontBBox [0 0 500 1000] " +
            "/Ascent 800 /Descent -200 /ItalicAngle 0 /CapHeight 700 /StemV 80 >>",
    )

    /** 자모로 풀린 [WORD]가 윗줄에, 완성형이 아랫줄에 있는 쪽 */
    private val file =
        page(
            "BT /F 20 Tf 50 500 Td ${apart.hex()} Tj 0 -50 Td ${WORD.hex()} Tj ET",
            "2 beginbfrange <1100> <11FF> <1100> <AC00> <D7A3> <AC00> endbfrange",
        )

    @Test
    fun findsLettersWrittenApartToo() {
        edit(file) { document ->
            for (query in listOf(WORD, apart)) {
                val found = document.textSelector.find(0, query)
                assertEquals(listOf(60f, 20f), found.map { it.single().width })
            }
            // 강의의 AI 판서도 같은 자리를 찾음
            assertEquals(listOf(60.0, 20.0), document.finder(0).texts(WORD).map { it.boxes.single().width })
        }
    }

    @Test
    fun accentedLettersAreFoundOnce() {
        for (letter in listOf("é", "が")) {
            val text = Normalizer.normalize(letter, Normalizer.Form.NFD) + "x" + letter
            edit(page("BT /F 20 Tf 50 500 Td ${text.hex()} Tj ET", "1 beginbfrange <0000> <FFFF> <0000> endbfrange")) { document ->
                val found = document.textSelector.find(0, letter)
                assertEquals(letter, listOf(50f, 80f), found.map { it.first().left })
            }
        }
    }

    private companion object {
        const val WORD = "한글"
    }
}
