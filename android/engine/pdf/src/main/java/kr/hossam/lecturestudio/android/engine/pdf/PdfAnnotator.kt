package kr.hossam.lecturestudio.android.engine.pdf

import com.artifex.mupdf.fitz.PDFAnnotation
import com.artifex.mupdf.fitz.PDFDocument
import com.artifex.mupdf.fitz.PDFPage
import com.artifex.mupdf.fitz.PDFWidget
import com.artifex.mupdf.fitz.Point
import com.artifex.mupdf.fitz.Quad
import com.artifex.mupdf.fitz.Rect
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kr.hossam.lecturestudio.android.core.model.AppError
import kr.hossam.lecturestudio.android.core.model.FloatRect
import kr.hossam.lecturestudio.android.core.model.InkMath
import kr.hossam.lecturestudio.android.core.model.InkPresets
import kr.hossam.lecturestudio.android.core.model.InkStyle
import kr.hossam.lecturestudio.android.core.model.MarkLine
import kr.hossam.lecturestudio.android.core.model.MarkMath
import kr.hossam.lecturestudio.android.core.model.Outcome
import kr.hossam.lecturestudio.android.core.model.Pt
import kr.hossam.lecturestudio.android.core.model.ShapeKind
import kr.hossam.lecturestudio.android.core.model.center
import kr.hossam.lecturestudio.android.engine.api.Access
import kr.hossam.lecturestudio.android.engine.api.AnnotCommand
import kr.hossam.lecturestudio.android.engine.api.AnnotKind
import kr.hossam.lecturestudio.android.engine.api.Annotator
import kr.hossam.lecturestudio.android.engine.api.EditHistory
import kr.hossam.lecturestudio.android.engine.api.Edited
import kr.hossam.lecturestudio.android.engine.api.FormField
import kr.hossam.lecturestudio.android.engine.api.MarkKind
import kr.hossam.lecturestudio.android.engine.api.PageAnnot
import kr.hossam.lecturestudio.android.engine.api.Permission
import kr.hossam.lecturestudio.android.engine.api.PictureInfo
import java.util.Date
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * MuPDF 저널 위에서 주석을 바꿈(원본 `engine.ts`의 `change`·`undo`를 옮김). 엔진 스레드에서 만들어야 함.
 * [onEdited]는 바꾼 뒤 엔진 스레드에서 부름
 */
