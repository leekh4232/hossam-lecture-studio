package kr.hossam.lecturestudio.android.feature.document.ink

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kr.hossam.lecturestudio.android.core.data.settings.AppSettings
import kr.hossam.lecturestudio.android.core.data.settings.Settings
import kr.hossam.lecturestudio.android.core.data.signature.Signature
import kr.hossam.lecturestudio.android.core.data.signature.Signatures
import kr.hossam.lecturestudio.android.core.model.BarPlace
import kr.hossam.lecturestudio.android.core.model.FloatRect
import kr.hossam.lecturestudio.android.core.model.InkMath
import kr.hossam.lecturestudio.android.core.model.InkPresets
import kr.hossam.lecturestudio.android.core.model.InkStyle
import kr.hossam.lecturestudio.android.core.model.InkTool
import kr.hossam.lecturestudio.android.core.model.InkTools
import kr.hossam.lecturestudio.android.core.model.Look
import kr.hossam.lecturestudio.android.core.model.Outcome
import kr.hossam.lecturestudio.android.core.model.PagePoint
import kr.hossam.lecturestudio.android.core.model.PageSize
import kr.hossam.lecturestudio.android.core.model.PenKind
import kr.hossam.lecturestudio.android.core.model.Pt
import kr.hossam.lecturestudio.android.core.model.center
import kr.hossam.lecturestudio.android.core.model.classroom.ClassLine
import kr.hossam.lecturestudio.android.core.model.classroom.DrawnLine
import kr.hossam.lecturestudio.android.core.model.contains
import kr.hossam.lecturestudio.android.core.model.grow
import kr.hossam.lecturestudio.android.core.model.lesson.Spot
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.engine.api.AnnotCommand
import kr.hossam.lecturestudio.android.engine.api.AnnotKind
import kr.hossam.lecturestudio.android.engine.api.Annotator
import kr.hossam.lecturestudio.android.engine.api.Edited
import kr.hossam.lecturestudio.android.engine.api.FieldKind
import kr.hossam.lecturestudio.android.engine.api.FormField
import kr.hossam.lecturestudio.android.engine.api.MarkKind
import kr.hossam.lecturestudio.android.engine.api.PageAnnot
import kr.hossam.lecturestudio.android.engine.api.Permission
import kr.hossam.lecturestudio.android.engine.api.TextSelector
import kr.hossam.lecturestudio.android.feature.document.classroom.hexOf
import kr.hossam.lecturestudio.android.feature.document.reader.PageCanvasState
import kr.hossam.lecturestudio.android.feature.document.select.TextSelection
import kotlin.math.abs

/**
 * 그리고 있는 선. 쪽 경계를 넘어도 시작한 [page]에 넣음. [gap]보다 작은 움직임은 떨림으로 보고 다듬음.
 * 긋는 도중 자판으로 도구나 색을 바꿔도 시작할 때 쥔 [tools], [style], [fades]로 마침
 */
internal class LiveStroke(
    val page: Int,
    val tool: InkTool,
    val points: MutableList<Pt>,
    val gap: Float,
    val tools: InkTools,
    /** 선의 모양. 긋지 않는 도구면 null */
    val style: InkStyle?,
    /** 지워지는 펜인지 */
    val fades: Boolean = false,
    /** 연필 같은 펜이면 있음. 이때는 [points] 대신 여기에 점을 넣음 */
    val drawing: PenDrawing? = null,
) {
    // 펜이 지나간 자리와 때. 수업을 강의로 저장할 때 씀
    private val spots = mutableListOf<Spot>()
    private val times = mutableListOf<Double>()

    fun passed(
        at: Pt,
        press: PenPress,
    ) {
        spots += Spot(at.x.toDouble(), at.y.toDouble())
        times += press.at.toDouble()
    }

    /** 다 그어 다듬은 선이 [line]일 때 */
    fun drawn(
        line: List<Pt>,
        style: InkStyle,
    ) = DrawnLine(
        ClassLine(line.map { Spot(it.x.toDouble(), it.y.toDouble()) }, hexOf(style.color), style.width.toDouble(), tool == InkTool.MARKER),
        spots,
        times,
    )
}

/** 판서가 바뀔 때마다 듣는 곳. 수업을 강의로 저장할 때 씀 */
internal interface InkWatch {
    /** [page]쪽에 [line]을 그었음. [fades]면 문서에 들어가지 않는 지워지는 펜 */
    fun wrote(
        page: Int,
        line: DrawnLine,
        fades: Boolean,
    )

    /** 지워지는 펜의 선이 모두 사라짐 */
    fun faded()

    /** [page]쪽의 주석이 바뀜. 어느 쪽인지 모르면 null */
    fun edited(page: Int?) = Unit
}

