package kr.hossam.lecturestudio.android.engine.pdf

import com.artifex.mupdf.fitz.Font
import com.artifex.mupdf.fitz.PDFAnnotation
import com.artifex.mupdf.fitz.PDFPage
import kr.hossam.lecturestudio.android.core.model.FloatRect
import java.lang.Character.UnicodeScript

/** 글 상자의 글자 크기. 적혀 있지 않으면 MuPDF가 쓰는 12pt */
internal val PDFAnnotation.textSize: Float get() = defaultAppearance.size.takeIf { it > 0 } ?: 12f

/** 이 글 상자의 글이 다 보이게 [rect]를 넓힘. 엔진 스레드에서만 부름 */
internal fun PDFAnnotation.fitText(
    page: PDFPage,
    rect: FloatRect,
    wrap: Boolean,
): FloatRect =
    fitTurned(rect, turnsOn(page)) { upright ->
        // MuPDF는 글을 테두리 굵기의 두 배만큼 안쪽에 둠
        fitText(contents.orEmpty(), textSize, upright, pad = 2 * borderWidth, wrap) {
            helvetica.advanceGlyph(helvetica.encodeCharacter(it))
        }
    }

/** [page]에 보이는 글 상자의 글이 시계 방향으로 돌아간 횟수(90도씩). 쓴 뒤에 쪽을 돌렸으면 0이 아님 */
internal fun PDFAnnotation.turnsOn(page: PDFPage): Int {
    val ofPage = page.`object`.getInheritable("Rotate").asInteger()
    val ofText = `object`.get("Rotate").asInteger()
    return Math.floorMod(ofPage - ofText, 360) / 90
}

/** 글이 [turns]번 돌아가 누운 [rect]를 세워 [fit]에 맞춘 뒤 도로 눕힘. 글이 시작하는 모서리는 그대로임 */
internal fun fitTurned(
    rect: FloatRect,
    turns: Int,
    fit: (FloatRect) -> FloatRect,
): FloatRect {
    if (turns == 0) return fit(rect)
    val lies = turns % 2 == 1
    val fitted = fit(if (lies) FloatRect(0f, 0f, rect.height, rect.width) else FloatRect(0f, 0f, rect.width, rect.height))
    val width = if (lies) fitted.height else fitted.width
    val height = if (lies) fitted.width else fitted.height
    val left = if (turns == 3) rect.left else rect.right - width
    val top = if (turns == 1) rect.top else rect.bottom - height
    return FloatRect(left, top, left + width, top + height)
}

/** MuPDF가 글 상자의 한글 아닌 글자를 재는 글꼴 */
private val helvetica by lazy { Font("Helvetica") }

/**
 * [rect]를 MuPDF가 [text]를 놓는 모양에 맞춤(원본 `fitText`). MuPDF는 한글과 그 사이의 숫자·빈칸을 모두 1em으로 재고 빈칸에서만
 * 줄을 바꿔서 화면에서 쓸 때보다 넓음. 낱말이 오른쪽으로 나가지 않을 때까지([wrap]이 거짓이면 줄이 바뀌지 않을 때까지) 넓히고,
 * 마지막 줄이 보일 때까지 아래로 늘림. [advance]는 글자의 너비(em)
 */
internal fun fitText(
    text: String,
    size: Float,
    rect: FloatRect,
    pad: Float,
    wrap: Boolean,
    advance: (Int) -> Float,
): FloatRect {
    val room = rect.width - 2 * pad
    val widest = lineWidths(text, size, if (wrap) room else Float.POSITIVE_INFINITY, advance).maxOrNull() ?: 0f
    val right = if (widest > room) rect.left + widest + 2 * pad + SLACK else rect.right
    val lines = lineWidths(text, size, right - rect.left - 2 * pad, advance).size
    return rect.copy(right = right, bottom = maxOf(rect.bottom, rect.top + lines * LEADING * size + 2 * pad))
}

/** MuPDF가 [text]를 [room]pt 안에서 나눈 줄마다의 너비(`pdf-appearance.c`의 `break_string`) */
internal fun lineWidths(
    text: String,
    size: Float,
    room: Float,
    advance: (Int) -> Float,
): List<Float> {
    val chars = text.codePoints().toArray()
    val widths = mutableListOf<Float>()
    var start = 0
    while (start < chars.size) {
        // 줄은 그 뒤에 처음 나오는, 문자가 정해진 글자의 문자로 시작함
        var cjk = (start until chars.size).firstOrNull { !hasNoScript(chars[it]) }?.let { isCjk(chars[it]) } ?: false
        var x = 0f
        // 여기서 줄이 바뀌면 다음 줄이 시작할 자리(마지막 빈칸 뒤)와 그때의 너비
        var next = 0
        var nextX = 0f
        var end = chars.size
        for (i in start until chars.size) {
            val c = chars[i]
            if (c == '\n'.code || c == '\r'.code) {
                end = i + 1
                break
            }
            if (isCjk(c)) {
                cjk = true
            } else if (!hasNoScript(c)) {
                cjk = false
            }
            if (c == ' '.code) {
                next = i + 1
                nextX = x
            }
            x += (if (cjk) 1f else advance(c)) * size
            // 첫 낱말은 아무리 길어도 그 줄에 둠
            if (next > 0 && x > room) {
                end = next
                x = nextX
                break
            }
        }
        widths += x
        start = end
    }
    return widths
}

/** MuPDF가 한중일 글꼴로 쓰고 1em으로 재는 글자. 한중일 부호와 전각·반각 모양도 한자로 침 */
private fun isCjk(c: Int) = c in 0x3000..0x303F || c in 0xFF01..0xFFEE || UnicodeScript.of(c) in CJK_SCRIPTS

/** 숫자, 빈칸, 기호. 앞 글자의 문자를 따름 */
private fun hasNoScript(c: Int) = !isCjk(c) && UnicodeScript.of(c).let { it == UnicodeScript.COMMON || it == UnicodeScript.INHERITED }

private val CJK_SCRIPTS =
    setOf(UnicodeScript.HANGUL, UnicodeScript.HIRAGANA, UnicodeScript.KATAKANA, UnicodeScript.BOPOMOFO, UnicodeScript.HAN)

/** MuPDF의 글 상자 줄 높이(em) */
private const val LEADING = 1.2f

/** 반올림 때문에 줄이 바뀌지 않게 더하는 폭(pt) */
private const val SLACK = 1f