internal class PdfAnnotator(
    private val pdf: PDFDocument,
    private val access: () -> Access,
    private val isClosed: () -> Boolean,
    private val onEdited: (Edited) -> Unit,
) : Annotator {
    init {
        // 이 뒤의 모든 바꿈이 실행 취소 단계가 됨. 연산 밖에서 바꾸면 MuPDF가 예외를 던짐
        pdf.enableJournal()
    }

    override val canAnnotate get() = access().allows(Permission.ANNOTATE)
    override val canFill get() = access().allows(Permission.FORM)

    private val mutableHistory = MutableStateFlow(EditHistory())
    override val history = mutableHistory.asStateFlow()

    override suspend fun annots(page: Int): List<PageAnnot> =
        read(page) { it.annotations.lend { annots -> annots.mapNotNull(it::pageAnnot) } }

    override suspend fun fields(page: Int): List<FormField> = read(page, PDFPage::formFields)

    private suspend fun <T> read(
        page: Int,
        block: (PDFPage) -> List<T>,
    ): List<T> =
        withContext(engineDispatcher) {
            if (isClosed()) return@withContext emptyList()
            try {
                onPage(page, block)
            } catch (_: RuntimeException) {
                emptyList()
            }
        }

    override suspend fun run(command: AnnotCommand): Outcome<Edited> =
        withContext(engineDispatcher) {
            try {
                check(!isClosed()) { "document closed" }
                val edited =
                    when (command) {
                        AnnotCommand.Undo -> step(pdf.canUndo(), pdf.undoRedoPosition() - 1, pdf::undo)
                        AnnotCommand.Redo -> step(pdf.canRedo(), pdf.undoRedoPosition(), pdf::redo)
                        is AnnotCommand.AddNote -> edit("note", command.page) { addNote(it, command) }
                        is AnnotCommand.Ink -> edit("ink", command.page) { ink(it, command) }
                        is AnnotCommand.Highlight -> edit("mark", command.page) { highlight(it, command) }
                        is AnnotCommand.Erase -> edit("erase", command.page, cuts = true) { erase(it, command) }
                        is AnnotCommand.ClearInk -> edit("erase", command.page, cuts = true, change = ::clearInk)
                        is AnnotCommand.Mark -> edit("mark", command.page) { mark(it, command) }
                        is AnnotCommand.Write -> edit("text", command.page) { write(it, command) }
                        is AnnotCommand.Contents ->
                            editAnnot("contents", command.page, command.ref, cuts = true) { page, it -> rewrite(page, it, command) }
                        is AnnotCommand.Shape -> edit("shape", command.page) { shape(it, command) }
                        is AnnotCommand.Picture -> edit("picture", command.page) { picture(it, command) }
                        is AnnotCommand.Fill -> fill("field", command.page, command.ref) { pdf.enter(it, command.value) }
                        is AnnotCommand.Toggle -> fill("toggle", command.page, command.ref) { it.toggle() }
                        is AnnotCommand.Move ->
                            editAnnot("move", command.page, command.ref) { page, it -> move(page, it, command.to) }
                        is AnnotCommand.Turn ->
                            editAnnot("turn", command.page, command.ref) { page, it -> turn(page, it, command.degrees) }
                        is AnnotCommand.Color ->
                            editAnnot("color", command.page, command.ref) { page, it -> recolor(page, it, command.color) }
                        is AnnotCommand.Width ->
                            editAnnot("width", command.page, command.ref) { page, it ->
                                it.borderWidth = command.width
                                it.forgetPictures()
                                redraw(page, it)
                            }
                        is AnnotCommand.Delete ->
                            edit("delete", command.page, cuts = true) { page ->
                                page.withAnnot(command.ref, page::remove)
                                null
                            }
                    }
                if (edited.changed) onEdited(edited)
                Outcome.Ok(edited)
            } catch (e: RuntimeException) {
                Outcome.Failed(AppError.Engine(e.message))
            } finally {
                if (!isClosed()) readHistory()
            }
        }

    /** 엔진 스레드에서 부름. 쪽을 바꾼 뒤에도 부름 */
    fun readHistory() {
        mutableHistory.value = EditHistory(pdf.canUndo(), pdf.canRedo())
    }

    /**
     * [change]를 저널 한 단계로 함. 단계 이름은 「동작 쪽」이고 실행 취소 때 다시 그릴 쪽을 여기서 읽음.
     * [spreads]면 다른 쪽도 바꾸는 것이라 쪽을 적지 않고, [cuts]면 있던 것을 없애거나 바꾸는 것이라 [CUT_STEP]을 붙임.
     * [change]는 주석 번호를 돌려줌
     */
    private fun edit(
        name: String,
        page: Int,
        spreads: Boolean = false,
        cuts: Boolean = false,
        change: (PDFPage) -> Int?,
    ): Edited {
        val before = pdf.undoRedoPosition()
        val step = if (cuts) CUT_STEP + name else name
        pdf.beginOperation(if (spreads) step else "$step $page")
        val ref =
            try {
                onPage(page, change)
            } catch (e: RuntimeException) {
                pdf.abandonOperation()
                throw e
            }
        pdf.endOperation()
        // 바뀐 것이 없으면 단계가 생기지 않음
        return Edited(page.takeUnless { spreads }, ref, changed = pdf.undoRedoPosition() != before)
    }

    private fun editAnnot(
        name: String,
        page: Int,
        ref: Int,
        cuts: Boolean = false,
        change: (PDFPage, PDFAnnotation) -> Unit,
    ) = edit(name, page, cuts = cuts) {
        it.withAnnot(ref) { annot -> change(it, annot) }
        ref
    }

    private fun fill(
        name: String,
        page: Int,
        ref: Int,
        change: (PDFWidget) -> Unit,
    ): Edited {
        val others = pdf.pagesSharing(page, ref)
        return edit(name, page, spreads = others.isNotEmpty(), cuts = pdf.isFilled(page, ref)) {
            it.withField(ref, change)
            it.updateFields(pdf)
            others.forEach { other -> onPage(other) { sheet -> sheet.updateFields(pdf) } }
            it.withField(ref, PDFWidget::keepExportValue)
            null
        }
    }

    private fun step(
        possible: Boolean,
        index: Int,
        run: () -> Unit,
    ): Edited {
        if (!possible) return Edited(page = null, changed = false)
        val name = pdf.undoRedoStep(index)
        run()
        return Edited(name?.substringAfterLast(' ')?.toIntOrNull(), repaged = isPageStep(name))
    }

    private fun addNote(
        page: PDFPage,
        command: AnnotCommand.AddNote,
    ): Int =
        page.create(PDFAnnotation.TYPE_TEXT) {
            it.rect = Rect(command.x, command.y, command.x + NOTE_SIZE, command.y + NOTE_SIZE)
            // 아이콘은 쪽과 함께 돌지 않아, 돌린 쪽에서는 `/Rect`의 한 모서리를 축으로 돌아간 자리에 보임
            val seen = it.bounds
            it.rect = it.rect.movedBy(command.x - seen.x0, command.y - seen.y0)
            // 다른 PDF 앱이 메모를 여는 자리
            val popupLeft = command.x + NOTE_SIZE
            it.popup = Rect(popupLeft, command.y, popupLeft + POPUP_WIDTH, command.y + POPUP_HEIGHT)
            it.contents = command.text
            it.color = NOTE_COLOR.toPdfColor()
        }

    private fun mark(
        page: PDFPage,
        command: AnnotCommand.Mark,
    ): Int {
        val type =
            when (command.kind) {
                MarkKind.HIGHLIGHT -> PDFAnnotation.TYPE_HIGHLIGHT
                MarkKind.UNDERLINE -> PDFAnnotation.TYPE_UNDERLINE
                MarkKind.STRIKE_OUT -> PDFAnnotation.TYPE_STRIKE_OUT
            }
        return page.create(type) {
            it.color = command.color.toPdfColor()
            it.quadPoints = command.areas.map { area -> Quad(area.toRect()) }.toTypedArray()
        }
    }

    private fun write(
        page: PDFPage,
        command: AnnotCommand.Write,
    ): Int =
        page.create(PDFAnnotation.TYPE_FREE_TEXT) {
            it.contents = command.text
            it.setDefaultAppearance(TEXT_BOX_FONT, command.size, command.color.toPdfColor())
            val rect = it.fitText(page, command.rect, command.wrap).toRect()
            // 화면보다 넓게 재므로 줄을 바꿀 때 쪽을 넘을 수 있음. 한 줄은 실제로는 넘지 않으므로 누른 자리에 둠
            val over = if (command.wrap) (rect.x1 - page.bounds.x1).coerceIn(0f, maxOf(0f, rect.x0 - page.bounds.x0)) else 0f
            it.rect = rect.movedBy(-over, 0f)
        }

    private fun rewrite(
        page: PDFPage,
        annot: PDFAnnotation,
        command: AnnotCommand.Contents,
    ) {
        annot.contents = command.text
        if (annot.kind == AnnotKind.TEXT_BOX) {
            annot.restyle(size = command.size)
            // 편집 칸은 늘 바로 선 모양이라, 쪽과 함께 돌아가 누운 글 상자의 자리는 아님
            val rect = command.rect?.takeIf { annot.turnsOn(page) == 0 } ?: annot.rect.toFloatRect()
            annot.rect = annot.fitText(page, rect, wrap = true).toRect()
        }
        redraw(page, annot)
    }

    private fun recolor(
        page: PDFPage,
        annot: PDFAnnotation,
        color: Int,
    ) {
        // 글 상자의 `/C`는 글자 색이 아니라 바탕색임
        if (annot.kind == AnnotKind.TEXT_BOX) annot.restyle(color = color.toPdfColor()) else annot.color = color.toPdfColor()
        annot.tintPictures(color)
        redraw(page, annot)
    }

    private fun shape(
        page: PDFPage,
        command: AnnotCommand.Shape,
    ): Int {
        val type =
            when (command.kind) {
                ShapeKind.SQUARE -> PDFAnnotation.TYPE_SQUARE
                ShapeKind.CIRCLE -> PDFAnnotation.TYPE_CIRCLE
                ShapeKind.ARROW -> PDFAnnotation.TYPE_LINE
            }
        return page.create(type) {
            if (command.kind == ShapeKind.ARROW) {
                it.setLine(command.from.toPoint(), command.to.toPoint())
                it.setLineEndingStyles(PDFAnnotation.LINE_ENDING_NONE, PDFAnnotation.LINE_ENDING_OPEN_ARROW)
            } else {
                it.rect = InkMath.bounds(listOf(command.from, command.to)).toRect()
            }
            it.color = command.color.toPdfColor()
            it.borderWidth = InkPresets.SHAPE_WIDTH
        }
    }

    private fun picture(
        page: PDFPage,
        command: AnnotCommand.Picture,
    ): Int {
        val image = pdf.imageFor(command)
        return page.create(PDFAnnotation.TYPE_STAMP) {
            it.icon = PICTURE_NAME
            // 새 도장은 빨강이므로 색을 없앰
            it.color = floatArrayOf()
            val rect = command.rect
            pdf.paint(page, it, PlacedPicture(image, rect.width, rect.height, command.degrees, rect.center))
        }
    }

    private fun ink(
        page: PDFPage,
        command: AnnotCommand.Ink,
    ): Int =
        page.annotations.lend { annots ->
            val joined =
                command.joinTo?.let { ref ->
                    annots.firstOrNull { it.ref == ref && it.hasInkList() && it.isEditable && !it.hasManyPictures }
                }
            if (joined != null) {
                pdf.addLines(joined, command.lines)
                redraw(page, joined)
                joined.ref
            } else {
                page.create(PDFAnnotation.TYPE_INK) {
                    pdf.keepPen(it, command.style.pen)
                    pdf.addLines(it, command.lines)
                    it.color = command.style.color.toPdfColor()
                    it.borderWidth = command.style.width
                    it.opacity = command.style.opacity
                }
            }
        }

    private fun highlight(
        page: PDFPage,
        command: AnnotCommand.Highlight,
    ): Int {
        val text = page.toStructuredText()
        val quads =
            try {
                if (text.asText().isBlank()) emptyArray() else text.highlight(command.from.toPoint(), command.to.toPoint()).orEmpty()
            } finally {
                text.destroy()
            }
        // 글자가 없는 쪽이거나 줄과 줄 사이를 그음
        if (quads.isEmpty()) return ink(page, command.orElse)
        val style = command.orElse.style
        return page.create(PDFAnnotation.TYPE_HIGHLIGHT) {
            it.color = style.color.toPdfColor()
            it.quadPoints = quads
        }
    }

    private fun erase(
        page: PDFPage,
        command: AnnotCommand.Erase,
    ): Int? {
        page.eachInk { annot ->
            val lines = annot.lines()
            val look = annot.pen.look
            val width = annot.borderWidth
            // 선 가운데가 아니라 가장자리에 닿으면 지움
            val left =
                InkMath.erase(lines, command.path, command.radius, command.part) { look.half(width, it) } ?: return@eachInk
            if (left.isEmpty()) {
                page.remove(annot)
            } else {
                pdf.setLines(annot, left, lines)
                redraw(page, annot)
            }
        }
        if (command.marks) eraseMarks(page, command)
        return null
    }

    private fun eraseMarks(
        page: PDFPage,
        command: AnnotCommand.Erase,
    ) {
        val letters by lazy(LazyThreadSafetyMode.NONE) { page.letters() }
        page.eachEditable({ it.type == PDFAnnotation.TYPE_HIGHLIGHT && it.hasQuadPoints() }) { annot ->
            val lines = annot.quadPoints.map(Quad::toMarkLine)
            // 글을 읽는 데 시간이 걸리므로 닿은 것이 있을 때만 읽음
            var left = MarkMath.erase(lines, emptyList(), command.path, command.radius, part = false) ?: return@eachEditable
            if (command.part) left = MarkMath.erase(lines, letters, command.path, command.radius, part = true) ?: return@eachEditable
            if (left.isEmpty()) {
                page.remove(annot)
            } else {
                annot.quadPoints = left.map(MarkLine::toQuad).toTypedArray()
                redraw(page, annot)
            }
        }
    }

    private fun clearInk(page: PDFPage): Int? {
        page.eachInk(page::remove)
        return null
    }

    private fun move(
        page: PDFPage,
        annot: PDFAnnotation,
        to: FloatRect,
    ) {
        val from = annot.bounds.toFloatRect()
        val scaleX = if (from.width > 0) to.width / from.width else 1f
        val scaleY = if (from.height > 0) to.height / from.height else 1f
        val map = { x: Float, y: Float -> Pt(to.left + (x - from.left) * scaleX, to.top + (y - from.top) * scaleY) }
        val kind = annot.kind
        val sameSize = abs(from.width - to.width) < SAME_SIZE && abs(from.height - to.height) < SAME_SIZE
        if (kind == AnnotKind.NOTE || (kind == AnnotKind.TEXT_BOX && sameSize)) {
            // 자리만 바꾸고 다시 그리지 않음. 그래야 이 기기에 없는 글꼴로 쓴 글 상자도 모양이 그대로 남음
            annot.rect = annot.rect.movedBy(to.left - from.left, to.top - from.top)
            annot.modificationDate = Date()
            return
        }
        val picture = page.pictureOf(annot)
        when {
            picture != null -> {
                val scale = sqrt(scaleX * scaleY)
                val placed = picture.copy(width = picture.width * scale, height = picture.height * scale, center = to.center)
                pdf.paint(page, annot, placed)
            }
            kind == AnnotKind.TEXT_BOX -> {
                annot.restyle()
                annot.rect = annot.fitText(page, to, wrap = true).toRect()
            }
            annot.hasInkList() ->
                pdf.setLines(annot, annot.lines().map { line -> line.map { map(it.x, it.y).copy(pressure = it.pressure, tilt = it.tilt) } })
            annot.hasLine() -> {
                val (a, b) = annot.line.map { map(it.x, it.y).toPoint() }
                annot.setLine(a, b)
            }
            annot.hasVertices() -> annot.vertices = annot.vertices.map { map(it.x, it.y).toPoint() }.toTypedArray()
            annot.hasRect() -> {
                val rect = annot.rect
                val a = map(rect.x0, rect.y0)
                val b = map(rect.x1, rect.y1)
                annot.rect = Rect(a.x, a.y, b.x, b.y)
            }
        }
        redraw(page, annot)
    }

    private fun turn(
        page: PDFPage,
        annot: PDFAnnotation,
        degrees: Float,
    ) {
        page.pictureOf(annot)?.let {
            pdf.paint(page, annot, it.copy(degrees = it.degrees + degrees))
            return redraw(page, annot)
        }
        val middle = annot.bounds.toFloatRect().center
        val radians = Math.toRadians(degrees.toDouble())
        val cos = cos(radians).toFloat()
        val sin = sin(radians).toFloat()
        pdf.setLines(
            annot,
            annot.lines().map { line ->
                line.map {
                    val x = it.x - middle.x
                    val y = it.y - middle.y
                    it.copy(x = middle.x + x * cos - y * sin, y = middle.y + x * sin + y * cos)
                }
            },
        )
        redraw(page, annot)
    }

    /** 바꾼 모양대로 외형을 다시 만듦. MuPDF는 자원이 필요 없는 외형에 `/Resources`를 넣지 않고, 맥 미리보기는 그런 외형의 색을 회색으로 그림. 그래서 빈 것을 넣음 */
    private fun redraw(
        page: PDFPage,
        annot: PDFAnnotation,
    ) {
        annot.modificationDate = Date()
        annot.forgetPicturesIfRedrawn()
        annot.update()
        if (annot.kind == AnnotKind.TEXT_BOX) KoreanFont.addWidths(pdf, annot)
        val look = annot.`object`.get("AP")?.get("N") ?: return
        if (look.isStream && look.get("Resources")?.isDictionary != true) look.put("Resources", pdf.newDictionary())
        pdf.paintPen(page, annot, look)
    }

    /** 새 주석. MuPDF는 날짜를 넣지 않으므로 넣음 */
    private fun PDFPage.create(
        type: Int,
        fill: (PDFAnnotation) -> Unit,
    ): Int {
        val annot = createAnnotation(type)
        try {
            fill(annot)
            annot.creationDate = Date()
            redraw(this, annot)
            return annot.ref
        } finally {
            annot.destroy()
        }
    }

    private fun <R> onPage(
        page: Int,
        block: (PDFPage) -> R,
    ): R = pdf.loadPage(page).fitzUse { block(it as PDFPage) }
}

