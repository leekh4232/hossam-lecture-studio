package kr.hossam.lecturestudio.android.engine.pdf

import com.artifex.mupdf.fitz.Document
import com.artifex.mupdf.fitz.PDFDocument
import com.artifex.mupdf.fitz.PDFGraftMap
import com.artifex.mupdf.fitz.PDFObject
import com.artifex.mupdf.fitz.Rect
import kr.hossam.lecturestudio.android.engine.api.InsertCheck
import kr.hossam.lecturestudio.android.engine.api.PageCommand
import kr.hossam.lecturestudio.android.engine.api.Permission
import java.io.File

// 쪽 바꾸기(ARCHITECTURE 「쪽 정리」). 원본 `engine.ts`의 `assemble`·`insert`·`dropDeadDests`를 옮김. 모두 엔진 스레드에서만 부름

/** 쪽을 바꾼 저널 단계의 이름은 이것으로 시작함 */
private const val PAGE_STEP = "pages "

internal fun isPageStep(name: String?) = name?.startsWith(PAGE_STEP) == true

/** 실행 취소하지 않은 쪽 바꾸기가 있는지 */
internal fun PDFDocument.hasPageSteps() = (0 until undoRedoPosition()).any { isPageStep(undoRedoStep(it)) }

/** 있던 글이나 판서를 없애거나 바꾼 저널 단계의 이름은 이것으로 시작함 */
internal const val CUT_STEP = "cut "

/** 실행 취소하지 않은, 있던 것을 없애거나 바꾼 단계가 있는지 */
internal fun PDFDocument.hasCutSteps() = (0 until undoRedoPosition()).any { undoRedoStep(it).startsWith(CUT_STEP) }

/** [command]를 저널 한 단계로 함 */
internal fun PDFDocument.changePages(command: PageCommand) =
    when (command) {
        is PageCommand.Blank -> pageStep("blank") { addBlank(command.at) }
        is PageCommand.Note ->
            withNotePdf(command.page) { note ->
                pageStep("note") {
                    graftPage(command.at, note, 0)
                    findPage(command.at).markNote()
                }
            }
        is PageCommand.Delete -> {
            // 단계를 시작하면 다시 실행할 단계가 버려지므로 그 전에 막음
            require(command.pages.size < countPages()) { "a document keeps at least one page" }
            pageStep("delete") {
                unlink(command.pages.toSet())
                command.pages.asReversed().forEach { deletePage(it) }
            }
        }
        is PageCommand.Rotate -> pageStep("rotate") { command.pages.forEach { rotate(findPage(it)) } }
        is PageCommand.Move -> pageStep("move") { move(command) }
        is PageCommand.Insert -> insert(command)
    }

private inline fun PDFDocument.pageStep(
    name: String,
    change: () -> Unit,
) {
    beginOperation(PAGE_STEP + name)
    try {
        change()
    } catch (e: RuntimeException) {
        abandonOperation()
        // 실행 취소와 달리 되돌리기만 하고 담아 둔 쪽 지도는 버리지 않으므로 새로 만들게 함
        setPageTreeCache(false)
        setPageTreeCache(true)
        throw e
    }
    endOperation()
}

private fun PDFDocument.addBlank(at: Int) {
    val size = loadPage((at - 1).coerceAtLeast(0)).fitzUse { it.bounds }
    val width = size.x1 - size.x0
    val height = size.y1 - size.y0
    // 노트 쪽처럼 흰 종이를 깖
    insertPage(at, addPage(Rect(0f, 0f, width, height), 0, newDictionary(), "1 g 0 0 $width $height re f"))
}

/** 시계 방향으로 돌아간 만큼. 90도가 1 */
internal fun PDFObject.turns() = Math.floorMod(getInheritable("Rotate").asInteger() / 90, 4)

private fun rotate(page: PDFObject) {
    page.put("Rotate", (page.turns() + 1) % 4 * 90)
}

/** `rearrangePages`는 양식 목록과 쪽 라벨을 버리므로 쓰지 않고, 빼냈다가 다시 넣음 */
private fun PDFDocument.move(command: PageCommand.Move) {
    val moving = command.pages.map { findPage(it) }
    // 옮기면 쪽 나무의 부모가 바뀔 수 있어 부모에게서 물려받던 값을 쪽에 적어 둠
    for (page in moving) {
        for (key in INHERITED) {
            val value = page.getInheritable(key)
            if (page.get(key).isNull && !value.isNull) page.put(key, value)
        }
    }
    command.pages.asReversed().forEach { deletePage(it) }
    moving.forEachIndexed { k, page -> insertPage(command.landing + k, page) }
}

