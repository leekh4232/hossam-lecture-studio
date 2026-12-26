package kr.hossam.lecturestudio.android.feature.document.classroom

import android.os.SystemClock
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kr.hossam.lecturestudio.android.core.model.FloatRect
import kr.hossam.lecturestudio.android.core.model.InkStyle
import kr.hossam.lecturestudio.android.core.model.PageSize
import kr.hossam.lecturestudio.android.core.model.Pt
import kr.hossam.lecturestudio.android.core.model.classroom.ClassLine
import kr.hossam.lecturestudio.android.core.model.classroom.ClassLines
import kr.hossam.lecturestudio.android.core.model.classroom.ClassTelling
import kr.hossam.lecturestudio.android.core.model.classroom.DrawnLine
import kr.hossam.lecturestudio.android.core.model.classroom.TimedLine
import kr.hossam.lecturestudio.android.core.model.lesson.Box
import kr.hossam.lecturestudio.android.core.model.lesson.Spot
import kr.hossam.lecturestudio.android.core.ui.ClassView
import kr.hossam.lecturestudio.android.engine.api.AnnotKind
import kr.hossam.lecturestudio.android.engine.api.MarkKind
import kr.hossam.lecturestudio.android.engine.api.OpenDocument
import kr.hossam.lecturestudio.android.engine.api.PageAnnot
import kr.hossam.lecturestudio.android.feature.document.ink.InkWatch
import kr.hossam.lecturestudio.android.feature.document.reader.PageCanvasState
import java.io.File

/**
 * 수업을 강의로 저장하는 PDF(PC판 desktop/src/pdf/class.ts를 옮김). 보는 쪽과, 바뀔 때마다 그 쪽에 있는 펜 선과 글자 표시를 말함.
 * 저장하거나 쪽을 바꿔 문서를 새로 열어도 [follow]로 이어감. 메인 스레드에서만 씀
 */