/**
 * [annot]을 쪽에서 떼고 속도 비움. 답글(`/IRT`)이 가리키는 주석은 저장할 때 정리되지 않아, 떼기만 하면 지운 글과 판서가
 * 파일에 남음
 */
private fun PDFPage.remove(annot: PDFAnnotation) {
    val left = annot.`object`
    deleteAnnotation(annot)
    (left.names() - BARE_KEYS).forEach { left.delete(it) }
}

private fun PDFPage.withAnnot(
    ref: Int,
    block: (PDFAnnotation) -> Unit,
) = annotations.lend { annots -> block(annots.first { it.ref == ref && it.isEditable }) }

/** 지우개가 지울 수 있는 판서마다 */
private fun PDFPage.eachInk(block: (PDFAnnotation) -> Unit) = eachEditable({ it.kind == AnnotKind.INK }, block)

private fun PDFPage.eachEditable(
    accepts: (PDFAnnotation) -> Boolean,
    block: (PDFAnnotation) -> Unit,
) = annotations.lend { annots -> annots.filter { accepts(it) && it.isEditable }.forEach(block) }

/** 빈칸을 뺀 글자마다의 네 모서리 */
private fun PDFPage.letters(): List<List<Pt>> {
    val text = toStructuredText()
    try {
        return text.blocks
            .flatMap { block -> block.lines.flatMap { it.chars.asList() } }
            .filterNot { it.isWhitespace }
            .map { it.quad.corners() }
    } finally {
        text.destroy()
    }
}