/**
 * [pages]로 가는 목차와 남는 쪽의 링크가 아무 데도 가지 않게 함. 쪽을 지우기 전에 부름.
 * 그대로 두면 MuPDF가 사라진 목적지를 첫 쪽으로 봄
 */
private fun PDFDocument.unlink(pages: Set<Int>) {
    val gone = pages.mapTo(HashSet()) { findPage(it).asIndirect() }

    fun strip(item: PDFObject) {
        if (pageOf(item) !in gone) return
        item.delete("Dest")
        item.delete("A")
    }

    walk(trailer.get("Root").get("Outlines").get("First")) { item ->
        strip(item)
        listOf(item.get("Next"), item.get("First"))
    }
    for (page in 0 until countPages()) {
        if (page in pages) continue
        findPage(page)
            .get("Annots")
            .items()
            .filter { it.get("Subtype").asName() == "Link" }
            .forEach(::strip)
    }
}

/** 목차 줄이나 링크 [item]이 가는 쪽의 객체 번호. 문서 안의 쪽으로 가지 않으면 null */
private fun PDFDocument.pageOf(item: PDFObject): Int? {
    val action = item.get("A")
    val dest = if (action.get("S").asName() == "GoTo") action.get("D") else item.get("Dest")
    val found =
        try {
            if (dest.isName || dest.isString) lookupDest(dest) else dest
        } catch (_: RuntimeException) {
            // 깨진 이름 나무. 갈 곳을 모르는 것으로 봄
            null
        }
    return found?.let { placeIn(it).get(0).asIndirect() }?.takeIf { it != 0 }
}

/** `rearrangePages`는 양식 칸과 빠진 쪽으로 가는 링크를 지움. [pages]만 남길 때 그런 것이 있는지 */
internal fun PDFDocument.extractLeavesOut(pages: List<Int>): Boolean {
    val kept = pages.mapTo(HashSet()) { findPage(it).asIndirect() }
    return pages.any { page ->
        findPage(page).get("Annots").items().any { annot ->
            when (annot.get("Subtype").asName()) {
                "Widget" -> true
                "Link" -> pageOf(annot)?.let { it !in kept } == true
                else -> false
            }
        }
    }
}

/**
 * 문서에 없는 쪽을 가리키는 이름 붙은 목적지를 지움. 남아 있으면 지운 쪽의 내용이 `garbage`로 저장해도 파일에 남음.
 * 저장하고 버릴 문서에만 함
 */
internal fun PDFDocument.dropDeadDests() =
    pageStep("clean") {
        val pages = (0 until countPages()).mapTo(HashSet()) { findPage(it).asIndirect() }

        fun isDead(dest: PDFObject): Boolean {
            val page = placeIn(dest).get(0)
            return page.isIndirect && page.asIndirect() !in pages
        }
        // PDF 1.1의 목적지 사전
        val root = trailer.get("Root")
        val dests = root.get("Dests")
        dests.names().filter { isDead(dests.get(it)) }.forEach(dests::delete)
        // PDF 1.2의 이름 나무
        walk(root.get("Names").get("Dests")) { node ->
            val pairs = node.get("Names").items().chunked(2)
            val kept = pairs.filter { it.size == 2 && !isDead(it[1]) }
            if (kept.size < pairs.size) node.put("Names", newArray().also { kept.flatten().forEach(it::append) })
            node.get("Kids").items()
        }
    }

/** 목적지의 배열. 사전에 싸여 있으면 꺼냄 */
private fun placeIn(dest: PDFObject): PDFObject = if (dest.isDictionary) dest.get("D") else dest

/** [first]부터 [visit]가 돌려준 사전으로 이어 감. 깨진 파일은 돌고 돌 수 있어 한 번씩만 봄 */
internal fun walk(
    first: PDFObject,
    visit: (PDFObject) -> List<PDFObject>,
) {
    val seen = HashSet<Int>()
    val left = ArrayDeque(listOf(first))
    while (left.isNotEmpty()) {
        val item = left.removeLast()
        if (!item.isDictionary || (item.isIndirect && !seen.add(item.asIndirect()))) continue
        left += visit(item)
    }
}

