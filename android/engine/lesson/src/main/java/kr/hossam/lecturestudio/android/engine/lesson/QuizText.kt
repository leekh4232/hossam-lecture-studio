package kr.hossam.lecturestudio.android.engine.lesson

import org.json.JSONArray

/** 멈춤 문제의 수식 하나. 크기는 그 자리의 글자 크기에 견준 것이고, [up]과 [down]은 글의 밑줄에서 위아래로 */
internal class Formula(
    /** 수식 화면에서 몇 번째인지 */
    val index: Int,
    val width: Float,
    val up: Float,
    val down: Float,
    /** 여닫는 표시를 뺀 TeX */
    val tex: String,
)

/** 멈춤 문제의 글 한 덩이. 수식은 [text]에서 글자 하나로 셈 */
internal class QuizText(
    val text: String,
    val formulas: Map<Char, Formula> = emptyMap(),
) {
    /** 화면 낭독이 읽을 글 */
    val spoken get() = runs(text).joinToString("") { formulas[it[0]]?.tex ?: it }

    /** [line]을 글과 수식으로 나눔 */
    fun runs(line: String): List<String> {
        if (formulas.isEmpty()) return listOf(line).filter { it.isNotEmpty() }
        val runs = mutableListOf<String>()
        var from = 0
        line.forEachIndexed { i, c ->
            if (c !in formulas) return@forEachIndexed
            if (i > from) runs += line.substring(from, i)
            runs += c.toString()
            from = i + 1
        }
        if (from < line.length) runs += line.substring(from)
        return runs
    }
}

/** 수식이 있을 수 있는 글인지. 여는 표시가 하나도 없으면 수식 화면을 열지 않음 */
internal fun mayHaveFormula(text: String) = OPENINGS.any { it in text }

private val OPENINGS = listOf("$", "\\(", "\\[")

/** 수식 화면(quiz.js)의 `read`가 돌려준 글마다의 조각. 조각은 글이거나 수식임 */
internal fun quizTextsIn(said: String): List<QuizText> {
    val texts = JSONArray(said)
    var index = 0
    return List(texts.length()) { i ->
        val pieces = texts.getJSONArray(i).let { all -> List(all.length(), all::get) }
        val written = pieces.filterIsInstance<String>().joinToString("")
        // 글에 쓰인 글자는 수식을 대신할 수 없음
        val marks = ('\uE000'..'\uF8FF').asSequence().filter { it !in written }.iterator()
        val formulas = mutableMapOf<Char, Formula>()
        val text =
            pieces.joinToString("") { piece ->
                if (piece is String) return@joinToString piece
                val size = piece as JSONArray
                val mark = marks.next()
                val em = { at: Int -> size.getDouble(at).toFloat() }
                formulas[mark] = Formula(index++, em(0), em(1), em(2), size.getString(3))
                mark.toString()
            }
        QuizText(text, formulas)
    }
}

/**
 * 낱말 사이에서 줄을 바꾸고, 한 줄([most])보다 긴 낱말은 글자 사이에서 바꿈.
 * [fitting]은 글의 앞에서부터 한 줄에 들어가는 글자 수
 */
internal fun wrapped(
    text: String,
    most: Float,
    measure: (String) -> Float,
    fitting: (String) -> Int,
): List<String> {
    val lines = mutableListOf<String>()
    var line = ""
    for (word in text.split(' ')) {
        val longer = if (line.isEmpty()) word else "$line $word"
        if (measure(longer) <= most) {
            line = longer
            continue
        }
        if (line.isNotEmpty()) lines += line
        line = word
        while (measure(line) > most) {
            val count = fitting(line).coerceAtLeast(1)
            lines += line.take(count)
            line = line.drop(count)
        }
    }
    return lines + line
}