internal class PdfClass(
    private val scope: CoroutineScope,
    private val fileName: () -> String,
    /** 저장하지 않은 판서를 뺀 문서를 파일에 쓰고, 원래 파일에 있던 판서를 돌려줌 */
    private val copy: suspend (File) -> FiledInk,
) : ClassView,
    InkWatch {
    private class Going(
        val tell: ClassTelling,
        val lines: ClassLines,
        /** 지금 쪽마다 강의의 쪽 번호. 시작한 뒤에 넣은 쪽은 0 */
        var numbers: List<Int>,
        /** 강의의 쪽마다 시작할 때 돌아가 있던 만큼([OpenDocument.turns]) */
        val turns: List<Int>,
    ) {
        var shown = 0
        val fading = mutableListOf<Int>()
        var watching: Job? = null
    }

    private val opened = MutableStateFlow<OpenDocument?>(null)
    private var document by opened::value
    private var canvas: PageCanvasState? = null
    private var going: Going? = null

    /** 시작을 준비할 때부터 문서를 닫은 것을 말할 곳 */
    private var telling: ClassTelling? = null

    // [OpenDocument.pageId]마다 강의의 쪽 번호
    private var numberOf = emptyMap<Int, Int>()

    // 바뀐 쪽을 바뀐 차례대로 읽음
    private val reading = Mutex()

    override val name get() = fileName()

    override suspend fun beside() = null

    override suspend fun begin(
        folder: File,
        title: String,
        tell: ClassTelling,
    ): String {
        telling = tell
        val path = "$title.pdf"
        val filed = copy(File(folder, path))
        val document = document!!
        document.sizesKnown.first { it >= document.pageCount }
        val sizes = List(document.pageCount, document::pageSize)
        val say = { line: TimedLine ->
            val size = sizes[line.page - 1]
            tell.line(line, line.line.points.map { Spot(it.x / size.width, it.y / size.height) }, line.line.width * CSS_PER_PT)
        }
        val lines = ClassLines(say, tell::gone)
        numberOf = sizes.indices.associate { document.pageId(it) to it + 1 }
        val at = now()
        for (page in sizes.indices) {
            val written = document.annotator.annots(page).filter { it.isWritten }
            if (written.isEmpty()) continue
            val unsaved = filed.missing(written)
            lines.begin(page + 1, (written - unsaved).flatMap { it.toLines() })
            // 비치는 선은 형광펜의 것
            lines.now(
                page + 1,
                written.flatMap { annot ->
                    annot.toLines(isMarker = (annot.style.opacity < 1).takeIf { annot in unsaved })
                },
                at,
            )
        }
        going = Going(tell, lines, sizes.indices.map { it + 1 }, sizes.indices.map(document::turns))
        watchPages()
        return path
    }

    override suspend fun end() {
        settle()
        going?.watching?.cancel()
        going = null
        telling = null
    }

    /** 바뀐 쪽을 다 읽기를 기다림. 문서를 닫기 전에 부름 */
    suspend fun settle() = reading.withLock {}

    /** 문서를 닫거나 다른 내용으로 바꿈 */
    fun close() {
        telling?.closed()
    }

    /** 이제부터 [document]와 [canvas]를 봄. 저장한 뒤 다시 연 문서는 쪽의 차례가 그대로이고, 같은 문서면 쪽이 바뀌었음 */
    fun follow(
        document: OpenDocument,
        canvas: PageCanvasState,
    ) {
        val reopened = document !== this.document
        this.document = document
        this.canvas = canvas
        val going = going ?: return
        if (reopened) {
            if (going.numbers.size != document.pageCount) return close()
            numberOf = going.numbers.withIndex().associate { (i, number) -> document.pageId(i) to number }
        }
        going.numbers = List(document.pageCount) { numberOf[document.pageId(it)] ?: 0 }
        watchPages()
        edited(page = null)
    }

    private fun watchPages() {
        val going = going ?: return
        val canvas = canvas ?: return
        going.watching?.cancel()
        going.watching = scope.launch(start = CoroutineStart.UNDISPATCHED) { snapshotFlow { canvas.page }.collect { show(it, now()) } }
    }

    /** 시작한 뒤에 넣은 쪽은 강의에 없으므로 앞 쪽에 머문 것으로 둠 */
    private fun show(
        page: Int,
        at: Double,
    ) {
        val going = going ?: return
        val number = going.numbers.getOrElse(page) { 0 }
        if (number == 0 || number == going.shown) return
        going.shown = number
        going.tell.place(number, click = 0, at)
    }

    // ---------- 판서 ----------

    /** 지금의 [page]쪽을, 강의에 든 시작할 때의 [number]쪽으로 되돌리는 것 */
    private fun Going.unturned(
        page: Int,
        number: Int,
    ): Unturned {
        val document = document!!
        return Unturned(document.pageSize(page), Math.floorMod(document.turns(page) - turns[number - 1], 4))
    }

    override fun edited(page: Int?) {
        val going = going ?: return
        val at = now()
        // 기다리는 동안 쪽이 옮겨 갈 수 있으므로 강의의 쪽 번호로 기억함
        val changed = page?.let { going.numbers.getOrElse(it) { 0 } }
        if (changed == 0) return
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            reading.withLock {
                val numbers = if (changed == null) going.numbers.filter(going.lines::has) else listOf(changed)
                for (number in numbers) read(going, number, at)
            }
        }
    }

    /** 강의의 [number]쪽에 지금 있는 것을 읽어 [at]의 일로 말함. 읽는 동안 문서나 쪽의 차례가 바뀌었으면 다시 읽음 */
    private suspend fun read(
        going: Going,
        number: Int,
        at: Double,
    ) {
        while (true) {
            val document = document ?: return
            val numbers = going.numbers
            val page = numbers.indexOf(number)
            if (page < 0) return
            if (page >= document.sizesKnown.value) {
                // 막 다시 연 문서는 뒤쪽이 얼마나 돌아가 있는지 아직 모름
                combine(opened, document.sizesKnown) { now, known -> now !== document || known > page }.first { it }
                continue
            }
            val annots = document.annotator.annots(page).filter { it.isWritten }
            if (document !== this.document || numbers !== going.numbers) continue
            val unturned = going.unturned(page, number)
            return going.lines.now(number, annots.flatMap { it.toLines(unturned) }, at)
        }
    }

    override fun wrote(
        page: Int,
        line: DrawnLine,
        fades: Boolean,
    ) {
        val going = going ?: return
        val number = going.numbers.getOrElse(page) { 0 }
        if (number == 0) return
        // 두 쪽 보기에서는 쓰는 쪽이 보는 쪽임
        show(page, line.at.first())
        // 막 다시 연 문서에서 아직 모르는 쪽이면, 다 읽은 뒤 [edited]가 한꺼번에 말함
        if (page >= document!!.sizesKnown.value) return
        val unturned = going.unturned(page, number)
        val drawn = DrawnLine(unturned.line(line.line), line.raw.map(unturned::spot), line.at)
        if (fades) going.lines.alone(number, drawn)?.let(going.fading::add) else going.lines.wrote(drawn)
    }

    override fun faded() {
        val going = going ?: return
        if (going.fading.isNotEmpty()) going.tell.gone(going.fading.toList(), now())
        going.fading.clear()
    }

    private companion object {
        /** 강의의 굵기는 쪽을 100%로 볼 때의 화면 점 */
        const val CSS_PER_PT = 96.0 / 72
    }
}

