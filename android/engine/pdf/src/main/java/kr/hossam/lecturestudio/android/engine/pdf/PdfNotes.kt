package kr.hossam.lecturestudio.android.engine.pdf

import com.artifex.mupdf.fitz.Buffer
import com.artifex.mupdf.fitz.PDFDocument
import com.artifex.mupdf.fitz.PDFObject
import com.artifex.mupdf.fitz.Rect
import kr.hossam.lecturestudio.android.core.model.NoteMark
import kr.hossam.lecturestudio.android.core.model.NotePage
import kr.hossam.lecturestudio.android.core.model.NoteSheet
import kr.hossam.lecturestudio.android.core.model.draw
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.SecureRandom
import java.util.Locale
import java.util.zip.DeflaterOutputStream
import kotlin.math.roundToInt

// 노트와 플래너 쪽 만들기(ARCHITECTURE 「노트와 플래너」). MuPDF를 부르는 함수는 모두 엔진 스레드에서만 부름

/** [page] 한 쪽짜리 새 PDF를 [target]에 씀 */
internal fun writeNotePdf(
    page: NotePage,
    target: File,
) = withNotePdf(page) { pdf ->
    // 같은 노트를 두 번 만들어도 파일 지문이 달라야 다른 문서로 봄. 둘째 값은 MuPDF가 저장할 때 새로 만듦
    val id = ByteArray(ID_BYTES).also(SecureRandom()::nextBytes)
    val ids = pdf.newArray()
    repeat(2) { ids.append(pdf.newByteString(id)) }
    pdf.trailer.put("ID", ids)
    pdf.save(target.path, "garbage")
}

/** [page] 한 쪽만 든 문서로 [block]을 함. 다른 문서에 넣을 때도 여기서 글꼴을 줄인 뒤 옮겨, 그 문서의 글꼴을 건드리지 않음 */
internal fun <R> withNotePdf(
    page: NotePage,
    block: (PDFDocument) -> R,
): R {
    val sheet = page.draw()
    val pdf = PDFDocument()
    try {
        val texts = sheet.marks.filterIsInstance<NoteMark.Label>().map { it.text }
        if (texts.isEmpty()) {
            pdf.addSheet(sheet, pdf.newDictionary(), emptyMap())
        } else {
            pdf.addSheetWithText(sheet, texts)
        }
        return block(pdf)
    } finally {
        pdf.destroy()
    }
}

/** 글자 하나. [width]는 1pt 글자일 때의 너비 */
internal class Glyph(
    val id: Int,
    val width: Float,
)

private fun PDFDocument.addSheetWithText(
    sheet: NoteSheet,
    texts: List<String>,
) {
    val font = KoreanFont.openToEmbed()
    try {
        val glyphs =
            texts.flatMap { it.toList() }.toSortedSet().associateWith {
                val id = font.encodeCharacter(it.code)
                Glyph(id, font.advanceGlyph(id))
            }
        val entry = addFont(font)
        val fonts = newDictionary()
        fonts.put(FONT_NAME, entry)
        val resources = newDictionary()
        resources.put("Font", fonts)
        addSheet(sheet, resources, glyphs)
        keepOnly(entry, glyphs)
    } finally {
        font.destroy()
    }
}

private fun PDFDocument.addSheet(
    sheet: NoteSheet,
    resources: PDFObject,
    glyphs: Map<Char, Glyph>,
) {
    val page = addPage(Rect(0f, 0f, sheet.size.width, sheet.size.height), 0, resources, "")
    page.put("Contents", addPacked(sheet.content(glyphs)))
    page.markNote()
    insertPage(0, page)
}

/** 글꼴 [entry]에 쪽에 쓴 [glyphs]만 남김. MuPDF는 글꼴 파일만 줄이고 너비와 유니코드 표는 모든 글자의 것을 남김 */
private fun PDFDocument.keepOnly(
    entry: PDFObject,
    glyphs: Map<Char, Glyph>,
) {
    val cid = entry.get("DescendantFonts").get(0)
    val descriptor = cid.get("FontDescriptor")
    // MuPDF는 글꼴 파일의 경로를 이름으로 적음. 줄이면서 이 이름 앞에 `ABCDEF+` 꼴의 표시를 붙이므로 줄이기 전에 고침
    entry.put("BaseFont", newName(KoreanFont.NAME))
    cid.put("BaseFont", newName(KoreanFont.NAME))
    descriptor.put("FontName", newName(KoreanFont.NAME))
    subsetFonts()
    entry.put("ToUnicode", addPacked(unicodeMap(glyphs)))
    val widths = newArray()
    for (glyph in glyphs.values.sortedBy { it.id }) {
        val width = newArray()
        width.push((glyph.width * 1000).roundToInt())
        widths.push(glyph.id)
        widths.append(width)
    }
    cid.put("W", widths)
    val file = descriptor.get("FontFile2")
    withBuffer(file.readStream().packed()) { file.writeRawStream(it) }
    file.put("Filter", newName(PACKED))
}

