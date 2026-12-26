package kr.hossam.lecturestudio.android.engine.pdf

import android.graphics.Bitmap
import com.artifex.mupdf.fitz.Cookie
import com.artifex.mupdf.fitz.Device
import com.artifex.mupdf.fitz.DisplayList
import com.artifex.mupdf.fitz.DisplayListDevice
import com.artifex.mupdf.fitz.Document
import com.artifex.mupdf.fitz.Matrix
import com.artifex.mupdf.fitz.PDFDocument
import com.artifex.mupdf.fitz.Page
import com.artifex.mupdf.fitz.Rect
import com.artifex.mupdf.fitz.android.AndroidDrawDevice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kr.hossam.lecturestudio.android.core.model.AppError
import kr.hossam.lecturestudio.android.core.model.IntRect
import kr.hossam.lecturestudio.android.core.model.NotePage
import kr.hossam.lecturestudio.android.core.model.Outcome
import kr.hossam.lecturestudio.android.core.model.PageSize
import kr.hossam.lecturestudio.android.core.model.lesson.PlaceFinder
import kr.hossam.lecturestudio.android.engine.api.AnnotCommand
import kr.hossam.lecturestudio.android.engine.api.Annotator
import kr.hossam.lecturestudio.android.engine.api.DocumentCommand
import kr.hossam.lecturestudio.android.engine.api.DocumentEngine
import kr.hossam.lecturestudio.android.engine.api.EditableDocument
import kr.hossam.lecturestudio.android.engine.api.Edited
import kr.hossam.lecturestudio.android.engine.api.InsertCheck
import kr.hossam.lecturestudio.android.engine.api.OpenDocument
import kr.hossam.lecturestudio.android.engine.api.OpenProgress
import kr.hossam.lecturestudio.android.engine.api.OpenResult
import kr.hossam.lecturestudio.android.engine.api.OpenSource
import kr.hossam.lecturestudio.android.engine.api.OutlineItem
import kr.hossam.lecturestudio.android.engine.api.PageCommand
import kr.hossam.lecturestudio.android.engine.api.PageLink
import kr.hossam.lecturestudio.android.engine.api.PageRenderer
import kr.hossam.lecturestudio.android.engine.api.Permission
import kr.hossam.lecturestudio.android.engine.api.SecurityChange
import kr.hossam.lecturestudio.android.engine.api.TextSelector
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicReferenceArray

