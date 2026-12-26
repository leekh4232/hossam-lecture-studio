package kr.hossam.lecturestudio.android.engine.pdf

import com.artifex.mupdf.fitz.PDFAnnotation
import com.artifex.mupdf.fitz.PDFDocument
import com.artifex.mupdf.fitz.PDFObject
import com.artifex.mupdf.fitz.PDFPage
import com.artifex.mupdf.fitz.PDFWidget
import kr.hossam.lecturestudio.android.engine.api.FieldKind
import kr.hossam.lecturestudio.android.engine.api.FormField

internal fun PDFPage.formFields(): List<FormField> = widgets.lend { it.mapNotNull(::formField) }

internal fun PDFPage.withField(
    ref: Int,
    block: (PDFWidget) -> Unit,
) = widgets.lend { widgets -> block(widgets.first { it.ref == ref && !it.isReadOnly }) }

/** 값이 바뀐 칸(같은 이름의 라디오 등)을 다시 그림 */
internal fun PDFPage.updateFields(pdf: PDFDocument) {
    update()
    widgets.lend { widgets -> widgets.forEach { KoreanFont.addWidths(pdf, it) } }
}

/** [page]의 칸 [ref]와 이름이 같아 값이 함께 바뀌는 칸이 있는 다른 쪽들 */
internal fun PDFDocument.pagesSharing(
    page: Int,
    ref: Int,
): List<Int> {
    val shared = HashSet<Int>()
    walk(fieldHead(page, ref)) { item ->
        shared += item.asIndirect()
        // 이름이 따로 있으면 다른 양식 칸
        item.get("Kids").items().filter { it.get("T").isNull }
    }
    // 묶이지 않은 칸
    if (shared.size == 1) return emptyList()
    return (0 until countPages()).filter { other ->
        other != page && findPage(other).get("Annots").items().any { it.asIndirect() in shared }
    }
}

/** [page]의 칸 [ref]에 채웠거나 고른 것이 있는지 */
internal fun PDFDocument.isFilled(
    page: Int,
    ref: Int,
): Boolean {
    val head = fieldHead(page, ref)
    val value = head.get("V")
    return when {
        !head.get("RV").isNull -> true
        value.isName -> value.asName() != "Off"
        value.isString -> value.asString().isNotEmpty()
        else -> !value.isNull
    }
}

private fun PDFDocument.fieldHead(
    page: Int,
    ref: Int,
) = findPage(page)
    .get("Annots")
    .items()
    .first { it.asIndirect() == ref }
    .fieldHead()

/** 이름과 값이 적히는 객체. 이름이 같은 칸이 여럿이면 그 묶음의 머리(MuPDF의 `find_head_of_field_group`) */
private fun PDFObject.fieldHead(): PDFObject {
    var head = this
    // 깨진 파일은 돌고 돌 수 있음
    repeat(DEEPEST) { if (head.get("T").isNull && head.get("Parent").isDictionary) head = head.get("Parent") }
    return head
}

/** 칸 [widget]에 글을 넣거나 고름 */
internal fun PDFDocument.enter(
    widget: PDFWidget,
    value: String,
) {
    val head = widget.`object`.fieldHead()
    if (widget.isChoice) {
        // MuPDF는 `/V`와 같은 글을 넣으면 이름이 같은 다른 칸을 다시 그리지 않음. `/V`는 내보내기 값이라 다른 항목의 보이는 글과 같을 수 있음
        head.delete("V")
        widget.setChoiceValue(value)
    } else {
        // 서식 있는 글이 남으면 MuPDF가 그것을 그림
        walk(head) { item ->
            item.delete("RV")
            item.get("Kids").items()
        }
        widget.setTextValue(value)
    }
}

/**
 * 쪽을 열 때마다 칸을 새로 그리라고 적힌 양식(`/NeedAppearances`)이면 모든 칸의 외형을 만들고 그 표시를 지움. MuPDF는 쪽마다
 * `/V`를 그대로 그려 고르기 칸에 내보내기 값을 보이고, 만든 프로그램이 그려 둔 단추를 지움. 바꾼 것은 다음에 저장할 때 함께 적힘
 */
internal fun PDFDocument.drawFields() {
    val form = trailer.get("Root").get("AcroForm")
    if (!form.get("NeedAppearances").asBoolean()) return
    // 쪽을 읽기 전에 지워야 MuPDF가 임시 그림을 만들지 않음
    form.delete("NeedAppearances")
    for (page in 0 until countPages()) {
        if (findPage(page).get("Annots").items().none { it.get("Subtype").asName() == "Widget" }) continue
        loadPage(page).fitzUse { (it as PDFPage).drawFields(this) }
    }
}

