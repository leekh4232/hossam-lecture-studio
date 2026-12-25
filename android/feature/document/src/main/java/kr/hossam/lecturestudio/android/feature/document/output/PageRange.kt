package kr.hossam.lecturestudio.android.feature.document.output

private val SEPARATORS = Regex("[\\s,]+")
private val DASH = Regex("\\s*[-~]\\s*")
private val PART = Regex("(\\d{1,9})(?:-(\\d{1,9}))?")

/** 「1-3, 5」나 「2~4」를 0부터 세는 쪽 번호로 바꿈(원본 `pageRange`). 쪽마다 한 번씩 차례대로. 읽을 수 없거나 없는 쪽이 있으면 null */
internal fun pageRange(
    text: String,
    count: Int,
): List<Int>? {
    val pages = sortedSetOf<Int>()
    for (part in text.trim().replace(DASH, "-").split(SEPARATORS)) {
        if (part.isEmpty()) continue
        val (first, last) = PART.matchEntire(part)?.destructured ?: return null
        val from = first.toInt()
        val to = last.ifEmpty { first }.toInt()
        if (from !in 1..to || to > count) return null
        pages += from - 1..<to
    }
    return pages.toList()
}