/** MuPDF로 PDF를 엶(ARCHITECTURE 「큰 파일 빨리 열기」). [koreanFont]는 한글을 그릴 글꼴 파일을 주고, 엔진 스레드에서 처음 열 때 부름 */
class PdfEngine(
    private val koreanFont: () -> File?,
) : DocumentEngine {
    override suspend fun open(
        source: OpenSource,
        password: String?,
        progress: (OpenProgress) -> Unit,
    ): OpenResult {
        // withContext는 블록이 끝난 뒤라도 취소됐으면 결과를 버리므로, 연 문서는 밖에서 받아 닫음
        var opened: OpenDocument? = null
        try {
            return withContext(engineDispatcher) {
                KoreanFont.install(koreanFont)
                val stream =
                    try {
                        FdSeekableStream.open(source.descriptor)
                    } catch (_: IOException) {
                        return@withContext OpenResult.Failed(AppError.Lost)
                    }
                val job = coroutineContext.job
                // openDocument에는 Cookie가 없으므로 취소되면 다음 읽기에서 실패시켜 멈춤
                stream.onRead = { read, total ->
                    if (!job.isActive) throw IOException("open cancelled")
                    progress(OpenProgress(read, total))
                }
                val result =
                    try {
                        openPdf(stream, password)
                    } catch (_: RuntimeException) {
                        OpenResult.Failed(failureOf(stream))
                    }
                stream.onRead = null
                if (result is OpenResult.Opened) opened = result.document else stream.close()
                result
            }
        } catch (e: CancellationException) {
            opened?.close()
            throw e
        }
    }

    override suspend fun flatten(
        source: File,
        password: String?,
        target: File,
    ): AppError? = onEngine { flattenPdf(source, password, target) }

    override suspend fun extract(
        source: File,
        password: String?,
        pages: List<Int>,
        target: File,
    ): AppError? = onEngine { extractPdf(source, password, pages, target) }

    override suspend fun print(
        source: File,
        password: String?,
        pages: List<Int>,
        marks: Boolean,
        target: File,
    ): AppError? = onEngine { job -> printPdf(source, password, pages, marks, target) { job.ensureActive() } }

    override suspend fun checkInsert(
        source: File,
        password: String?,
    ): InsertCheck =
        withContext(engineDispatcher) {
            try {
                checkInsertPdf(source, password)
            } catch (_: RuntimeException) {
                InsertCheck.Broken
            }
        }

    override suspend fun writeNote(
        page: NotePage,
        target: File,
    ): AppError? =
        onEngine {
            KoreanFont.install(koreanFont)
            writeNotePdf(page, target)
        }

    private fun openPdf(
        stream: FdSeekableStream,
        password: String?,
    ): OpenResult {
        val document = Document.openDocument(stream, "application/pdf")
        var opened: PdfDocument? = null
        try {
            if (password == null && document.needsPassword()) return OpenResult.NeedsPassword
            if (!(document as PDFDocument).unlock(password)) return OpenResult.Failed(AppError.WrongPassword)
            document.repairNow()
            if (document.countPages() == 0) return OpenResult.Failed(AppError.Broken)
            try {
                document.drawFields()
            } catch (_: RuntimeException) {
                // 양식이 깨졌어도 글은 읽을 수 있음
            }
            // 첫 쪽의 크기만 읽고 돌아감. 나머지는 PdfDocument가 뒤에서 읽음
            val first = document.readSheet(0)
            // 적힌 쪽 수가 틀린 파일은 쪽을 처음 읽을 때 MuPDF가 바로잡음. 저장한 뒤의 쪽 수와 견주므로 그 뒤에 셈
            val count = document.countPages()
            opened = PdfDocument(document, stream, password, count, first, document.wasRepaired())
            return OpenResult.Opened(opened)
        } finally {
            if (opened == null) document.destroy()
        }
    }

    private fun failureOf(stream: FdSeekableStream): AppError =
        try {
            openFailure(stream.head(PDF_HEADER_SEARCH))
        } catch (_: IOException) {
            AppError.Lost
        }
}

/** 엔진 스레드에서 하고, 실패를 [AppError.Engine]으로 바꿈 */
private suspend fun onEngine(block: (Job) -> Unit): AppError? =
    try {
        withContext(engineDispatcher) { block(coroutineContext.job) }
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        AppError.Engine(e.message)
    } catch (e: RuntimeException) {
        AppError.Engine(e.message)
    }

/** MuPDF가 열지 못한 파일 가르기. PDF 머리(`%PDF-`)가 앞 1024바이트 안에 없으면 PDF가 아님 */
internal fun openFailure(head: ByteArray): AppError =
    if (String(head, Charsets.ISO_8859_1).contains("%PDF-")) AppError.Broken else AppError.NotPdf

private const val PDF_HEADER_SEARCH = 1024

// 쪽 크기를 한 번에 읽는 수. 그 사이사이에 쪽 그리기 같은 다른 엔진 일이 끼어듦
private const val SIZE_BATCH = 50

// 표시 목록을 담아 두는 쪽 수(ARCHITECTURE 「캐시와 메모리 상한」). MuPDF 메모리는 자바 힙 밖이라 개수로 셈
private const val MAX_LISTS = 12

/** 이제 없는 쪽의 [OpenDocument.pageId] */
private const val GONE = Int.MIN_VALUE

internal fun Rect.toPageSize() = PageSize(x1 - x0, y1 - y0)

/** 쪽을 그리기 전에 알아 둘 것 */
private class Sheet(
    val size: PageSize,
    val isNote: Boolean,
    val turns: Int,
)

private fun PDFDocument.readSheet(index: Int): Sheet {
    val page = findPage(index)
    return Sheet(loadPage(index).fitzUse { it.bounds.toPageSize() }, page.isNote(), page.turns())
}

/** 쪽 하나의 표시 목록. [users]는 지금 그리고 있는 수 */
private class PageLists(
    val contents: DisplayList,
    extras: DisplayList,
) {
    @Volatile
    var extras = extras
        private set

    // 주석이 바뀌기 전 목록. 그리고 있을 수 있어 쓰는 곳이 없을 때 놓음
    private val stale = mutableListOf<DisplayList>()
    var users = 0
    var dropped = false

    fun replaceExtras(next: DisplayList) {
        stale += extras
        extras = next
        if (users == 0) destroyStale()
    }

    fun destroyStale() {
        stale.forEach(DisplayList::destroy)
        stale.clear()
    }

    fun destroy() {
        destroyStale()
        contents.destroy()
        extras.destroy()
    }
}