private fun Quad.corners() = listOf(Pt(ul_x, ul_y), Pt(ur_x, ur_y), Pt(ll_x, ll_y), Pt(lr_x, lr_y))

/** 모서리를 다른 차례로 적는 프로그램이 있어, 이웃한 두 변이 곧은 각이 아니면 두른 사각형으로 봄 */
private fun Quad.toMarkLine(): MarkLine {
    val (start, end, below) = corners()
    val (x, y) = end.x - start.x to end.y - start.y
    val (downX, downY) = below.x - start.x to below.y - start.y
    val slant = abs(x * downX + y * downY)
    if (slant <= RIGHT_ANGLE * hypot(x, y) * hypot(downX, downY)) return MarkLine(start, end, below)
    val rect = toRect()
    return MarkLine(Pt(rect.x0, rect.y0), Pt(rect.x1, rect.y0), Pt(rect.x0, rect.y1))
}

private fun MarkLine.toQuad() = Quad(start.x, start.y, end.x, end.y, below.x, below.y, end.x + below.x - start.x, end.y + below.y - start.y)

internal val PDFAnnotation.ref get() = `object`.asIndirect()

/** 글 상자의 글자 크기와 색을 바꿈. 다른 프로그램이 적은 꾸밈(`/DS`, `/RC`)은 MuPDF가 함께 지워 여기 적은 모양으로 그려짐 */
private fun PDFAnnotation.restyle(
    size: Float? = null,
    color: FloatArray? = null,
) {
    val now = defaultAppearance
    setDefaultAppearance(now.font ?: TEXT_BOX_FONT, size ?: now.size, color ?: now.color)
}

