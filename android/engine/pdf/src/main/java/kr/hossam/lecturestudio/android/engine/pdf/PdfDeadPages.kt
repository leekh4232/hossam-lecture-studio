package kr.hossam.lecturestudio.android.engine.pdf

import com.artifex.mupdf.fitz.PDFDocument
import com.artifex.mupdf.fitz.PDFObject

// 지운 쪽의 내용이 저장한 파일에 남지 않게 함. `garbage`는 문서의 뿌리에서 닿는 것을 모두 남기는데, 이름 붙은 목적지,
// 처음 열 자리, 양식 목록, 태그가 지운 쪽을 가리킴. 실행 취소로 되살릴 수 없게 되므로 저장하고 버릴 문서에만 함.
// 모두 엔진 스레드에서만 부름

/** [pages]만 남김 */
internal fun PDFDocument.keepPages(pages: List<Int>) {
    rearrangePages(pages.toIntArray())
    dropDeadPages()
}

/** 쪽 목록에 없는 쪽을 가리키는 것을 지우고 그 쪽의 내용을 비움 */
internal fun PDFDocument.dropDeadPages() =
    pageStep("clean") {
        val pages = (0 until countPages()).map { findPage(it) }
        val live = pages.ids()
        val dead = pagesOutside(live)
        val deadAnnots = dead.annots().associateBy { it.asIndirect() } - pages.annots().ids() - 0
        val root = trailer.get("Root")
        dropDests(root, live)
        dropFields(root.get("AcroForm"), deadAnnots.keys)
        dropTags(root, dead.ids(), deadAnnots.keys)
        deadAnnots.values.forEach { it.clearAnnot() }
        dead.forEach { it.keepKeys("Type") }
    }

/** 쪽 목록 [live]에 없는 쪽 */
private fun PDFDocument.pagesOutside(live: Set<Int>): List<PDFObject> {
    val found = ArrayList<PDFObject>()
    for (number in 1 until countObjects()) {
        if (number in live) continue
        val item = newIndirect(number, 0)
        if (item.isDictionary && item.get("Type").asName() == "Page") found.add(item) else item.destroy()
    }
    return found
}

private fun List<PDFObject>.annots() = flatMap { it.get("Annots").items() }

/** 객체 번호들. 다른 객체 안에 바로 적힌 것은 번호가 없음 */
private fun List<PDFObject>.ids(): Set<Int> = mapTo(HashSet()) { it.asIndirect() } - 0

/** 주석의 내용을 비움 */
internal fun PDFObject.clearAnnot() = keepKeys("Type", "Subtype", "Rect")

private fun PDFObject.keepKeys(vararg kept: String) = (names() - kept.toSet()).forEach { delete(it) }

private fun PDFDocument.arrayOf(items: List<PDFObject>) = newArray().also { items.forEach(it::append) }

private fun PDFDocument.dropDests(
    root: PDFObject,
    live: Set<Int>,
) {
    fun isDead(dest: PDFObject): Boolean {
        val page = placeIn(dest).get(0)
        return page.isIndirect && page.asIndirect() !in live
    }
    // 목적지 배열이거나 동작 사전
    if (isDead(root.get("OpenAction"))) root.delete("OpenAction")
    // PDF 1.1의 목적지 사전
    val dests = root.get("Dests")
    dests.names().filter { isDead(dests.get(it)) }.forEach(dests::delete)
    // PDF 1.2의 이름 나무
    walk(root.get("Names").get("Dests")) { node ->
        val pairs = node.get("Names").items().chunked(2)
        val kept = pairs.filter { it.size == 2 && !isDead(it[1]) }
        if (kept.size < pairs.size) node.put("Names", arrayOf(kept.flatten()))
        node.get("Kids").items()
    }
}

/** 지운 쪽에만 있던 양식 칸을 [form]에서 뺌. 남은 쪽에도 있는 칸은 값을 그대로 둠 */
private fun PDFDocument.dropFields(
    form: PDFObject,
    deadAnnots: Set<Int>,
) {
    val gone = deadAnnots.toHashSet()

    /** 빠진 것이 있는지 */
    fun strip(
        item: PDFObject,
        key: String,
    ): Boolean {
        val all = item.get(key).items()
        val kept = all.filter { it.asIndirect() !in gone }
        if (kept.size < all.size) item.put(key, arrayOf(kept))
        return kept.size < all.size
    }

    val fields = ArrayList<PDFObject>()
    form.get("Fields").items().forEach { top ->
        walk(top) { field -> field.get("Kids").items().also { fields.add(field) } }
    }
    // 부모가 늘 앞에 있으므로 거꾸로 보면 자식부터 봄
    for (field in fields.asReversed()) {
        if (strip(field, "Kids") && field.get("Kids").size() == 0) {
            gone += field.asIndirect()
            field.keepKeys("FT")
        }
    }
    strip(form, "CO")
    // XFA에는 모든 칸의 값이 따로 적혀 있음
    if (strip(form, "Fields")) form.delete("XFA")
}

/** 태그 나무에서 지운 쪽 [dead]의 것을 뺌. 태그에는 그림을 설명하는 글이나 본문을 대신하는 글도 적혀 있음 */
private fun PDFDocument.dropTags(
    root: PDFObject,
    dead: Set<Int>,
    deadAnnots: Set<Int>,
) {
    val tree = root.get("StructTreeRoot")
    val tags = ArrayList<PDFObject>()
    walk(tree) { tag -> tag.kids().filterNot { it.isContent() }.also { tags.add(tag) } }
    val live = HashSet<Int>()
    val gone = HashSet<Int>()

    fun isDead(
        kid: PDFObject,
        tag: PDFObject,
    ): Boolean {
        val page = if (kid.isDictionary) kid.get("Pg").takeUnless { it.isNull } else null
        return kid.asIndirect() in gone ||
            kid.get("Obj").asIndirect() in deadAnnots ||
            (kid.isContent() && (page ?: tag.get("Pg")).asIndirect() in dead)
    }
    for (tag in tags.asReversed()) {
        val kids = tag.kids()
        val kept = kids.filterNot { isDead(it, tag) }
        val lost = kept.size < kids.size
        if (kept.any { !it.isIndirect || it.isContent() || it.asIndirect() in live }) {
            live += tag.asIndirect()
            if (lost) {
                WORDS.forEach(tag::delete)
                tag.put("K", arrayOf(kept))
            }
        } else if (lost || tag.get("Pg").asIndirect() in dead) {
            if (tag.isIndirect) gone += tag.asIndirect()
            tag.keepKeys("Type", "S")
        }
    }
    if (tree.asIndirect() in gone) root.delete("StructTreeRoot")
}

private fun PDFObject.kids(): List<PDFObject> = get("K").let { if (it.isArray) it.items() else listOf(it).filterNot(PDFObject::isNull) }

/** 다른 태그가 아니라 쪽 내용이나 주석을 가리키는지 */
private fun PDFObject.isContent() = isNumber || get("Type").asName() in CONTENT_KINDS

private val CONTENT_KINDS = setOf("MCR", "OBJR")

/** 태그에 적힌 글. 태그가 여러 쪽에 걸치면 어느 쪽의 글인지 알 수 없음 */
private val WORDS = listOf("ActualText", "Alt", "E", "T")