internal fun now() = SystemClock.uptimeMillis().toDouble()

/** 0xRRGGBB를 `#rrggbb`로 */
internal fun hexOf(color: Int) = "#%06x".format(color)

/** 강의에 획으로 담는 것인지: 펜 선과 글자 표시. 도형, 메모, 글 상자, 그림은 아님 */
internal val PageAnnot.isWritten get() = kind == AnnotKind.INK || kind == AnnotKind.MARK

/** 강의에 담을 선들. 글자 표시는 줄마다 획 하나 */
private fun PageAnnot.toLines(
    unturned: Unturned? = null,
    isMarker: Boolean? = null,
): List<ClassLine> {
    val color = hexOf(style.color)
    val back = { line: ClassLine -> unturned?.line(line) ?: line }
    val mark = mark ?: return lines.map { line -> back(ClassLine(line.map(Pt::toSpot), color, style.width.toDouble(), isMarker)) }
    return areas.map { area ->
        val now = Box(area.left.toDouble(), area.top.toDouble(), area.right.toDouble(), area.bottom.toDouble())
        val before = unturned?.box(now) ?: now
        // 글은 옆으로 길므로, 되돌려 옆으로 길면 돌리기 전의 글이고 아니면 돌린 뒤에 똑바로 보이는 글임
        val isOfBefore = before.width >= before.height
        if (isOfBefore) before.toLine(mark, color) else back(now.toLine(mark, color))
    }
}

private fun Box.toLine(
    mark: MarkKind,
    color: String,
): ClassLine {
    val high = height
    val width = high * if (mark == MarkKind.HIGHLIGHT) 1.0 else 0.07
    val y = top + high * if (mark == MarkKind.UNDERLINE) 0.95 else 0.5
    // 둥근 끝이 굵기의 반만큼 더 나감
    val end = minOf(width, right - left) / 2
    return ClassLine(listOf(Spot(left + end, y), Spot(right - end, y)), color, width, isMarker = mark == MarkKind.HIGHLIGHT)
}

/** 시계 방향으로 [turns]번(90도씩) 돌아가 크기가 [size]인 쪽의 자리를 돌리기 전의 자리로 되돌림 */
internal class Unturned(
    private val size: PageSize,
    private val turns: Int,
) {
    fun spot(spot: Spot): Spot =
        when (turns) {
            1 -> Spot(spot.y, size.width - spot.x)
            2 -> Spot(size.width - spot.x, size.height - spot.y)
            3 -> Spot(size.height - spot.y, spot.x)
            else -> spot
        }

    fun line(line: ClassLine) = line.copy(points = line.points.map(::spot))

    fun box(box: Box): Box {
        val a = spot(Spot(box.left, box.top))
        val b = spot(Spot(box.right, box.bottom))
        return Box(minOf(a.x, b.x), minOf(a.y, b.y), maxOf(a.x, b.x), maxOf(a.y, b.y))
    }
}

private fun Pt.toSpot() = Spot(x.toDouble(), y.toDouble())

/** 파일에 있는 판서들의 모양. 저장하면 번호가 바뀔 수 있어 모양으로 견줌 */
internal class FiledInk private constructor(
    private val looks: MutableMap<Look, Int>,
) {
    private data class Look(
        val style: InkStyle,
        val lines: List<List<Pt>>,
        val areas: List<FloatRect>,
        val mark: MarkKind?,
    )

    /** 쪽마다 한 번씩, 쪽 차례로 부름. [written] 가운데 파일에 없는 것 */
    fun missing(written: List<PageAnnot>): List<PageAnnot> =
        written.filter {
            val left = looks[lookOf(it)] ?: 0
            looks[lookOf(it)] = left - 1
            left <= 0
        }

    /** [missing]을 처음부터 다시 부를 수 있는 것 */
    fun copy() = FiledInk(looks.toMutableMap())

    companion object {
        private fun lookOf(annot: PageAnnot) = Look(annot.style, annot.lines, annot.areas, annot.mark)

        suspend fun of(document: OpenDocument): FiledInk {
            val looks = mutableMapOf<Look, Int>()
            for (page in 0 until document.pageCount) {
                document.annotator
                    .annots(page)
                    .filter { it.isWritten }
                    .forEach { looks.merge(lookOf(it), 1, Int::plus) }
            }
            return FiledInk(looks)
        }
    }
}