/** 앱이 다루는 종류. 그 밖의 도장, 첨부 파일 등은 보여 주기만 하므로 null */
private val PDFAnnotation.kind: AnnotKind?
    get() =
        when (type) {
            PDFAnnotation.TYPE_INK -> AnnotKind.INK
            PDFAnnotation.TYPE_SQUARE,
            PDFAnnotation.TYPE_CIRCLE,
            PDFAnnotation.TYPE_LINE,
            PDFAnnotation.TYPE_POLYGON,
            PDFAnnotation.TYPE_POLY_LINE,
            -> AnnotKind.SHAPE
            PDFAnnotation.TYPE_HIGHLIGHT,
            PDFAnnotation.TYPE_UNDERLINE,
            PDFAnnotation.TYPE_STRIKE_OUT,
            PDFAnnotation.TYPE_SQUIGGLY,
            -> AnnotKind.MARK
            PDFAnnotation.TYPE_FREE_TEXT -> AnnotKind.TEXT_BOX
            PDFAnnotation.TYPE_TEXT -> AnnotKind.NOTE
            // 앱이나 PC판이 넣은 그림
            PDFAnnotation.TYPE_STAMP -> AnnotKind.PICTURE.takeIf { `object`.get(PICTURE_KEY)?.isDictionary == true }
            else -> null
        }