/** 다 그은 선. 쪽 그림에 나올 때까지 그 자리에 따로 그려 둠 */
@Stable
internal class PendingInk(
    val page: Int,
    val lines: List<List<Pt>>,
    val style: InkStyle,
    val drawing: PenDrawing? = null,
) {
    /** 판서 층이 그리기를 넘겨주면 참. 그 전에는 판서 층이 그리고 있음 */
    var shown by mutableStateOf(false)

    /** 문서에 들어갔으면 참. 그 뒤에 그린 쪽 그림에는 이 선이 있음 */
    var committed = false
}

/** 고른 주석(S16) */
internal data class PickedAnnot(
    val page: Int,
    val annot: PageAnnot,
)

/** 고른 글을 내보냄. [share]면 공유 창, 아니면 클립보드 */
internal class TakenText(
    val text: String,
    val share: Boolean,
)

/** 길게 누르면 뜨는 판. [at]은 쪽 판 안 px. [forPicked]면 고른 주석의 잘라내기·복사·붙여넣기 */
internal data class InkPanel(
    val at: Offset,
    val forPicked: Boolean,
)

/**
 * 열린 문서 하나의 판서 상태와 동작(ARCHITECTURE 「판서와 주석」). 메인 스레드에서만 씀.
 * [onDocumentChanged]는 문서가 바뀔 때마다 그 명령과 함께 부름. [onRepaged]는 실행 취소로 쪽이 바뀌면 이어서 부르고,
 * 부르는 쪽은 여기서 새 세션을 만듦. [onDenied]는 문서가 막아 둔 일을 하려 하면, [onBlank]는 「보기」에서 주석이 없는 자리를 누르면 부름
 */