private fun PDFDocument.addPacked(text: String): PDFObject {
    val dictionary = newDictionary()
    dictionary.put("Filter", newName(PACKED))
    return withBuffer(text.toByteArray().packed()) { addRawStream(it, dictionary) }
}

private inline fun <R> withBuffer(
    bytes: ByteArray,
    block: (Buffer) -> R,
): R {
    val buffer = Buffer()
    try {
        buffer.writeBytes(bytes)
        return block(buffer)
    } finally {
        buffer.destroy()
    }
}

private fun ByteArray.packed(): ByteArray {
    val out = ByteArrayOutputStream()
    DeflaterOutputStream(out).use { it.write(this) }
    return out.toByteArray()
}

/** 쪽 내용 흐름. PDF는 왼쪽 아래가 원점이라 높이를 뒤집음 */
internal fun NoteSheet.content(glyphs: Map<Char, Glyph>): String =
    buildString {
        // 끝이 둥근 아주 짧은 선이 점이 됨
        if (marks.any { it is NoteMark.Dot }) appendLine("1 J")
        // 점이 이천 개가 넘으므로 색과 굵기는 바뀔 때만 적음
        var stroke: Pair<Int, Float>? = null

        fun line(
            x0: Float,
            y0: Float,
            x1: Float,
            y1: Float,
            width: Float,
            color: Int,
        ) {
            if (stroke != color to width) appendLine("${rgb(color)} RG ${number(width)} w")
            stroke = color to width
            appendLine("${number(x0)} ${number(size.height - y0)} m ${number(x1)} ${number(size.height - y1)} l S")
        }
        for (mark in marks) {
            when (mark) {
                is NoteMark.Fill -> {
                    val (left, _, _, bottom) = mark.area
                    val box = listOf(left, size.height - bottom, mark.area.width, mark.area.height)
                    appendLine("${rgb(mark.color)} rg ${box.joinToString(" ", transform = ::number)} re f")
                }
                is NoteMark.Line -> line(mark.from.x, mark.from.y, mark.to.x, mark.to.y, mark.width, mark.color)
                is NoteMark.Dot -> line(mark.at.x, mark.at.y, mark.at.x + DOT_LENGTH, mark.at.y, mark.radius * 2, mark.color)
                is NoteMark.Label -> {
                    val shown = mark.text.map(glyphs::getValue)
                    val shift = if (mark.centered) shown.sumOf { it.width.toDouble() }.toFloat() * mark.size / 2 else 0f
                    val at = "${number(mark.at.x - shift)} ${number(size.height - mark.at.y)}"
                    val text = shown.joinToString("") { hex(it.id) }
                    appendLine("BT ${rgb(mark.color)} rg /$FONT_NAME ${number(mark.size)} Tf $at Td <$text> Tj ET")
                }
            }
        }
    }

/** 글자 번호를 유니코드로 되돌리는 표. 이것이 있어야 다른 앱에서도 글을 찾고 복사함 */
internal fun unicodeMap(glyphs: Map<Char, Glyph>): String =
    buildString {
        appendLine("/CIDInit /ProcSet findresource begin")
        appendLine("12 dict begin")
        appendLine("begincmap")
        appendLine("/CIDSystemInfo << /Registry (Adobe) /Ordering (UCS) /Supplement 0 >> def")
        appendLine("/CMapName /Adobe-Identity-UCS def")
        appendLine("/CMapType 2 def")
        appendLine("1 begincodespacerange")
        appendLine("<0000> <FFFF>")
        appendLine("endcodespacerange")
        // 한 묶음에 100개까지만 적을 수 있음
        for (part in glyphs.entries.chunked(100)) {
            appendLine("${part.size} beginbfchar")
            for ((char, glyph) in part) appendLine("<${hex(glyph.id)}> <${hex(char.code)}>")
            appendLine("endbfchar")
        }
        appendLine("endcmap")
        appendLine("CMapName currentdict /CMap defineresource pop")
        appendLine("end")
        appendLine("end")
    }

private fun hex(code: Int) = "%04X".format(Locale.ROOT, code)

// 내용 흐름에는 1E-4 같은 수를 쓸 수 없음
private fun number(value: Float) = String.format(Locale.ROOT, "%.2f", value)

private fun rgb(color: Int) = color.toPdfColor().joinToString(" ") { String.format(Locale.ROOT, "%.3f", it) }

private const val FONT_NAME = "F0"
private const val PACKED = "FlateDecode"
private const val ID_BYTES = 16

/** 길이가 없는 선은 그리지 않는 PDF 앱이 있음 */
private const val DOT_LENGTH = 0.01f