internal fun PDFObject.items(): List<PDFObject> = if (isArray) List(size()) { get(it) } else emptyList()

/**
 * 배열 끝에 [item]을 넣음. MuPDF 1.28.5 자바의 `push(PDFObject)`와 `addObject`는 넘긴 객체의 참조를 한 번 더 놓아,
 * 저장할 때 깨진 값이 적히므로 쓰지 않음
 */
internal fun PDFObject.append(item: PDFObject) = put(size(), item)

/** 사전의 이름들 */
internal fun PDFObject.names(): List<String> = if (isDictionary) toList().map { it.asName() } else emptyList()

private fun PDFDocument.insert(command: PageCommand.Insert) {
    val source = Document.openDocument(command.path) as PDFDocument
    try {
        source.unlock(command.password)
        val count = source.countPages()
        pageStep("insert") {
            // 쪽들이 함께 쓰는 글꼴 같은 것을 한 번만 옮김
            val map = newPDFGraftMap()
            try {
                for (page in 0 until count) {
                    map.graftPage(command.at + page, source, page)
                    val from = source.findPage(page)
                    val to = findPage(command.at + page)
                    if (from.isNote()) to.markNote()
                    copyAnnots(map, from, to)
                }
            } finally {
                map.destroy()
            }
        }
    } finally {
        source.destroy()
    }
}

/**
 * `graftPage`가 옮기지 않는 판서, 메모와 웹 링크를 [from] 쪽에서 [to] 쪽으로 옮김. 양식 칸은 문서의 양식 목록이,
 * 문서 안 링크는 가리키는 쪽이 따로 있어야 하므로 옮기지 않음
 */
private fun PDFDocument.copyAnnots(
    map: PDFGraftMap,
    from: PDFObject,
    to: PDFObject,
) {
    val annots = from.get("Annots").items().filter(::canCopy)
    if (annots.isEmpty()) return
    val copies = newArray()
    for (annot in annots) {
        val isLink = annot.get("Subtype").asName() == "Link"
        val copy = newDictionary()
        for (key in annot.names()) {
            if (key !in LEFT_OUT || (isLink && key == "A")) copy.put(key, map.graftObject(annot.get(key)))
        }
        copy.put("P", to)
        val added = createObject()
        added.writeObject(copy)
        copies.append(added)
    }
    to.put("Annots", copies)
}

private fun canCopy(annot: PDFObject): Boolean =
    when (annot.get("Subtype").asName()) {
        "Widget", "Popup" -> false
        "Link" -> annot.get("A").get("S").asName() == "URI"
        else -> annot.isDictionary
    }

/** [canCopy]로 빠지는 양식 칸이나 문서 안 링크가 있는지. 메모 창은 글이 메모에 있으므로 치지 않음 */
private fun PDFDocument.insertLeavesOut(): Boolean =
    (0 until countPages()).any { page ->
        findPage(page).get("Annots").items().any { it.isDictionary && it.get("Subtype").asName() != "Popup" && !canCopy(it) }
    }

internal fun checkInsertPdf(
    source: File,
    password: String?,
): InsertCheck {
    val document = Document.openDocument(source.path)
    try {
        val pdf = document as? PDFDocument ?: return InsertCheck.Broken
        val locked = pdf.needsPassword()
        return when {
            !pdf.unlock(password) -> InsertCheck.NeedsPassword
            pdf.countPages() == 0 -> InsertCheck.Broken
            !pdf.readAccess().allows(Permission.COPY) -> InsertCheck.NeedsOwner
            else -> InsertCheck.Ready(locked, pdf.insertLeavesOut())
        }
    } finally {
        document.destroy()
    }
}

/** 쪽이 쪽 나무의 부모에게서 물려받을 수 있는 값 */
private val INHERITED = listOf("Resources", "MediaBox", "CropBox", "Rotate")

/** 다른 쪽이나 주석을 가리켜, 옮기면 그 문서가 통째로 딸려 오는 값 */
private val LEFT_OUT = setOf("P", "Parent", "Popup", "IRT", "A", "AA", "Dest", "StructParent")