@Stable
class InkSession internal constructor(
    private val annotator: Annotator,
    selector: TextSelector,
    internal val canvas: PageCanvasState,
    private val settings: AppSettings,
    options: Settings,
    internal val signatures: Signatures,
    private val scope: CoroutineScope,
    private val onDocumentChanged: (AnnotCommand) -> Unit,
    private val onRepaged: () -> Unit,
    private val onDenied: (Permission) -> Unit,
    private val onBlank: suspend (Int, Pt) -> Unit,
) {
    internal val history = annotator.history
    internal val selection = TextSelection(selector, scope)

    /** 「메모·펜」 모드. 거짓이면 「보기」 */
    internal var markup by mutableStateOf(false)
        private set
    internal var tools by mutableStateOf(InkTools().withPresets(options.presets))
        private set

    /** 설정 화면의 값. 바뀌면 [follow]로 받음 */
    internal var options by mutableStateOf(options)
        private set

    /** 글을 쓰려고 열어 둔 칸 */
    internal var editor by mutableStateOf<Editor?>(null)
        private set

    internal val isWriting get() = editor != null
    internal val isWritingOnPage get() = isWriting && editor !is NoteEditor

    /** 고른 도구를 한 번 더 눌러 연 투명도 줄 */
    internal var moreOptions by mutableStateOf(false)
        private set
    internal var picked by mutableStateOf<PickedAnnot?>(null)
        private set
    internal var panel by mutableStateOf<InkPanel?>(null)
        private set

    /** 긋거나 지우는 중인지([InkTarget.drawing]) */
    internal var drawing by mutableStateOf(false)

    /** 지우는 동안 보여 줄 지우개 자리(쪽 판 안 px) */
    internal var eraserAt by mutableStateOf<Offset?>(null)
        private set
    internal val pending = mutableStateListOf<PendingInk>()

    /** 발표 모드(S30)가 아니면 null */
    internal var presenting by mutableStateOf<Presenting?>(null)
        private set

    /** 지워지는 펜으로 그은 선. 문서에 넣지 않고, 마지막 획 뒤 잠시 있다가 한꺼번에 사라짐 */
    internal val fadingInk = mutableStateListOf<PendingInk>()

    /** 지워지는 펜으로 긋고 있는지 */
    internal var drawingFading by mutableStateOf(false)
        private set

    /** 끄는 동안 미리 보여 줄 도형 */
    internal var shaping by mutableStateOf<PendingInk?>(null)
        private set

    /** 서명 창(S17)이 떠 있는지 */
    internal var signing by mutableStateOf(false)
        private set

    /** 서명 창에 쓰고 있는 선. 화면을 돌려도 남게 여기에 둠 */
    internal val signature = mutableStateListOf<List<Pt>>()

    /** 잘라내거나 복사한 판서, 글 상자, 그림 */
    internal var clip by mutableStateOf<PageAnnot?>(null)
        private set

    internal var watch: InkWatch? = null

    /** 스낵바로 보일 문구 */
    internal val messages = Channel<Int>(Channel.CONFLATED)

    /** 클립보드나 다른 앱으로 보낼 글 */
    internal val takenTexts = Channel<TakenText>(Channel.UNLIMITED)

    // 쪽 그림이 바뀐 횟수. 작은 쪽이 다시 그릴 때를 앎
    private val pageVersions = mutableStateMapOf<Int, Int>()
    private var everyPageVersion by mutableIntStateOf(0)

    // 엔진에 보낸 차례대로 하나씩 함. 앞 선이 만든 판서에 다음 선을 더하려면 앞 결과가 있어야 함
    private val editing = Mutex()
    private var paused = false

    // 쪽이 바뀌어 새 세션이 대신함. 남은 명령은 옛 쪽 번호라 버림
    private var replaced = false
    private var lastDrawing: Drawing? = null

    // 펜을 대면서 놓은 것. 끌지 않고 바로 떼면 [tap]이 이것을 보고, 놓기만 하려던 것인지 가림
    private var released: Released? = null

    private val stalePages = LinkedHashSet<Int>()
    private var redrawing: Job? = null

    private data class Drawing(
        val page: Int,
        val ref: Int,
        val style: InkStyle,
    )

    /** 쓰던 칸이 있었으면 [wrote] */
    private class Released(
        val picked: PickedAnnot?,
        val wrote: Boolean,
    )

    init {
        scope.launch { settings.tools.collect { tools = it } }
        canvas.holdsZoom = { isWritingOnPage }
        canvas.holdsLayout = { drawing }
    }

    /** 설정이 바뀌었음. 고른 색과 굵기는 새 목록에 맞춤 */
    internal fun follow(next: Settings) {
        options = next
        tools = tools.withPresets(next.presets)
    }

    /** 쓰던 글을 문서에 넣고 하던 일을 마침 */
    internal suspend fun settle() {
        finishEditing()
        editing.withLock {}
    }

    /** 저장하거나 쪽을 바꾸기 전에 부름. 하던 일을 마치고, [resume]할 때까지 문서를 바꾸지 않음 */
    internal suspend fun pause() {
        finishEditing()
        paused = true
        editing.withLock {}
    }

    internal fun resume() {
        paused = false
    }

    /** 저장한 뒤 다시 연 문서나 쪽을 바꾼 문서에서 [previous]의 모드, 도구, 복사한 판서를 이어 씀. 다시 연 문서에서는 그림을 가리키는 번호가 달라 넘기지 않음 */
    internal fun continueFrom(previous: InkSession) {
        markup = previous.markup
        presenting = previous.presenting
        tools = previous.tools
        clip = previous.clip?.takeIf { annotator === previous.annotator || it.kind != AnnotKind.PICTURE }
        // 쪽 번호가 바뀌었으므로 앞서 그린 작은 쪽은 모두 다시 그리게 함
        everyPageVersion = previous.everyPageVersion + (previous.pageVersions.values.maxOrNull() ?: 0) + 1
    }

    internal fun pageVersion(page: Int) = everyPageVersion + (pageVersions[page] ?: 0)

    // ---------- 모드와 도구 ----------

    internal fun showMarkup(on: Boolean) {
        if (on && !allowed()) return
        markup = on
        moreOptions = false
        letGo()
    }

    /** 도구를 고르고 「메모·펜」 모드로 감 */
    internal fun pickTool(tool: InkTool) {
        if (!markup) showMarkup(true)
        if (!markup || !allowed()) return
        presenting = presenting?.copy(fading = false)
        letGo()
        lastDrawing = null
        if (tool != tools.tool) moreOptions = false
        setTools(tools.copy(tool = tool))
    }

    internal fun pickPen(kind: PenKind) {
        pickTool(InkTool.PEN)
        if (tools.tool == InkTool.PEN) setTools(tools.copy(penKind = kind))
    }

    /** 도구 막대의 도구 단추. 고른 도구를 한 번 더 누르면 투명도 줄을 열고 닫음 */
    internal fun pressTool(tool: InkTool) {
        if (tool == held && !fading) moreOptions = !moreOptions else pickTool(tool)
    }

    internal fun closeOptions() {
        moreOptions = false
    }

    /** 지금 도구의 [index]번째 색. 그런 색이 없으면 거짓 */
    internal fun pickColor(index: Int): Boolean {
        val presets = if (fading) tools.presets.fading else tools.presetsOf(held)
        val color = presets.colors.getOrNull(index) ?: return false
        presenting?.takeIf { it.fading }?.let {
            presenting = it.copy(pen = it.pen.copy(color = index))
            return true
        }
        setTools(tools.withColor(tools.tool, index))
        newTextBox?.color = color
        return true
    }

    /** 쓰고 있는 글 상자의 글자 크기. 이미 있던 글 상자가 아니면 다음 글 상자도 이 크기로 시작함 */
    internal fun setTextSize(size: Float) {
        (editor as? TextEditor)?.size = size
        if (editor == null || newTextBox != null) setTools(tools.copy(textSize = size))
    }

    private val newTextBox get() = (editor as? TextEditor)?.takeIf { it.annot == null }

    internal fun setTools(next: InkTools) {
        if (next == tools) return
        tools = next
        scope.launch { settings.saveTools(next) }
    }

    internal fun toggleFingerDraws() {
        val on = !options.fingerDraws
        options = options.copy(fingerDraws = on)
        scope.launch { settings.update { it.copy(fingerDraws = on) } }
    }

    /** 화면 모양 [look]의 도구 막대를 옮김 */
    internal fun moveBar(
        look: Look,
        to: BarPlace,
    ) {
        options = options.withBar(look, to)
        scope.launch { settings.update { it.withBar(look, to) } }
    }

    // ---------- 발표 모드(S30) ----------

    /** 지워지는 펜을 쥐고 있는지 */
    internal val fading get() = presenting?.fading == true

    /** 쥔 도구. 지워지는 펜은 펜으로 침 */
    internal val held: InkTool get() = if (fading) InkTool.PEN else tools.tool

    /** [tool]로 그을 선의 모양. 긋지 않는 도구면 null */
    internal fun styleOf(tool: InkTool): InkStyle? = if (fades(tool)) presenting?.pen?.fadingStyle(tools.presets) else tools.style(tool)

    private fun fades(tool: InkTool) = tool == InkTool.PEN && fading

    /**
     * 한 쪽씩 화면 가득 보이고 지워지는 펜을 쥠. 이 펜은 문서를 바꾸지 않으므로 메모·주석을 막은 문서에서도 씀.
     * [forRecord]면 쓰던 펜을 그대로 쥐어 판서가 문서에 남음. 발표 모드에 없는 도구였으면 펜을 쥠
     */
    internal fun startPresenting(forRecord: Boolean = false) {
        if (presenting != null) return
        letGo()
        val keepsPen = forRecord && annotator.canAnnotate
        presenting = Presenting(markupBefore = markup, firstFadingPen(tools.presets), fading = !keepsPen, forRecord)
        if (keepsPen && PRESENT_TOOLS.none { it.tool == tools.tool }) setTools(tools.copy(tool = InkTool.PEN))
        markup = true
        moreOptions = false
        canvas.present(true)
    }

    internal fun stopPresenting() {
        val was = presenting ?: return
        presenting = null
        markup = was.markupBefore
        dropFading()
        canvas.present(false)
    }

    /** 지워지는 펜의 선이 사라질 때가 됨 */
    internal fun dropFading() {
        fadingInk.clear()
        watch?.faded()
    }

    internal fun pickFading() {
        moreOptions = false
        presenting = presenting?.copy(fading = true)
    }

    internal fun widenFading(width: Float) {
        presenting = presenting?.let { it.copy(pen = it.pen.copy(width = width)) }
    }

    private fun allowed(): Boolean {
        if (!annotator.canAnnotate) onDenied(Permission.ANNOTATE)
        return annotator.canAnnotate
    }

    // ---------- 긋기 ----------

    /** 떨림 [jitter] px보다 작은 움직임은 다듬음. 쪽 밖에서 시작하면 null */
    internal fun begin(
        tool: InkTool,
        at: Offset,
        press: PenPress,
        jitter: Float,
    ): LiveStroke? {
        val g = canvas.geometry ?: return null
        val start = pagePoint(at) ?: return null
        val before = Released(picked, wrote = isWriting)
        letGo()
        if (presenting != null && !fades(tool) && !allowed()) return null
        released = before
        drawingFading = fades(tool)
        val from = Pt(start.x, start.y)
        when (tool) {
            InkTool.ERASER -> eraserAt = at
            InkTool.SELECT -> selection.begin(start.page, from)
            else -> Unit
        }
        val scale = g.pxPerPt(canvas.view)
        val gap = jitter / scale
        val page = g.pageOnScreen(start.page, canvas.view)
        val style = styleOf(tool)
        val drawing = style?.let { PenDrawing.of(it, gap * TRACE_GAP, Offset(page.left, page.top), scale) }
        drawing?.add(from.with(press))
        return LiveStroke(start.page, tool, mutableListOf(from), gap, tools, style, fades(tool), drawing).apply { passed(from, press) }
    }

    internal fun extend(
        stroke: LiveStroke,
        at: Offset,
        press: PenPress,
    ) {
        val g = canvas.geometry ?: return
        // 긋는 동안 자판 등으로 쪽이 넘어갔으면 새 쪽 위의 움직임을 앞 쪽에 넣지 않음
        if (stroke.page !in g.visiblePages(canvas.view)) return
        val to = g.screenOntoPage(stroke.page, at.x, at.y, canvas.view)
        stroke.passed(to, press)
        if (stroke.drawing != null) return stroke.drawing.add(to.with(press))
        stroke.points += to
        when (stroke.tool) {
            InkTool.ERASER -> eraserAt = at
            InkTool.SELECT -> selection.drag(to)
            InkTool.SHAPE -> shaping = shapeOf(stroke)
            else -> Unit
        }
    }

    internal fun cancel() {
        eraserAt = null
        shaping = null
        drawingFading = false
        released = null
        selection.drop()
    }

    private fun Pt.with(press: PenPress) = copy(pressure = press.pressure, tilt = press.tilt)

    /** 다 그은 선을 문서에 넣음. 펜이나 형광펜이 아니면 null */
    internal fun end(stroke: LiveStroke): PendingInk? {
        cancel()
        if (stroke.tool == InkTool.SELECT) return null
        if (stroke.tool == InkTool.SHAPE) {
            addShape(stroke)
            return null
        }
        val tools = stroke.tools
        val style = stroke.style
        if (style == null) {
            val erase =
                AnnotCommand.Erase(
                    stroke.page,
                    InkMath.thin(stroke.points, stroke.gap),
                    tools.eraserWidth / 2,
                    tools.erasePart,
                    marks = true,
                )
            submit { erase }
            return null
        }
        val line = stroke.drawing?.finish() ?: InkMath.smooth(stroke.points, stroke.gap)
        val ink = PendingInk(stroke.page, listOf(line), style, stroke.drawing)
        // 긋는 도중 발표를 끝냄. 지워지는 펜은 발표하는 동안에만 보임
        if (stroke.fades && presenting == null) return ink
        watch?.wrote(stroke.page, stroke.drawn(line, style), stroke.fades)
        if (stroke.fades) {
            fadingInk += ink
            return ink
        }
        pending += ink
        val onText = stroke.tool == InkTool.MARKER && !tools.markerFree
        submit(ink) {
            val joinTo = lastDrawing?.takeIf { it.page == ink.page && it.style == style }?.ref
            val command = AnnotCommand.Ink(ink.page, listOf(line), style, joinTo)
            if (onText) AnnotCommand.Highlight(line.first(), line.last(), orElse = command.copy(joinTo = null)) else command
        }
        return ink
    }

    /** 처음 누른 자리에서 지금 자리까지의 도형 */
    private fun shapeOf(stroke: LiveStroke): PendingInk {
        val lines = stroke.tools.shape.outline(stroke.points.first(), stroke.points.last())
        return PendingInk(stroke.page, lines, stroke.tools.shapeStyle).apply { shown = true }
    }

    private fun addShape(stroke: LiveStroke) {
        val from = stroke.points.first()
        val to = stroke.points.last()
        if (maxOf(abs(to.x - from.x), abs(to.y - from.y)) < SMALLEST_SHAPE) return
        val sketch = shapeOf(stroke)
        val command = AnnotCommand.Shape(stroke.page, stroke.tools.shape, from, to, sketch.style.color)
        pending += sketch
        submit(sketch) { command }
    }

    // ---------- 문서 바꾸기 ----------

    // 쓰던 글을 먼저 넣음. 쪽 바꾸기를 되돌리면 이 화면의 상태가 새로 만들어져 쓰던 글이 사라짐
    internal fun undo() {
        finishEditing()
        submit { AnnotCommand.Undo }
    }

    internal fun redo() {
        finishEditing()
        submit { AnnotCommand.Redo }
    }

    /** 지금 쪽의 펜 선과 자유 형광펜을 모두 지움 */
    internal fun clearPage() {
        if (!allowed()) return
        val page = canvas.page
        submit(onUnchanged = { messages.trySend(R.string.ink_nothing_to_clear) }) { AnnotCommand.ClearInk(page) }
    }

    /** 앞 명령이 끝난 뒤 [command]를 만들어 엔진에 보냄 */
    private fun submit(
        ink: PendingInk? = null,
        onUnchanged: () -> Unit = {},
        onDone: (Edited) -> Unit = {},
        command: () -> AnnotCommand,
    ) {
        if (paused) {
            pending -= listOfNotNull(ink)
            messages.trySend(R.string.ink_paused)
            return
        }
        // 바로 줄을 서야 저장이 이 명령을 기다림
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            editing.withLock {
                if (replaced) return@withLock
                val sent = command()
                val edited = (annotator.run(sent) as? Outcome.Ok)?.value
                lastDrawing = edited?.let { drawingAfter(sent, it) }
                if (edited == null) {
                    messages.trySend(R.string.ink_failed)
                    picked = null
                }
                if (edited?.changed != true) {
                    pending -= listOfNotNull(ink)
                    if (edited != null) onUnchanged()
                    return@withLock
                }
                ink?.committed = true
                onDocumentChanged(sent)
                if (edited.repaged) {
                    replaced = true
                    onRepaged()
                    return@withLock
                }
                watch?.edited(edited.page)
                onDone(edited)
                refreshPicked(edited.page)
                redraw(edited.page)
            }
        }
    }

    // 같은 모양으로 잇따라 그은 선은 판서 하나로 모음. 다른 일을 하면 새 판서를 만듦
    private fun drawingAfter(
        command: AnnotCommand,
        edited: Edited,
    ): Drawing? {
        val ref = edited.ref
        if (command !is AnnotCommand.Ink || ref == null) return null
        return Drawing(command.page, ref, command.style)
    }

    private fun redraw(page: Int?) {
        if (page == null) {
            everyPageVersion++
            stalePages += canvas.drawnPages
        } else {
            pageVersions[page] = (pageVersions[page] ?: 0) + 1
            stalePages += page
        }
        if (redrawing?.isActive == true) return
        redrawing =
            scope.launch {
                while (stalePages.isNotEmpty()) {
                    val next = stalePages.first()
                    stalePages -= next
                    val done = pending.filter { it.page == next && it.committed }
                    canvas.redraw(next)
                    pending -= done
                }
            }
    }

    // ---------- 고르기(S16) ----------

    /**
     * 누른 자리의 양식 칸을 채우거나 주석을 고름. 메모는 열고, 고른 글 상자는 고침. 빈 곳이면 고른 것을 놓거나
     * 지금 도구의 글 상자나 메모를 넣음. [tolerance]는 px 여유
     */
    internal fun tap(
        at: Offset,
        tolerance: Float,
    ) {
        val penned = released
        released = null
        // 쓰던 칸 밖을 누르면 마치기만 함
        if (editor != null) return finishEditing()
        if (penned?.wrote == true) return
        val before = picked ?: penned?.picked
        letGo()
        val g = canvas.geometry ?: return
        val point = pagePoint(at) ?: return
        val slack = tolerance / g.pxPerPt(canvas.view)
        if (presenting != null) {
            // 발표하는 동안에는 링크만 따라가고 고르거나 쓰지 않음
            scope.launch { onBlank(point.page, Pt(point.x, point.y)) }
            return
        }
        scope.launch { press(point.page, Pt(point.x, point.y), slack, before) }
    }

    private suspend fun press(
        page: Int,
        at: Pt,
        slack: Float,
        before: PickedAnnot?,
    ) {
        annotator.fields(page).lastOrNull { it.rect.contains(at) }?.let { return pressField(page, it) }
        val annot = annotator.annots(page).lastOrNull { it.isAt(at, slack) && canPick(it.kind) }
        when {
            // 고른 것을 놓으려고 누른 것이면 놓기만 함
            annot == null && before != null -> Unit
            annot == null -> if (markup) useTool(page, at) else onBlank(page, at)
            annot.kind == AnnotKind.NOTE -> {
                val editable = markup && annot.editable && annotator.canAnnotate
                if (editable) picked = PickedAnnot(page, annot)
                open(NoteEditor(page, Pt(annot.rect.left, annot.rect.top), annot, editable))
            }
            !annotator.canAnnotate -> Unit
            markup && annot.kind == AnnotKind.TEXT_BOX && annot.ref == before?.annot?.ref ->
                open(TextEditor(page, annot.rect, annot.textSize, annot.style.color, annot))
            else -> picked = PickedAnnot(page, annot)
        }
    }

    // 「보기」에서는 글자 표시를 건드려 읽기를 막지 않게 하고, 글 상자 도구는 글 상자만 고름
    private fun canPick(kind: AnnotKind) =
        when {
            kind == AnnotKind.NOTE -> true
            !markup -> kind != AnnotKind.MARK
            else -> tools.tool != InkTool.TEXT || kind == AnnotKind.TEXT_BOX
        }

    /** 빈 곳을 누름 */
    private fun useTool(
        page: Int,
        at: Pt,
    ) {
        when (tools.tool) {
            InkTool.SELECT -> selection.pickWord(page, at)
            InkTool.TEXT -> {
                val color = tools.presets.penColors[tools.textColor]
                val right = canvas.geometry?.pageSize(page)?.width ?: return
                open(TextEditor(page, FloatRect(at.x, at.y, right, at.y), tools.textSize, color))
            }
            InkTool.NOTE -> open(NoteEditor(page, Pt(at.x - NOTE_SIZE / 2, at.y - NOTE_SIZE / 2)))
            else -> Unit
        }
    }

    private fun pressField(
        page: Int,
        field: FormField,
    ) {
        when {
            !annotator.canFill -> onDenied(Permission.FORM)
            field.kind == FieldKind.CHECK || field.kind == FieldKind.RADIO -> submit { AnnotCommand.Toggle(page, field.ref) }
            else -> open(FieldEditor(page, field))
        }
    }

    // ---------- 글 쓰기 ----------

    private fun open(next: Editor) {
        if (paused) {
            messages.trySend(R.string.ink_paused)
            return
        }
        finishEditing()
        editor = next
    }

    /** 쓴 것을 문서에 넣고 닫음 */
    internal fun finishEditing() {
        val open = editor ?: return
        editor = null
        open.command()?.let { command -> submit { command } }
    }

    internal fun deleteNote() {
        val note = (editor as? NoteEditor)?.annot ?: return
        val page = editor?.page ?: return
        editor = null
        submit { AnnotCommand.Delete(page, note.ref) }
    }

    /** 쓰던 글을 마치고 고른 주석이나 글을 놓음 */
    internal fun letGo() {
        finishEditing()
        picked = null
        selection.clear()
    }

    /** 한 쪽 보기에서 쪽이 넘어가 보이지 않게 된 것을 놓음 */
    internal fun letGoHidden() {
        val g = canvas.geometry ?: return
        val page = editor?.page ?: picked?.page ?: selection.found?.page ?: return
        if (g.layout.isSingle && page !in g.visiblePages(canvas.view)) letGo()
    }

    private suspend fun refreshPicked(page: Int?) {
        val old = picked ?: return
        if (page != null && page != old.page) return
        val annot = annotator.annots(old.page).firstOrNull { it.ref == old.annot.ref }
        if (picked == old) picked = annot?.let { old.copy(annot = it) }
    }

    internal fun movePicked(to: FloatRect) = changePicked { AnnotCommand.Move(it.page, it.annot.ref, to) }

    internal fun turnPicked(degrees: Float) = changePicked { AnnotCommand.Turn(it.page, it.annot.ref, degrees) }

    internal fun recolorPicked(color: Int) = changePicked { AnnotCommand.Color(it.page, it.annot.ref, color) }

    internal fun widenPicked(width: Float) = changePicked { AnnotCommand.Width(it.page, it.annot.ref, width) }

    internal fun deletePicked() = changePicked { AnnotCommand.Delete(it.page, it.annot.ref) }

    private fun changePicked(command: (PickedAnnot) -> AnnotCommand) {
        val target = picked ?: return
        submit { command(target) }
    }

    /** 앱이 똑같이 다시 만들 수 있는 것만 복사함 */
    internal val canCopy get() = picked?.annot?.kind in COPIED

    internal fun copyPicked() {
        if (canCopy) clip = picked?.annot
    }

    internal fun cutPicked() {
        if (!canCopy) return
        copyPicked()
        deletePicked()
    }

    /** 담아 둔 것을 [at] 가운데에 넣고 고름. [at]이 없거나 쪽 밖이면 화면 가운데 */
    internal fun paste(at: Offset? = null) {
        val copied = clip ?: return
        put(copied.rect, at?.let(::pagePoint)) { page, dx, dy -> copied.copyTo(page, dx, dy) }
    }

    /** 그림을 실제 크기로 넣음. 쪽의 절반보다 크면 줄임 */
    internal fun putPicture(picture: PictureFile) {
        val half = canvas.geometry?.pageSize(canvas.page) ?: return
        val scale = minOf(PT_PER_PX, half.width / 2 / picture.width, half.height / 2 / picture.height)
        val box = FloatRect(0f, 0f, picture.width * scale, picture.height * scale)
        put(box) { page, dx, dy -> AnnotCommand.Picture(page, box.moved(dx, dy), data = picture.data) }
    }

    internal fun openSigning() {
        letGo()
        if (allowed()) signing = true
    }

    internal fun closeSigning() {
        signing = false
        signature.clear()
    }

    internal fun saveSignature() {
        val lines = signature.toList()
        closeSigning()
        scope.launch { putSignature(signatures.save(lines)) }
    }

    internal fun deleteSignature(signature: Signature) {
        scope.launch { signatures.delete(signature.id) }
    }

    internal fun putSignature(signature: Signature) {
        closeSigning()
        val scale = minOf(1f, SIGNATURE_BOX.width / signature.width, SIGNATURE_BOX.height / signature.height)
        val style = SIGNATURE_STYLE.copy(width = SIGNATURE_STYLE.width * scale)
        put(FloatRect(0f, 0f, signature.width * scale, signature.height * scale)) { page, dx, dy ->
            AnnotCommand.Ink(page, signature.lines.map { line -> line.map { Pt(it.x * scale + dx, it.y * scale + dy) } }, style)
        }
    }

    /** [box]의 것을 [at] 가운데로 옮겨 넣고 고름. [at]이 없으면 지금 쪽의 보이는 곳 가운데. [command]는 쪽과 옮길 거리를 받음 */
    private fun put(
        box: FloatRect,
        at: PagePoint? = null,
        command: (page: Int, dx: Float, dy: Float) -> AnnotCommand,
    ) {
        val g = canvas.geometry ?: return
        if (!allowed()) return
        val page = at?.page ?: canvas.page
        val to = at?.let { Pt(it.x, it.y) } ?: g.screenOntoPage(page, g.viewportWidth / 2, g.viewportHeight / 2, canvas.view)
        val size = g.pageSize(page)
        val made = command(page, shiftInto(to.x, box.left, box.right, size.width), shiftInto(to.y, box.top, box.bottom, size.height))
        submit(onDone = { pickNew(page, it.ref) }) { made }
    }

    private fun pickNew(
        page: Int,
        ref: Int?,
    ) {
        scope.launch {
            picked = annotator.annots(page).firstOrNull { it.ref == ref }?.let { PickedAnnot(page, it) }
        }
    }

    // ---------- 글 고르기(S10) ----------

    /** 누른 자리의 낱말을 고름. 모드와 도구는 그대로 둠 */
    internal fun pickWord(at: Offset) {
        val point = pagePoint(at) ?: return
        picked = null
        selection.pickWord(point.page, Pt(point.x, point.y))
    }

    internal fun markSelection(kind: MarkKind) {
        val text = selection.found ?: return
        if (!allowed()) return
        selection.clear()
        val color = if (kind == MarkKind.HIGHLIGHT) InkPresets.HIGHLIGHT_COLOR else InkPresets.LINE_COLOR
        submit { AnnotCommand.Mark(text.page, kind, text.areas, color) }
    }

    /** 고른 글의 끝에 메모를 붙임 */
    internal fun noteOnSelection() {
        val text = selection.found ?: return
        val g = canvas.geometry ?: return
        if (!allowed()) return
        selection.clear()
        val last = text.areas.last()
        open(NoteEditor(text.page, Pt(minOf(last.right, g.pageSize(text.page).width - NOTE_SIZE), last.top)))
    }

    internal fun takeSelection(share: Boolean) {
        val text = selection.found ?: return
        if (!selection.canCopy) return onDenied(Permission.COPY)
        selection.clear()
        takenTexts.trySend(TakenText(text.text, share))
    }

    // ---------- 길게 누르기 판 ----------

    internal fun openPanel(
        at: Offset,
        forPicked: Boolean = false,
    ) {
        if (presenting != null) return
        if (!forPicked) letGo()
        panel = InkPanel(at, forPicked)
    }

    internal fun closePanel() {
        panel = null
    }

    private fun pagePoint(at: Offset): PagePoint? = canvas.geometry?.screenToPage(at.x, at.y, canvas.view)

    private companion object {
        val COPIED = setOf(AnnotKind.INK, AnnotKind.TEXT_BOX, AnnotKind.PICTURE)

        /** 이보다 작게 끈 도형은 잘못 누른 것으로 봄(pt) */
        const val SMALLEST_SHAPE = 3f

        /** 서명을 넣는 가장 큰 크기(pt) */
        val SIGNATURE_BOX = PageSize(150f, 50f)

        /** 메모 아이콘의 크기(pt) */
        const val NOTE_SIZE = 16f

        /** 연필 같은 펜은 따로 매끈하게 이으므로 점을 더 촘촘히 남김 */
        const val TRACE_GAP = 0.5f
    }
}