/** 속을 비운 주석에 남기는 것 */
private val BARE_KEYS = setOf("Type", "Subtype", "Rect")

private const val NOTE_SIZE = 16f
private const val NOTE_COLOR = 0xFFD60A
private const val POPUP_WIDTH = 200f
private const val POPUP_HEIGHT = 100f

// 글 상자의 `/DA`에 적는 글꼴. 한글은 MuPDF가 따로 한국어 글꼴(Batang)로 적음
private const val TEXT_BOX_FONT = "Helv"

/** 두 변이 이만큼까지 기울어도(코사인) 곧은 각으로 봄 */
private const val RIGHT_ANGLE = 0.1f

/** 이보다 덜 바뀌면 같은 크기로 봄(pt) */
private const val SAME_SIZE = 0.01f

/** 보이지 않는 주석과 양식 칸 */
internal const val UNSEEN = PDFAnnotation.IS_HIDDEN or PDFAnnotation.IS_NO_VIEW

// 만든 프로그램이 잠갔거나 보이지 않는 주석은 바꾸지 않음(원본 `LOCKED`·`UNSEEN`)
private const val UNTOUCHED =
    PDFAnnotation.IS_READ_ONLY or
        PDFAnnotation.IS_LOCKED or
        PDFAnnotation.IS_LOCKED_CONTENTS or
        UNSEEN

