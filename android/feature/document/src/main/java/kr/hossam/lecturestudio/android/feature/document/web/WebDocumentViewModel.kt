package kr.hossam.lecturestudio.android.feature.document.web

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kr.hossam.lecturestudio.android.core.data.files.DocumentFiles
import kr.hossam.lecturestudio.android.core.data.files.OpenedFile
import kr.hossam.lecturestudio.android.core.data.recent.RecentDocuments
import kr.hossam.lecturestudio.android.core.data.settings.AppSettings
import kr.hossam.lecturestudio.android.core.data.settings.Settings
import kr.hossam.lecturestudio.android.core.model.AppError
import kr.hossam.lecturestudio.android.core.model.DocumentKind
import kr.hossam.lecturestudio.android.core.model.Outcome
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.feature.document.TabDocument
import kr.hossam.lecturestudio.android.feature.document.classroom.DeckClass
import kr.hossam.lecturestudio.android.feature.document.output.WorkFiles
import kr.hossam.lecturestudio.android.feature.document.save.DocumentEvent
import kr.hossam.lecturestudio.android.feature.document.save.DocumentSaver
import kr.hossam.lecturestudio.android.feature.document.save.refusal
import java.io.File
import java.io.IOException

/** 찾는 중인 글과 찾은 곳 */
internal data class WebFind(
    val query: String = "",
    /** 지금 보는 찾은 곳(0부터) */
    val current: Int = 0,
    val count: Int = 0,
)

/**
 * 웹뷰로 보는 문서 하나(md, ipynb, html). 파일은 읽기만 하고 고치지 않음. 판서는 문서를 닫을 때까지만 남으므로 닫을 때 묻지 않음.
 * 화면이 뒤로 갈 때([onStop])와 문서를 닫을 때 읽던 자리를 씀
 */