/** 판서는 선 가까이, 나머지는 차지한 자리를 누르면 고름. 판서가 두른 사각형 안의 글을 누를 때 잡히지 않게 함 */
private fun PageAnnot.isAt(
    p: Pt,
    slack: Float,
) = if (kind == AnnotKind.INK) {
    lines.any { it.isNotEmpty() && InkMath.distanceTo(p, it) <= slack + style.width / 2 }
} else {
    areas.any { it.grow(slack).contains(p) }
}

/** [start]..[end]의 가운데를 [center]로 옮기는 거리. 0..[size] 밖으로 나가지 않게 함 */
internal fun shiftInto(
    center: Float,
    start: Float,
    end: Float,
    size: Float,
): Float {
    val half = (end - start) / 2
    val middle = if (half * 2 >= size) size / 2 else center.coerceIn(half, size - half)
    return middle - (start + end) / 2
}

/** [dx], [dy]만큼 옮긴 자리에 똑같은 것을 만드는 명령 */
private fun PageAnnot.copyTo(
    page: Int,
    dx: Float,
    dy: Float,
): AnnotCommand {
    val picture = picture
    return when {
        picture != null -> {
            // 돌린 그림의 [rect]는 두른 사각형이라 가운데에서 다시 셈
            val center = rect.center
            val left = center.x + dx - picture.width / 2
            val top = center.y + dy - picture.height / 2
            val box = FloatRect(left, top, left + picture.width, top + picture.height)
            AnnotCommand.Picture(page, box, picture.degrees, source = picture.source)
        }
        kind == AnnotKind.TEXT_BOX -> AnnotCommand.Write(page, rect.moved(dx, dy), text, textSize, style.color, wrap = true)
        else -> AnnotCommand.Ink(page, lines.map { line -> line.map { it.copy(x = it.x + dx, y = it.y + dy) } }, style)
    }
}

private fun FloatRect.moved(
    dx: Float,
    dy: Float,
) = FloatRect(left + dx, top + dy, right + dx, bottom + dy)

/** 서명 칸에 쓰는 선. 1pt가 칸의 1임 */
internal val SIGNATURE_STYLE = InkStyle(0x1D1D1F, 2.4f, opacity = 1f)

/** 100%로 볼 때 그림의 1px */
private const val PT_PER_PX = 0.75f
