package kr.hossam.lecturestudio.android.core.model.lesson

import java.text.Normalizer

// 강의 판서가 가리키는 글 찾기(PC판 desktop/upstream/pdf-viewer/src/worker/engine.ts의 textPlaces를 옮김)

/** 쪽에 놓인 글자 하나. [text]는 한 글자여도 두 칸일 수 있음 */
class Glyph(
    val text: String,
    val box: Box,
)

private class Letter(
    val c: Char,
    /** 줄 끝에 넣은 빈칸이나 여러 빈칸을 하나로 센 것이면 null */
    val box: Box?,
    val line: Int,
)

/** 찾은 글 앞뒤로 보여 줄 글자 수 */
private const val BEFORE = 12
private const val AFTER = 40

/** [lines]에서 [needle]이 있는 곳을 차례대로 모두. 줄을 넘어 이어 찾고, 없으면 빈칸을 세지 않고 다시 찾음 */
fun textPlaces(
    lines: List<List<Glyph>>,
    needle: String,
): List<FoundPlace> = places(lines, needle, spaces = true).ifEmpty { places(lines, needle, spaces = false) }

private fun places(
    lines: List<List<Glyph>>,
    needle: String,
    spaces: Boolean,
): List<FoundPlace> {
    val letters = mutableListOf<Letter>()
    val add = { c: Char, box: Box?, line: Int ->
        if (!c.isJsSpace()) {
            letters += Letter(c, box, line)
        } else if (spaces && letters.isNotEmpty() && letters.last().c != ' ') {
            letters += Letter(' ', null, line)
        }
    }
    lines.forEachIndexed { i, line ->
        // 붙여 쓴 글자(ﬁ)는 그것이 나타내는 글자들로 셈
        for (glyph in line) for (c in glyph.text.nfkc()) add(c, glyph.box, i)
        add(' ', null, i)
    }
    val joined = String(CharArray(letters.size) { letters[it].c })
    val wanted = needle.nfkc().squeezed(if (spaces) " " else "").trim()
    if (wanted.isEmpty()) return emptyList()
    return generateSequence(joined.indexOf(wanted)) { joined.indexOf(wanted, it + wanted.length) }
        .takeWhile { it >= 0 }
        .map { at ->
            val end = at + wanted.length
            val byLine = letters.subList(at, end).filter { it.box != null }.groupBy({ it.line }) { it.box!! }
            val around = "${joined.substring(maxOf(0, at - BEFORE), at)}[$wanted]${joined.drop(end).take(AFTER)}"
            FoundPlace(around, byLine.values.map(::around))
        }.toList()
}

private fun String.nfkc() = Normalizer.normalize(this, Normalizer.Form.NFKC)

/** 이어진 빈칸마다 [to]로 바꿈 */
private fun String.squeezed(to: String): String =
    buildString {
        this@squeezed.forEachIndexed { i, c ->
            if (!c.isJsSpace()) {
                append(c)
            } else if (i == 0 || !this@squeezed[i - 1].isJsSpace()) {
                append(to)
            }
        }
    }