private fun PDFPage.drawFields(pdf: PDFDocument) {
    widgets.lend { widgets ->
        // 내보내기 값 대신 보이는 글로 그리고 되돌림
        val coded = widgets.filter { it.isChoice && it.shownValue() != it.value }.distinctBy { it.`object`.fieldHead().asIndirect() }
        val kept = coded.map { it.`object`.fieldHead() to it.`object`.fieldHead().get("V") }
        coded.forEach { it.setChoiceValue(it.shownValue()) }
        widgets.filter { it.needsLook }.forEach(PDFWidget::requestResynthesis)
        updateFields(pdf)
        kept.forEach { (head, value) -> head.put("V", value) }
    }
}

/** 값에서 외형을 만드는 칸이거나, 외형이 없는 단추. 만든 프로그램이 그려 둔 단추는 그대로 둠 */
private val PDFWidget.needsLook
    get() =
        when (fieldType) {
            PDFWidget.TYPE_TEXT, PDFWidget.TYPE_COMBOBOX, PDFWidget.TYPE_LISTBOX -> true
            PDFWidget.TYPE_SIGNATURE -> false
            else -> `object`.get("AP").get("N").isNull
        }

/** 고르기 칸의 [내보내기 값, 보이는 글]. 하나만 적힌 항목은 둘이 같으므로 뺌 */
private val PDFWidget.exports: List<Pair<PDFObject, String>>
    get() =
        `object`
            .getInheritable("Opt")
            .items()
            .filter { it.isArray && it.size() == 2 }
            .map { it.get(0) to it.get(1).asString() }

/**
 * 고르기 칸에 보이는 글을 넣은 뒤 `/V`를 그 내보내기 값으로 바꿈. MuPDF는 `/V`에 적힌 것을 그대로 그리므로 보이는 글로
 * 그린 다음에 부름
 */
internal fun PDFWidget.keepExportValue() {
    if (!isChoice) return
    val export = exports.firstOrNull { (_, shown) -> shown == value }?.first ?: return
    `object`.fieldHead().put("V", export)
}

/** 채울 수 없는 칸(누름 단추, 전자 서명, 읽기 전용, 숨김)이면 null */
private fun formField(widget: PDFWidget): FormField? {
    val kind =
        when (widget.fieldType) {
            PDFWidget.TYPE_TEXT -> FieldKind.TEXT
            PDFWidget.TYPE_CHECKBOX -> FieldKind.CHECK
            PDFWidget.TYPE_RADIOBUTTON -> FieldKind.RADIO
            PDFWidget.TYPE_COMBOBOX -> FieldKind.COMBO
            PDFWidget.TYPE_LISTBOX -> FieldKind.LIST
            else -> return null
        }
    if (widget.ref <= 0 || widget.isReadOnly || widget.flags and UNSEEN != 0) return null
    val isText = kind == FieldKind.TEXT
    return FormField(
        ref = widget.ref,
        kind = kind,
        rect = widget.bounds.toFloatRect(),
        label = widget.label.orEmpty(),
        value = widget.shownValue(),
        options = if (widget.isChoice) widget.options.orEmpty().toList() else emptyList(),
        multiline = isText && widget.isMultiline,
        password = isText && widget.isPassword,
        maxLength = if (isText) widget.maxLen else 0,
        textSize = if (isText) widget.defaultAppearance.size else 0f,
    )
}

/** 칸에 보이는 글. 고르기 칸의 `/V`에는 내보내기 값이 적힘 */
private fun PDFWidget.shownValue(): String {
    val value = value.orEmpty()
    if (!isChoice) return value
    return exports.firstOrNull { (export, _) -> export.asString() == value }?.second ?: value
}

/** 양식 칸이 묶이는 깊이의 상한 */
private const val DEEPEST = 32

/** 쪽에서 받은 주석이나 양식 칸을 빌려 주고 다 쓰면 놓음 */
internal inline fun <T : PDFAnnotation, R> Array<T>?.lend(block: (List<T>) -> R): R {
    val items = this?.asList().orEmpty()
    try {
        return block(items)
    } finally {
        items.forEach(PDFAnnotation::destroy)
    }
}
