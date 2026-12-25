package kr.hossam.lecturestudio.android.engine.pdf

import com.artifex.mupdf.fitz.PDFAnnotation
import com.artifex.mupdf.fitz.PDFDocument
import com.artifex.mupdf.fitz.PDFPage
import com.artifex.mupdf.fitz.PDFWidget
import kr.hossam.lecturestudio.android.engine.api.FieldKind
import kr.hossam.lecturestudio.android.engine.api.FormField

internal fun PDFPage.formFields(): List<FormField> = widgets.lend { it.mapNotNull(::formField) }

/** 양식 칸 [ref]를 [change]로 바꾸고, 함께 바뀐 칸(같은 이름의 라디오 등)까지 다시 그림 */
internal fun PDFPage.fillField(
    pdf: PDFDocument,
    ref: Int,
    change: (PDFWidget) -> Unit,
) = widgets.lend { widgets ->
    change(widgets.first { it.ref == ref && !it.isReadOnly })
    update()
    widgets.forEach { KoreanFont.addWidths(pdf, it) }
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
        value = widget.value.orEmpty(),
        options = if (widget.isChoice) widget.options.orEmpty().toList() else emptyList(),
        multiline = isText && widget.isMultiline,
        password = isText && widget.isPassword,
        maxLength = if (isText) widget.maxLen else 0,
        textSize = if (isText) widget.defaultAppearance.size else 0f,
    )
}

/** 쪽에서 받은 주석이나 양식 칸을 빌려 주고 다 쓰면 놓음 */
internal inline fun <T : PDFAnnotation, R> Array<T>?.lend(block: (List<T>) -> R): R {
    val items = this?.asList().orEmpty()
    try {
        return block(items)
    } finally {
        items.forEach(PDFAnnotation::destroy)
    }
}