private inline fun record(
    bounds: Rect,
    block: (Device) -> Unit,
): DisplayList {
    val list = DisplayList(bounds)
    val device = DisplayListDevice(list)
    try {
        block(device)
        device.close()
    } catch (e: RuntimeException) {
        list.destroy()
        throw e
    } finally {
        device.destroy()
    }
    return list
}

/** 쪽 하나를 알아보는 값. [ref]는 쪽 객체의 번호. 둘 다 같으면 [Sheet]도 같음 */
private data class PageKey(
    val ref: Int,
    val rotation: Int,
)

/** 지금의 쪽. [ids]가 null이면 쪽을 바꾼 적이 없어 번호가 연 때와 같음 */
private class Sheets(
    val list: AtomicReferenceArray<Sheet>,
    val ids: IntArray? = null,
)

private class PdfDocument(
    private val document: PDFDocument,
    private val stream: FdSeekableStream,
    private var password: String?,
    count: Int,
    private val first: Sheet,
    override val repaired: Boolean,
) : EditableDocument,
    PageRenderer {
    // 엔진 스레드가 쓰고 아무 스레드나 읽음. 쪽을 바꾸면 통째로 갈아 끼움
    @Volatile
    private var sheets = Sheets(AtomicReferenceArray(Array(count) { first }))
    override val pageCount get() = sheets.list.length()
    private val known = MutableStateFlow(1)
    override val sizesKnown = known.asStateFlow()

    // 엔진 스레드에서만 읽고 씀
    private var closed = false
    private val scope = CoroutineScope(SupervisorJob() + engineDispatcher)
    private val lists = LinkedHashMap<Int, PageLists>(MAX_LISTS, 0.75f, true)

    // 엔진 스레드가 쓰고 아무 스레드나 읽음
    @Volatile
    override var access = document.readAccess()
        private set

    // 처음 쪽을 바꾸기 전에 읽어 둠. [originals]는 쪽 객체 번호로 연 때의 쪽 번호를 찾음
    private var keys: List<PageKey>? = null
    private var originals: Map<Int, Int> = emptyMap()

    private val marks = PdfAnnotator(document, { access }, { closed }, ::onEdited)
    override val annotator: Annotator get() = marks
    private val texts = PdfTextSelector(document, { access }) { closed }
    override val textSelector: TextSelector get() = texts

    override fun finder(page: Int): PlaceFinder = PdfPlaceFinder(document, page, pageSize(page)) { closed }

    private val readingSheets = scope.launch { readSheets() }

    override fun pageSize(index: Int): PageSize = sheetAt(index).size

    override fun isNote(index: Int): Boolean = sheetAt(index).isNote

    private fun sheetAt(index: Int) = sheets.list.let { if (index < it.length()) it[index] else first }

    override fun pageId(index: Int): Int = sheets.ids?.let { it.getOrNull(index) ?: GONE } ?: index

    override fun turns(index: Int): Int = sheetAt(index).turns

    override fun renderer(): PageRenderer = this

    private suspend fun readSheets() {
        val list = sheets.list
        for (start in 1 until pageCount step SIZE_BATCH) {
            val end = minOf(start + SIZE_BATCH, pageCount)
            for (i in start until end) {
                list[i] = readSheet(i)
            }
            known.value = end
            yield()
        }
    }

    /** 못 읽은 쪽은 첫 쪽과 같은 것으로 두고, 그릴 때 그 쪽만 실패함 */
    private fun readSheet(index: Int): Sheet =
        try {
            document.readSheet(index)
        } catch (_: RuntimeException) {
            first
        }

    private fun changePages(command: PageCommand) {
        check(access.allows(Permission.ASSEMBLE)) { "page changes are not allowed" }
        if (keys == null) {
            // 크기 읽기가 옛 쪽 번호로 이어지지 않게 멈추고, 아직 읽지 못한 쪽은 repage가 읽음
            readingSheets.cancel()
            val now = readKeys()
            keys = now
            originals = now.withIndex().reversed().associate { (page, key) -> key.ref to page }
        }
        try {
            document.changePages(command)
        } finally {
            marks.readHistory()
        }
        repage()
    }

    private fun readKeys(): List<PageKey> =
        List(document.countPages()) {
            val page = document.findPage(it)
            PageKey(page.asIndirect(), page.getInheritable("Rotate").asInteger())
        }

    /** 쪽이 바뀐 뒤 쪽 수와 [Sheet]를 맞춤. 이미 아는 쪽은 다시 읽지 않음 */
    private fun repage() {
        val old = sheets.list
        val read = keys.orEmpty().take(known.value)
        val sheetOf = read.withIndex().associate { (page, key) -> key to old[page] }
        val now = readKeys()
        val list = Array(now.size) { sheetOf[now[it]] ?: readSheet(it) }
        // 깨진 파일은 같은 쪽 객체를 두 번 쓸 수 있음. 뒤의 것에는 겹치지 않는 번호를 줌
        val used = HashSet<Int>()
        val ids = IntArray(now.size) { i -> (originals[now[i].ref] ?: -now[i].ref).takeIf(used::add) ?: (GONE + 1 + i) }
        keys = now
        lists.keys.toList().forEach(::drop)
        texts.close()
        sheets = Sheets(AtomicReferenceArray(list), ids)
        known.value = now.size
    }

    override suspend fun render(
        page: Int,
        scale: Float,
        clip: IntRect,
        target: Bitmap,
        annots: Boolean,
        keep: Boolean,
    ): AppError? {
        var entry: PageLists? = null
        try {
            withContext(engineDispatcher) {
                check(!closed) { "document closed" }
                entry = acquire(page, keep)
            }
            val lists = entry!!.let { if (annots) listOf(it.contents, it.extras) else listOf(it.contents) }
            withContext(renderDispatcher) { draw(lists, scale, clip, target) }
            return null
        } catch (e: CancellationException) {
            throw e
        } catch (e: RuntimeException) {
            return AppError.Engine(e.message)
        } finally {
            entry?.let { withContext(NonCancellable + engineDispatcher) { release(it) } }
        }
    }

    override suspend fun execute(command: DocumentCommand): AppError? =
        when (command) {
            is AnnotCommand -> (annotator.run(command) as? Outcome.Failed)?.error
            is PageCommand -> edit { changePages(command) }
        }

    override suspend fun outline(): List<OutlineItem> =
        withContext(engineDispatcher) {
            if (closed) return@withContext emptyList()
            try {
                document.outlineItems()
            } catch (_: RuntimeException) {
                emptyList()
            }
        }

    override suspend fun links(page: Int): List<PageLink> =
        withContext(engineDispatcher) {
            if (closed) return@withContext emptyList()
            try {
                document.loadPage(page).fitzUse(document::linksOn)
            } catch (_: RuntimeException) {
                emptyList()
            }
        }

    override suspend fun canAppend(): Boolean {
        var result = false
        edit { result = document.canAppend() }
        return result
    }

    override suspend fun isSigned(): Boolean {
        var result = false
        edit { result = document.countSignatures() > 0 }
        return result
    }

    override suspend fun unlock(password: String): Boolean {
        if (access.owner) return true
        edit {
            try {
                document.authenticatePassword(password)
                access = document.readAccess()
            } finally {
                // 틀린 암호는 열쇠를 망가뜨리므로 원래 암호로 되돌림
                if (access.owner) this.password = password else document.unlock(this.password)
            }
        }
        return access.owner
    }

    override suspend fun extractLeavesOut(pages: List<Int>): Boolean {
        var result = false
        edit { result = document.extractLeavesOut(pages) }
        return result
    }

    override suspend fun countMarks(): Int? {
        var result: Int? = null
        edit { result = document.countMarks() }
        return result
    }

    override suspend fun writeTail(tail: File): AppError? =
        edit {
            checkKept()
            document.saveTail(stream, tail)
        }

    override suspend fun writeCopy(
        target: File,
        security: SecurityChange?,
        smaller: Boolean,
        onWritten: (Long) -> Unit,
    ): AppError? =
        edit { job ->
            checkKept()
            check(security == null || access.changeable) { "only the owner changes the passwords" }
            document.saveCopy(stream, target, security, smaller) { written ->
                // MuPDF 저장에는 Cookie가 없으므로 취소되면 다음 쓰기에서 실패시켜 멈춤
                if (!job.isActive) throw IOException("save cancelled")
                onWritten(written)
            }
        }

    /** 연 뒤에 엔진이 문서를 다시 만들었으면 그때까지의 변경이 버려졌으므로 쓰지 않음 */
    private fun checkKept() = check(document.wasRepaired() == repaired) { "the engine rebuilt the document" }

    private suspend fun edit(block: (Job) -> Unit): AppError? =
        onEngine { job ->
            check(!closed) { "document closed" }
            block(job)
        }

    override fun trim(keep: IntRange) {
        engineDispatcher.executor.execute {
            lists.keys.filter { it !in keep }.forEach(::drop)
        }
    }

    // 아래는 모두 엔진 스레드에서만 부름. 쪽 내용과 주석·양식을 따로 담아 두고, 그리기 스레드가 쓰는 동안은 놓지 않음
    // keep이 거짓이면 새로 만든 목록을 담아 두지 않고 다 그린 뒤 놓음. 작은 쪽이 보이는 쪽 목록을 밀어내지 않게 함
    private fun acquire(
        page: Int,
        keep: Boolean,
    ): PageLists {
        val entry =
            lists[page] ?: recordLists(page).also {
                if (keep) {
                    lists[page] = it
                    while (lists.size > MAX_LISTS) drop(lists.keys.first())
                } else {
                    it.dropped = true
                }
            }
        entry.users++
        return entry
    }

    private fun release(entry: PageLists) {
        entry.users--
        if (entry.users > 0) return
        if (entry.dropped) entry.destroy() else entry.destroyStale()
    }

    private fun drop(page: Int) {
        val entry = lists.remove(page) ?: return
        entry.dropped = true
        if (entry.users == 0) entry.destroy()
    }

    /** 주석이 바뀐 쪽의 주석 목록만 다시 만듦 */
    private fun onEdited(edited: Edited) {
        if (edited.repaged) return repage()
        val page = edited.page ?: return lists.keys.toList().forEach(::drop)
        val entry = lists[page] ?: return
        try {
            entry.replaceExtras(document.loadPage(page).fitzUse(::recordExtras))
        } catch (_: RuntimeException) {
            drop(page)
        }
    }

    private fun recordExtras(page: Page): DisplayList =
        record(page.bounds) {
            page.runPageAnnots(it, Matrix.Identity(), null)
            page.runPageWidgets(it, Matrix.Identity(), null)
        }

    private fun recordLists(page: Int): PageLists =
        document.loadPage(page).fitzUse { p ->
            val contents = record(p.bounds) { p.runPageContents(it, Matrix.Identity(), null) }
            val extras =
                try {
                    recordExtras(p)
                } catch (e: RuntimeException) {
                    contents.destroy()
                    throw e
                }
            PageLists(contents, extras)
        }

    // 그리기 스레드에서 돎. 취소되면 Cookie로 멈추게 하고, 멈춘 뒤에 돌아감(그동안 target을 쓰므로)
    private suspend fun draw(
        lists: List<DisplayList>,
        scale: Float,
        clip: IntRect,
        target: Bitmap,
    ) = coroutineScope {
        val cookie = Cookie()
        val abortOnCancel =
            launch(Dispatchers.Unconfined, CoroutineStart.UNDISPATCHED) {
                try {
                    awaitCancellation()
                } finally {
                    cookie.abort()
                }
            }
        var device: AndroidDrawDevice? = null
        try {
            device = AndroidDrawDevice(target, clip.left, clip.top, 0, 0, clip.width, clip.height, true)
            val scissor = Rect(clip.left.toFloat(), clip.top.toFloat(), clip.right.toFloat(), clip.bottom.toFloat())
            val matrix = Matrix(scale)
            for (list in lists) list.run(device, matrix, scissor, cookie)
            device.close()
        } finally {
            device?.destroy()
            withContext(NonCancellable) { abortOnCancel.cancelAndJoin() }
            cookie.destroy()
        }
    }

    override fun close() {
        scope.cancel()
        // 엔진 스레드 줄 끝에 넣으므로 하던 일이 끝난 뒤에 놓음
        engineDispatcher.executor.execute {
            if (!closed) {
                closed = true
                lists.keys.toList().forEach(::drop)
                texts.close()
                document.destroy()
                stream.close()
            }
        }
    }
}