class WebDocumentViewModel(
    context: Context,
    internal val uri: Uri,
    internal val kind: DocumentKind,
    private val files: DocumentFiles,
    private val recent: RecentDocuments,
    private val saver: DocumentSaver,
    private val workFiles: WorkFiles,
    private val settings: AppSettings,
    /** 탭에 열려 있는 문서들의 주소 */
    private val openUris: () -> List<String>,
    private val closeScope: CoroutineScope,
) : ViewModel(),
    TabDocument {
    /** html이 아니면 null */
    internal val html = if (kind == DocumentKind.HTML) HtmlSite(context.assets) else null
    private val canDraw = canDraw(context)
    internal val page = WebPage(context.applicationContext, PageListener(), html)
    internal val ink = WebInk(page, settings, context.resources.displayMetrics.density, viewModelScope)

    /** 수업을 강의로 저장하는 동안 이 덱에서 있던 일을 말함. html이 아니면 null */
    internal val classroom = html?.let { DeckClass(page, it) }

    internal var name by mutableStateOf("")
        private set

    /** 문서가 다 그려졌는지 */
    internal var shown by mutableStateOf(false)
        private set
    internal var error by mutableStateOf<AppError?>(null)
        private set
    internal var sideOpen by mutableStateOf(false)
        private set

    /** 닫은 알림 띠(html) */
    internal var folderHidden by mutableStateOf(false)
    internal var blockedHidden by mutableStateOf(false)

    /** 찾기 막대가 닫혀 있으면 null */
    internal var find by mutableStateOf<WebFind?>(null)
        private set

    /** PDF로 내보내는 중 */
    internal var exporting by mutableStateOf(false)
        private set
    private var exportJob: Job? = null
    private var text = ""
    override var fingerprint: String? = null
        private set

    /** 내려놓은 문서. 글은 메모리를 쓰지 않게 [file]에 둠 */
    private class Rested(
        val file: File,
        /** [WebPage.pack]이 준 것 */
        val kept: String,
    )

    // 다시 연 글을 다 읽을 때까지 남음
    private var rested: Rested? = null
    private var restJob: Job? = null

    /** 웹뷰가 죽어 다시 연 적이 있음 */
    private var restarted = false

    // 녹화하는 동안만 있음
    private var markupBefore: Boolean? = null

    private val mutableEvents = Channel<DocumentEvent>(Channel.UNLIMITED)
    internal val events: Flow<DocumentEvent> = mutableEvents.receiveAsFlow()

    init {
        classroom?.let {
            ink.watch = it
            page.onFaded = it::faded
        }
        viewModelScope.launch {
            follow(settings.all.first())
            open()
            settings.all.collect(::follow)
        }
    }

    private fun follow(next: Settings) {
        val before = ink.options
        ink.follow(next)
        if (next.reading != before.reading || !shown) page.look(next)
    }

    /** 문서의 글이 보이는 모양을 정하는 값 */
    private val Settings.reading get() = Triple(readTheme, bodyWidth, textScale)

    private suspend fun open() {
        if (html != null && !canFence(webViewVersion())) return fail(AppError.OldWebView)
        if (html == null && !canDraw) return fail(AppError.OldTextWebView)
        val opened =
            when (val outcome = withContext(Dispatchers.IO) { files.open(uri) }) {
                is Outcome.Ok -> outcome.value
                is Outcome.Failed -> return fail(outcome.error)
            }
        name = opened.displayName
        if (!read(opened)) return fail(AppError.Engine(CANNOT_READ))
        show(withContext(Dispatchers.IO) { record(opened) })
    }

    private suspend fun read(opened: OpenedFile): Boolean =
        withContext(Dispatchers.IO) {
            if (html == null) {
                text = files.readText(opened) ?: return@withContext false
            } else {
                html.open(name, files.readBytes(opened, MAX_HTML_BYTES) ?: return@withContext false)
            }
            true
        }

    private fun fail(error: AppError) {
        this.error = error
    }

    private fun show(
        place: WebPlace,
        kept: String = "null",
    ) {
        if (html != null) {
            page.showSite(place, kept)
            shown = true
            return
        }
        page.show(kind, text, place, kept) { failure ->
            if (failure == null) shown = true else fail(failure)
        }
    }

    /** 최근 목록에 넣고 읽던 자리를 돌려줌. 쪽 번호 칸에 블록의 차례(Slidev는 슬라이드 번호)가 있음. html은 옆 파일을 읽을 폴더도 정함 */
    private suspend fun record(opened: OpenedFile): WebPlace {
        val fingerprint = files.fingerprint(uri) ?: return WebPlace()
        this.fingerprint = fingerprint
        val position = recent.opened(opened, fingerprint, files.hasKeptAccess(uri), System.currentTimeMillis())
        if (html != null) {
            val picked = recent.folder(uri)?.let(files::folder)
            // 실제 파일로 열었으면 든 폴더를 묻지 않고 씀
            if (picked == null || !html.use(picked)) files.folderAround(uri)?.let(html::use)
        }
        return position?.let { WebPlace(it.page, it.offsetInPage) } ?: WebPlace()
    }

    fun onStop() = savePlace()

    private fun savePlace() {
        if (!shown) return
        val place = page.place
        closeScope.launch { recent.savePosition(uri, place.block, place.offset, zoom = 1f) }
    }

    // ---------- 탭 ----------

    override val names: Flow<String> = snapshotFlow { name }
    override val failed get() = error != null
    override val asksOnLeave get() = exporting
    override val losesMarks get() = page.canUndo || page.marksElsewhere

    /** 웹뷰를 떼면 PDF를 만들 수 없음 */
    override suspend fun awaitIdle() {
        snapshotFlow { exporting }.first { !it }
    }

    override fun leave(to: String?) {
        viewModelScope.launch {
            awaitIdle()
            mutableEvents.trySend(DocumentEvent.Leave(to))
        }
    }

    override fun onCleared() {
        savePlace()
        classroom?.close()
        page.close()
        rested?.file?.delete()
    }

    // ---------- 내려놓기 ----------

    override val canRest: Boolean
        get() {
            if (page.resting) return false
            if (failed) return true
            val busy = exporting || markupBefore != null || classroom?.active == true || page.filled
            return shown && !busy && rested == null && restJob?.isActive != true
        }

    override fun rest() {
        // 보일 문서가 없음
        if (failed) return page.rest()
        closeFind()
        restJob =
            viewModelScope.launch {
                val kept = page.pack()
                if (kept == "null") return@launch
                val file = workFiles.newFile()
                try {
                    if (!withContext(Dispatchers.IO) { put(file) }) return@launch
                    rested = Rested(file, kept)
                    text = ""
                    html?.open(name, ByteArray(0))
                    page.rest()
                } finally {
                    if (rested == null) file.delete()
                }
            }
    }

    private fun put(file: File): Boolean =
        try {
            file.writeBytes(html?.document ?: text.toByteArray())
            true
        } catch (_: IOException) {
            false
        }

    override fun wake() {
        restJob?.cancel()
        if (!page.resting) return
        page.wake()
        val rested = rested ?: return
        page.look(ink.options)
        viewModelScope.launch {
            val back = withContext(Dispatchers.IO) { take(rested.file) || readAgain() }
            this@WebDocumentViewModel.rested = null
            if (back) show(page.place, rested.kept) else fail(AppError.Engine(CANNOT_READ))
        }
    }

    private fun take(file: File): Boolean =
        try {
            val content = file.readBytes()
            if (html == null) text = content.decodeToString() else html.open(name, content)
            true
        } catch (_: IOException) {
            false
        } finally {
            file.delete()
        }

    /** 저장 공간이 모자라 시스템이 옮겨 둔 글을 지웠음 */
    private suspend fun readAgain() = (files.open(uri) as? Outcome.Ok)?.let { read(it.value) } == true

    internal fun removeFromRecent() {
        closeScope.launch { recent.remove(uri) }
    }

    // ---------- 보기 ----------

    internal fun toggleSide() {
        sideOpen = !sideOpen
    }

    /** 녹화를 시작하면 쓰던 펜을 쥐고, 끝나면 전의 모드로 돌아감 */
    internal fun record(on: Boolean) {
        if (on) {
            closeFind()
            if (markupBefore == null) markupBefore = ink.markup
            ink.showMarkup(true)
        } else {
            markupBefore?.let(ink::showMarkup)
            markupBefore = null
        }
    }

    internal fun change(next: (Settings) -> Settings) {
        viewModelScope.launch { settings.update(next) }
    }

    internal fun share() {
        mutableEvents.trySend(DocumentEvent.Share(uri))
    }

    internal fun openFind() {
        if (find == null) find = WebFind()
    }

    internal fun search(query: String) {
        find = WebFind(query)
        page.find(query)
    }

    internal fun closeFind() {
        find = null
        page.stopFinding()
    }

    /** 옆 파일을 읽을 폴더를 고름. 이 문서가 바로 든 폴더여야 함 */
    internal fun pickFolder(tree: Uri) {
        val site = html ?: return
        viewModelScope.launch {
            if (!withContext(Dispatchers.IO) { site.use(files.folder(tree)) }) return@launch say(R.string.html_folder_other)
            withContext(Dispatchers.IO) { files.keepAccess(tree, FOLDER_FLAGS) }
            recent.saveFolder(uri, tree)
            show(page.place)
        }
    }

    // ---------- PDF로 내보내기 ----------

    /** 판서를 넣은 새 PDF를 저장 창에서 고른 [target]에 씀 */
    internal fun export(target: Uri) {
        if (exporting) return
        exporting = true
        exportJob =
            viewModelScope.launch {
                files.refusal(target, uri, openUris())?.let {
                    exporting = false
                    return@launch say(it)
                }
                val file = workFiles.newFile()
                var made = false
                try {
                    made = page.printTo(file, name) && saver.saveMade(file, target)
                } finally {
                    withContext(NonCancellable) {
                        if (!made) saver.discard(target)
                        withContext(Dispatchers.IO) { file.delete() }
                    }
                    exporting = false
                    say(if (made) R.string.web_export_done else R.string.web_export_failed)
                }
            }
    }

    private fun say(text: Int) {
        mutableEvents.trySend(DocumentEvent.Say(text))
    }

    private inner class PageListener : WebPage.Listener {
        override fun onLink(href: String) {
            val scheme = Uri.parse(href).scheme?.lowercase()
            if (scheme in LINK_SCHEMES) mutableEvents.trySend(DocumentEvent.OpenLink(href)) else say(R.string.web_link_beside)
        }

        override fun onFound(
            current: Int,
            count: Int,
        ) {
            find = find?.copy(current = current, count = count)
        }

        override fun onRestarted() {
            classroom?.close()
            // 죽은 화면의 답을 기다리지 않게 함
            exportJob?.cancel()
            restJob?.cancel()
            // 내려놓았던 글을 읽는 중이면 다 읽은 뒤에 보임([wake])
            if (rested != null) return page.look(ink.options)
            // 글을 그리다 죽었으면 다시 해도 같으므로 열 수 없다고 알림
            // html은 다 그렸는지 알 수 없으므로 두 번째부터 그렇게 봄
            if (!shown || (html != null && restarted)) return fail(AppError.Engine("the web view is gone"))
            restarted = true
            find = null
            page.look(ink.options)
            show(page.place)
            say(R.string.web_restarted)
        }
    }

    private companion object {
        val LINK_SCHEMES = setOf("http", "https", "mailto")

        const val CANNOT_READ = "cannot read the text"

        /** 글꼴과 그림까지 한 파일에 넣은 Slidev 덱도 열 수 있는 크기 */
        const val MAX_HTML_BYTES = 64L * 1024 * 1024
        const val FOLDER_FLAGS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
    }
}
