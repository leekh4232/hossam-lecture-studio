package kr.hossam.lecturestudio.android.engine.pdf

import com.artifex.mupdf.fitz.Document
import com.artifex.mupdf.fitz.Outline
import kr.hossam.lecturestudio.android.engine.api.OutlineItem

/** 문서의 목차를 위에서부터 펼침. 엔진 스레드에서 부름 */
internal fun Document.outlineItems(): List<OutlineItem> {
    val items = mutableListOf<OutlineItem>()

    fun add(
        entries: Array<Outline>?,
        depth: Int,
    ) {
        for (entry in entries.orEmpty()) {
            items += itemOf(entry, depth)
            add(entry.down, depth + 1)
        }
    }
    add(loadOutline(), 0)
    return items
}

private fun Document.itemOf(
    entry: Outline,
    depth: Int,
): OutlineItem {
    val title = entry.title.orEmpty().trim()
    val place = entry.uri?.let { placeOf(it) } ?: return OutlineItem(title, depth, page = null)
    return OutlineItem(title, depth, place.page, place.y)
}