// 쪽 목록에 바로 써 넣어 번호가 없는 주석(ref 0)은 가리킬 수 없음
private val PDFAnnotation.isEditable get() = kind != null && flags and UNTOUCHED == 0 && ref > 0

private fun PDFPage.pageAnnot(annot: PDFAnnotation): PageAnnot? {
    val kind = annot.kind
    val editable = annot.isEditable
    // 잠긴 메모도 읽을 수는 있음
    if (kind == null || annot.flags and UNSEEN != 0 || (!editable && kind != AnnotKind.NOTE)) return null
    val rect = annot.bounds.toFloatRect()
    val isText = kind == AnnotKind.TEXT_BOX
    val color = if (isText) annot.defaultAppearance.color else annot.color
    return PageAnnot(
        ref = annot.ref,
        kind = kind,
        rect = rect,
        areas = if (annot.hasQuadPoints()) annot.quadPoints.map { it.toRect().toFloatRect() } else listOf(rect),
        style = InkStyle(color.toRgb(), if (annot.hasBorder()) annot.borderWidth else 0f, annot.opacity, annot.pen),
        lines = if (kind == AnnotKind.INK) annot.lines() else emptyList(),
        text = annot.contents.orEmpty(),
        textSize = if (isText) annot.textSize else 0f,
        picture = pictureOf(annot)?.let { PictureInfo(it.image.asIndirect(), it.width, it.height, it.degrees) },
        modified = annot.modificationDate?.time ?: 0L,
        editable = editable,
        mark =
            when (annot.type) {
                PDFAnnotation.TYPE_HIGHLIGHT -> MarkKind.HIGHLIGHT
                PDFAnnotation.TYPE_UNDERLINE, PDFAnnotation.TYPE_SQUIGGLY -> MarkKind.UNDERLINE
                PDFAnnotation.TYPE_STRIKE_OUT -> MarkKind.STRIKE_OUT
                else -> null
            },
    )
}

internal fun Pt.toPoint() = Point(x, y)

private fun Rect.movedBy(
    dx: Float,
    dy: Float,
) = Rect(x0 + dx, y0 + dy, x1 + dx, y1 + dy)

internal fun FloatRect.toRect() = Rect(left, top, right, bottom)

internal fun Rect.toFloatRect() = FloatRect(x0, y0, x1, y1)

internal fun Int.toPdfColor() = floatArrayOf((this shr 16 and 0xFF) / 255f, (this shr 8 and 0xFF) / 255f, (this and 0xFF) / 255f)

/** PDF 색(회색, RGB, CMYK)을 0xRRGGBB로. 색이 없으면 검정 */
internal fun FloatArray?.toRgb(): Int {
    val (r, g, b) =
        when (this?.size) {
            1 -> listOf(this[0], this[0], this[0])
            3 -> toList()
            4 -> take(3).map { (1 - it) * (1 - this[3]) }
            else -> listOf(0f, 0f, 0f)
        }
    return ((r * 255).roundToInt() shl 16) or ((g * 255).roundToInt() shl 8) or (b * 255).roundToInt()
}
