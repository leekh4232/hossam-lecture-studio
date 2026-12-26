package kr.hossam.lecturestudio.android.feature.document

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kr.hossam.lecturestudio.android.core.data.bookmark.Bookmark
import kr.hossam.lecturestudio.android.core.data.bookmark.Bookmarks
import kr.hossam.lecturestudio.android.core.data.draft.Draft
import kr.hossam.lecturestudio.android.core.data.draft.Drafts
import kr.hossam.lecturestudio.android.core.data.files.COPY_FOLDER
import kr.hossam.lecturestudio.android.core.data.files.DocumentFiles
import kr.hossam.lecturestudio.android.core.data.files.OpenedFile
import kr.hossam.lecturestudio.android.core.data.files.Place
import kr.hossam.lecturestudio.android.core.data.files.SharedStorage
import kr.hossam.lecturestudio.android.core.data.recent.RecentDocuments
import kr.hossam.lecturestudio.android.core.data.recent.Thumbnails
import kr.hossam.lecturestudio.android.core.data.save.Recovered
import kr.hossam.lecturestudio.android.core.data.settings.AppSettings
import kr.hossam.lecturestudio.android.core.data.settings.Settings
import kr.hossam.lecturestudio.android.core.data.signature.Signatures
import kr.hossam.lecturestudio.android.core.model.AppError
import kr.hossam.lecturestudio.android.core.model.FloatRect
import kr.hossam.lecturestudio.android.core.model.NotePage
import kr.hossam.lecturestudio.android.core.model.Outcome
import kr.hossam.lecturestudio.android.core.model.PageLayout
import kr.hossam.lecturestudio.android.core.model.PagePosition
import kr.hossam.lecturestudio.android.core.model.Pt
import kr.hossam.lecturestudio.android.core.model.ReadTheme
import kr.hossam.lecturestudio.android.core.model.contains
import kr.hossam.lecturestudio.android.core.ui.ClassRefused
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.engine.api.Access
import kr.hossam.lecturestudio.android.engine.api.AnnotCommand
import kr.hossam.lecturestudio.android.engine.api.DocumentCommand
import kr.hossam.lecturestudio.android.engine.api.DocumentEngine
import kr.hossam.lecturestudio.android.engine.api.EditableDocument
import kr.hossam.lecturestudio.android.engine.api.InsertCheck
import kr.hossam.lecturestudio.android.engine.api.LinkTarget
import kr.hossam.lecturestudio.android.engine.api.OpenDocument
import kr.hossam.lecturestudio.android.engine.api.OpenProgress
import kr.hossam.lecturestudio.android.engine.api.OpenResult
import kr.hossam.lecturestudio.android.engine.api.OpenSource
import kr.hossam.lecturestudio.android.engine.api.OutlineItem
import kr.hossam.lecturestudio.android.engine.api.PageCommand
import kr.hossam.lecturestudio.android.engine.api.Permission
import kr.hossam.lecturestudio.android.engine.api.SecurityChange
import kr.hossam.lecturestudio.android.engine.api.changeCount
import kr.hossam.lecturestudio.android.engine.api.decodeCommand
import kr.hossam.lecturestudio.android.engine.api.encode
import kr.hossam.lecturestudio.android.engine.api.lockedAfter
import kr.hossam.lecturestudio.android.engine.api.passwordAfter
import kr.hossam.lecturestudio.android.feature.document.classroom.FiledInk
import kr.hossam.lecturestudio.android.feature.document.classroom.PdfClass
import kr.hossam.lecturestudio.android.feature.document.classroom.isWritten
import kr.hossam.lecturestudio.android.feature.document.ink.InkSession
import kr.hossam.lecturestudio.android.feature.document.organize.InsertRequest
import kr.hossam.lecturestudio.android.feature.document.organize.PageOrganizer
import kr.hossam.lecturestudio.android.feature.document.output.Captures
import kr.hossam.lecturestudio.android.feature.document.output.WorkFiles
import kr.hossam.lecturestudio.android.feature.document.output.captureScale
import kr.hossam.lecturestudio.android.feature.document.output.drawArea
import kr.hossam.lecturestudio.android.feature.document.output.savedPercent
import kr.hossam.lecturestudio.android.feature.document.reader.PageCanvasState
import kr.hossam.lecturestudio.android.feature.document.reader.drawPage
import kr.hossam.lecturestudio.android.feature.document.save.DocumentEvent
import kr.hossam.lecturestudio.android.feature.document.save.DocumentSaver
import kr.hossam.lecturestudio.android.feature.document.save.SaveDialog
import kr.hossam.lecturestudio.android.feature.document.save.SaveResult
import kr.hossam.lecturestudio.android.feature.document.save.SaveStep
import kr.hossam.lecturestudio.android.feature.document.save.Saving
import kr.hossam.lecturestudio.android.feature.document.save.refusal
import kr.hossam.lecturestudio.android.feature.document.save.withPdfExtension
import kr.hossam.lecturestudio.android.feature.document.search.SearchSession
import kr.hossam.lecturestudio.android.feature.document.side.SideTab
import kr.hossam.lecturestudio.android.feature.document.side.indexAt
import java.io.File
import java.io.IOException

/** 문서 화면 상태(ARCHITECTURE 「상태 모델」의 일부) */
data class DocumentUiState(
    val load: DocumentLoad = DocumentLoad.Opening(),
    /** 파일을 열기 전이나 열지 못했으면 null */
    val file: FileInfo? = null,
    /** 옆 칸(S7~S9) */
    val sideOpen: Boolean = false,
    val sideTab: SideTab = SideTab.THUMBS,
    /** 문서의 목차. 읽기 전이면 null */
    val outline: List<OutlineItem>? = null,
    /** 쪽 차례로 */
    val bookmarks: List<Bookmark> = emptyList(),
    val theme: ReadTheme = ReadTheme.LIGHT,
    /** 문서에 한 변경 가운데 저장하지 않은 수 */
    val changes: Int = 0,
    val saving: Saving? = null,
    val dialog: SaveDialog? = null,
    /** 끼워 넣을 PDF의 암호를 묻는 중 */
    val insert: InsertRequest? = null,
    val access: Access = Access(),
    /** 다음에 저장할 때 바꿀 암호와 권한 */
    val security: SecurityChange? = null,
    /** 권한 제한 띠를 닫았는지 */
    val limitsHidden: Boolean = false,
    /** 영역 캡처할 곳을 고르는 중 */
    val capturing: Boolean = false,
) {
    /** 저장하지 않은 변경 수. 암호와 권한을 바꾸는 것도 하나로 침 */
    val unsaved get() = changes + (if (security == null) 0 else 1)
}

sealed interface DocumentLoad {
    /** 엔진이 읽은 바이트의 파일 크기 대비 [percent](0~100) */
    data class Opening(
        val percent: Int = 0,
    ) : DocumentLoad

    /** 암호 창(S24). [wrong]은 앞서 넣은 암호가 틀림, [checking]은 넣은 암호로 여는 중 */
    data class NeedsPassword(
        val wrong: Boolean = false,
        val checking: Boolean = false,
    ) : DocumentLoad

    /** 저장하지 않은 변경을 임시 보관한 문서(S22). 그 뒤에 파일이 바뀌었으면 [restorable]이 거짓 */
    data class DraftFound(
        val savedAt: Long,
        val changes: Int,
        val restorable: Boolean,
        /** 보관한 자리. 이 파일의 자리이거나 이 파일이 옮겨 온 것이 분명하면 null */
        val from: String? = null,
    ) : DocumentLoad

    /** 열 수 없음(S25). [repairable]이면 엔진이 고쳐서 연 문서가 있고 「고쳐서 열기」로 보여 줌 */
    data class Failed(
        val error: AppError,
        val repairable: Boolean = false,
    ) : DocumentLoad

    /** [canvas], [ink], [search]는 ViewModel이 들고 있어 회전해도 읽던 자리와 고른 도구, 찾던 것을 지킴. [reopened]는 저장한 뒤 같은 문서를 다시 열었거나 쪽을 바꾼 것 */
    data class Ready(
        val document: OpenDocument,
        val canvas: PageCanvasState,
        val ink: InkSession,
        val search: SearchSession,
        val reopened: Boolean = false,
    ) : DocumentLoad
}

/** 사람이 읽을 [place]의 이름. 문서 제공자의 주소는 저장소 이름 뒤의 경로 */
private fun placeName(place: Uri) =
    if (place.scheme == ContentResolver.SCHEME_FILE) place.path.orEmpty() else place.lastPathSegment.orEmpty().substringAfter(':')

data class FileInfo(
    val displayName: String,
    val size: Long,
    val writable: Boolean,
)

/**
 * 연 문서 하나. 열 때 최근 목록에 넣고 저장해 둔 읽던 자리에서 보여 줌. 암호를 물으면 같은 설명자로 다시 엶.
 * 화면이 뒤로 갈 때([onStop])와 문서를 닫을 때 읽던 자리와 작은 그림을 씀.
 * 닫는 일은 [closeScope](앱 수명)에서 하므로 ViewModel이 사라진 뒤에도 끝까지 함
 */
class DocumentViewModel(
    uri: Uri,
    private val files: DocumentFiles,
    private val storage: SharedStorage,
    private val recent: RecentDocuments,
    private val thumbnails: Thumbnails,
    private val engine: DocumentEngine,
    private val saver: DocumentSaver,
    private val workFiles: WorkFiles,
    private val captures: Captures,
    private val drafts: Drafts,
    private val bookmarks: Bookmarks,
    private val settings: AppSettings,
    private val signatures: Signatures,
    /** 탭에 열려 있는 문서들의 주소 */
    private val openUris: () -> List<String>,
    private val closeScope: CoroutineScope,
    /** 새로 만든 노트라 처음부터 「메모·펜」으로 엶 */
    private val startsWriting: Boolean = false,
) : ViewModel(),
    TabDocument {
    private val mutableState = MutableStateFlow(DocumentUiState())
    val state: StateFlow<DocumentUiState> = mutableState.asStateFlow()

    // 다른 앱이 넘겨준 주소로 열었다가 실제 파일을 찾거나([useOriginal]) 새 파일에 저장하면([follow]) 그 파일의 주소로 바뀜
    private val address = MutableStateFlow(uri)
    private var uri by address::value

    // 권한이 있는데도 실제 파일을 찾지 못함. 큰 파일을 거듭 견주지 않게 함
    private var noOriginal = false
    private var file: OpenedFile? = null
    private var document: OpenDocument? = null
    private var ink: InkSession? = null

    // 저장한 뒤 다시 열 때 씀. 권한을 풀었으면 소유자 암호. 어디에도 적지 않고 문서를 닫으면 함께 사라짐
    private var password: String? = null

    // [uri]의 파일을 열 때 암호를 묻는지
    private var locked = false

    // 연 때의 파일 지문. 저장하기 전에 다른 앱이 파일을 바꿨는지 볼 때 씀
    override var fingerprint: String? = null
        private set

    // 연 뒤에 원래 자리의 파일이 없어져 열어 둔 것으로 이어 가는 중
    private var gone = false

    // 임시 보관의 이름([Draft.key]). 아직 보관하지 않았어도 지문을 알면 있음
    private var draftKey: String? = null
        set(value) {
            // 열려 있는 동안 설정의 「임시 보관본 모두 지우기」가 이 문서의 것은 남기게 함
            value?.let(drafts::hold)
            field?.let(drafts::release)
            field = value
        }

    // 설정 화면의 값. 문서를 연 채로 설정에 다녀와도 바로 따름
    private var options = Settings()

    // 연 때의 읽던 자리. 처음 여는 문서면 null
    private var readingPosition: PagePosition? = null
    private var watchingBookmarks: Job? = null
    private var readingOutline: Job? = null

    // 앱 안에 적어 둔 북마크와, 저장하지 않은 새 쪽이라 아직 적지 못한 북마크. 쪽은 모두 [OpenDocument.pageId]
    private var savedBookmarks = emptyList<Bookmark>()
    private var newBookmarks = emptyList<Bookmark>()
    internal val organizer = PageOrganizer()

    // 저장하지 않은 변경. 한 차례대로
    private val commands = mutableListOf<DocumentCommand>()
    private var draftStopped = false

    // 묻고 있는 보관본이 지금 볼 수 없는 자리의 것이면 그 줄. 이 파일의 것이 아닐 수 있음
    private var borrowed: Draft? = null

    // 임시 보관에서 되살린 변경이 [commands]에 있음
    private var restored = false
    private var saveJob: Job? = null

    /** 수업을 강의로 저장하는 동안 이 문서에서 있던 일을 말함 */
    internal val classroom = PdfClass(viewModelScope, { file?.displayName.orEmpty() }, ::copyForClass)

    private val mutableEvents = Channel<DocumentEvent>(Channel.UNLIMITED)
    val events: Flow<DocumentEvent> = mutableEvents.receiveAsFlow()

    init {
        viewModelScope.launch {
            follow(settings.all.first())
            open()
        }
        viewModelScope.launch { settings.all.collect(::follow) }
    }

    private fun follow(next: Settings) {
        val before = options
        options = next
        mutableState.update { it.copy(theme = next.readTheme) }
        ink?.follow(next)
        if (before.drafts && !next.drafts) dropLog()
    }

    /** 임시 보관을 껐음. 이 문서의 기록도 지우고, 다시 켜면 다음에 저장한 뒤부터 보관함 */
    private fun dropLog() {
        if (commands.isNotEmpty()) draftStopped = true
        val key = draftKey ?: return
        closeScope.launch(start = CoroutineStart.UNDISPATCHED) { drafts.deleteLog(key) }
    }

    private suspend fun open() {
        val place = uri.toString()
        val recovered = saver.recover(uri) { origin -> drafts.lastKept(place, origin) { hasCopyAt(it, origin) } }
        if (recovered == Recovered.Finished) {
            // 보관한 변경은 이어서 끝낸 저장에 다 들어 있음
            drafts.deleteAt(place)
            say(R.string.save_recovered)
        }
        val opened =
            when (val outcome = withContext(Dispatchers.IO) { files.open(uri) }) {
                is Outcome.Ok -> outcome.value
                is Outcome.Failed -> return setLoad(DocumentLoad.Failed(outcome.error))
            }
        if (recovered == Recovered.PutBack) drafts.touch(place, opened.lastModified)
        file = opened
        mutableState.update {
            it.copy(file = FileInfo(opened.displayName, opened.size, opened.writable), load = DocumentLoad.Opening())
        }
        openWith(opened, password = null)
    }

    private suspend fun openWith(
        opened: OpenedFile,
        password: String?,
    ) {
        val result = engine.open(OpenSource(opened.descriptor), password, ::onProgress)
        if (result is OpenResult.Opened) {
            document = result.document
            this.password = password
            locked = password != null
        }
        val next = loadAfterOpen(result)
        when {
            next != null -> setLoad(next)
            result is OpenResult.Opened -> show(opened, result.document)
        }
    }

    private suspend fun show(
        opened: OpenedFile,
        document: OpenDocument,
    ) {
        readingPosition = withContext(Dispatchers.IO) { record(opened) }
        try {
            findDraft(opened, document)?.let { return setLoad(it) }
            // 모두 실행 취소하고 닫은 문서의 기록은 되살릴 것이 없음
            draftKey?.let { drafts.empty(it) }
            drafts.sweep()
        } catch (_: IOException) {
            leaveUnread()
        }
        ready(document, readingPosition)
    }

    /** 이 파일에 되살릴 변경이 남아 있으면 물을 것. 읽지 못하면 [IOException] */
    private suspend fun findDraft(
        opened: OpenedFile,
        document: OpenDocument,
    ): DocumentLoad.DraftFound? {
        val fingerprint = fingerprint ?: return null
        val draft = drafts.find(fingerprint, uri.toString(), opened.lastModified) { hasCopyAt(it, fingerprint) } ?: return null
        val changes = drafts.read(draft.key).map(::decodeCommand).changeCount()
        val from = draft.uri?.let(Uri::parse)?.takeIf { withContext(Dispatchers.IO) { files.compare(uri, it) } == Place.Unseen }
        if (from == null) draftKey = draft.key
        if (changes == 0) return null
        borrowed = draft.takeIf { from != null }
        val restorable = draft.sameTime(opened.lastModified) && document is EditableDocument
        return DocumentLoad.DraftFound(draft.savedAt, changes, restorable, from?.let(::placeName))
    }

    /** 임시 보관본을 읽지 못함. 남은 것이 있을 수 있으므로 지우지 않고, 저장할 때까지 새로 적지도 않음 */
    private fun leaveUnread() {
        draftKey = fingerprint?.let(Draft::newKey)
        draftStopped = true
        say(R.string.save_draft_unread)
    }

    /** [place]에 지문이 [fingerprint]로 같은 다른 파일이 그대로 있는지 */
    private suspend fun hasCopyAt(
        place: String,
        fingerprint: String?,
    ): Boolean =
        withContext(Dispatchers.IO) {
            val other = Uri.parse(place)
            files.isOther(uri, other) && files.fingerprint(other) == fingerprint
        }

    private fun ready(
        document: OpenDocument,
        position: PagePosition?,
        reopened: Boolean = false,
    ) {
        organizer.follow(List(document.pageCount, document::pageId))
        val canvas = PageCanvasState(position, options.layout)
        val session =
            InkSession(
                document.annotator,
                document.textSelector,
                canvas,
                settings,
                options,
                signatures,
                viewModelScope,
                ::onDocumentChanged,
                onRepaged = { repaged() },
                onDenied = ::deny,
                onBlank = { page, at -> followLink(document, canvas, page, at) },
            )
        ink?.let {
            session.continueFrom(it)
            canvas.continueFrom(it.canvas)
        }
        session.watch = classroom
        ink = session
        classroom.follow(document, canvas)
        val search = SearchSession(document.textSelector, canvas, document.pageCount, viewModelScope)
        mutableState.update { it.copy(access = document.access) }
        setLoad(DocumentLoad.Ready(document, canvas, session, search, reopened))
        if (startsWriting && !reopened) session.showMarkup(true)
        showBookmarks()
        readingOutline?.cancel()
        readingOutline =
            viewModelScope.launch {
                // 첫 쪽부터 보인 뒤에 읽음
                snapshotFlow { canvas.drawn }.first { it }
                val outline = document.outline()
                mutableState.update { it.copy(outline = outline) }
            }
    }

    private suspend fun followLink(
        document: OpenDocument,
        canvas: PageCanvasState,
        page: Int,
        at: Pt,
    ) {
        when (val target = document.links(page).lastOrNull { it.area.contains(at) }?.target) {
            is LinkTarget.Place -> canvas.jumpTo(target.page, target.y)
            is LinkTarget.Web -> mutableEvents.trySend(DocumentEvent.OpenLink(target.uri))
            null -> Unit
        }
    }

    /** S22 「되살리기」. 기록한 명령을 차례로 다시 실행함. 도중에 막히면 그때까지 되살린 상태로 엶 */
    fun restoreDraft() =
        leaveDraft { document, key ->
            borrowed?.let { drafts.copy(it, it.copy(key = key, uri = uri.toString(), lastModified = file?.lastModified)) }
            replay(document as EditableDocument, drafts.read(key).map(::decodeCommand))
            restored = true
        }

    /** S22 「버리기」. 다른 자리에 있을 수 있는 파일의 보관본은 지우지 않음 */
    fun dropDraft() =
        leaveDraft { _, key ->
            if (borrowed == null) {
                drafts.delete(key)
                saver.forget(uri)
            } else {
                fingerprint?.let { drafts.refuse(key, it, uri.toString()) }
            }
        }

    private fun leaveDraft(block: suspend (OpenDocument, String) -> Unit) {
        val document = document ?: return
        val key = draftKey ?: return
        if (state.value.load !is DocumentLoad.DraftFound) return
        setLoad(DocumentLoad.Opening(percent = 100))
        viewModelScope.launch {
            try {
                block(document, key)
            } catch (_: IOException) {
                leaveUnread()
            }
            // 읽던 자리는 파일의 쪽 번호로 적혀 있음
            ready(document, readingPosition?.let { document.placeOf(it.page, it) })
        }
    }

    /** [list]를 차례로 실행하고 [commands]에 담음. 모르는 명령(null)이나 실패에서 멈춤. [sameFile]은 명령을 기록한 때와 같은 내용인지 */
    private suspend fun replay(
        document: EditableDocument,
        list: List<DocumentCommand?>,
        sameFile: Boolean = true,
    ) {
        commands.clear()
        for (command in list) {
            if (command == null || document.execute(command) != null) {
                // 실패한 줄 뒤에 이어 적으면 다음에도 거기서 멈추므로 기록을 되살린 것까지만 남김.
                // 내용이 바뀐 파일에서 막힌 것이면 원래 파일에서 되살릴 수 있으므로 기록을 그대로 두고 더 적지 않음
                if (sameFile) draftKey?.let { drafts.cut(it, commands.size) } else draftStopped = true
                say(R.string.save_restore_partly)
                break
            }
            commands += command
        }
        countChanges()
    }

    /** 엔진이 [command]를 실행한 뒤 부름. 「변경 있음」으로 바꾸고 임시 보관함 */
    fun onDocumentChanged(command: DocumentCommand) {
        commands += command
        countChanges()
        keepDraft(command)
    }

    private fun countChanges() = mutableState.update { it.copy(changes = commands.changeCount()) }

    /** 암호 걸린 문서는 기록에 글이 그대로 남으므로 보관하지 않음(DESIGN 「보안」) */
    private fun keepDraft(command: DocumentCommand) {
        val fingerprint = fingerprint
        val key = draftKey
        // 꺼 둔 동안의 변경이 빠진 기록은 되살릴 수 없으므로 다시 켜도 저장할 때까지 적지 않음
        if (!options.drafts) draftStopped = true
        if (password != null || fingerprint == null || key == null || draftStopped) return
        // 끼워 넣은 PDF의 암호를 적지 않으므로 되살릴 수 없음
        if (command is PageCommand.Insert && command.password != null) return stopDraft()
        val draft = Draft(key, fingerprint, uri.toString(), file?.lastModified, System.currentTimeMillis())
        // 바로 시작해야 부른 차례대로 적힘
        closeScope.launch(start = CoroutineStart.UNDISPATCHED) {
            if (!drafts.append(draft, command.encode()) && !draftStopped) stopDraft()
        }
    }

    private fun stopDraft() {
        draftStopped = true
        say(R.string.save_draft_stopped)
    }

    private fun say(text: Int) {
        mutableEvents.trySend(DocumentEvent.Say(text))
    }

    // ---------- 암호와 권한 ----------

    /** 할 수 있는 일인지. 문서가 막았으면 까닭과 「소유자 암호로 풀기」를 알림 */
    internal fun permit(permission: Permission): Boolean {
        val allowed = state.value.access.allows(permission)
        if (!allowed) deny(permission)
        return allowed
    }

    private fun deny(permission: Permission) {
        mutableEvents.trySend(DocumentEvent.Denied(permission))
    }

    internal fun hideLimits() = mutableState.update { it.copy(limitsHidden = true) }

    internal fun askOwner() = showDialog(SaveDialog.Unlock())

    /** 소유자 암호 창에서 「권한 풀기」. 문서를 닫을 때까지 풀림 */
    internal fun unlock(password: String) {
        val dialog = state.value.dialog as? SaveDialog.Unlock ?: return
        val document = document as? EditableDocument ?: return
        viewModelScope.launch {
            if (!document.unlock(password)) return@launch showDialog(dialog.copy(wrong = true))
            // 풀어야 할 수 있는 변경은 암호 없이 되살릴 수 없으므로 이제부터 임시 보관하지 않음([keepDraft])
            say(if (this@DocumentViewModel.password == null) R.string.lock_lifted_no_draft else R.string.lock_lifted)
            this@DocumentViewModel.password = password
            mutableState.update { it.copy(access = document.access, dialog = dialog.then) }
        }
    }

    /** 「암호와 권한…」. 소유자만 바꿀 수 있으므로 아니면 소유자 암호부터 물음 */
    internal fun askSecurity(back: SaveDialog? = null) {
        val dialog = SaveDialog.Security(back)
        showDialog(if (state.value.access.changeable) dialog else SaveDialog.Unlock(then = dialog))
    }

    /** 다음에 저장할 때 암호와 권한을 [change]대로 바꿈. null이면 바꾸려던 것을 그만둠 */
    internal fun secure(change: SecurityChange?) {
        mutableState.update { it.copy(security = change) }
        closeDialog()
        when (change) {
            null -> Unit
            SecurityChange.Remove -> say(R.string.lock_will_remove)
            is SecurityChange.Lock -> say(R.string.lock_will_set)
        }
    }

    // ---------- 쪽 정리 ----------

    /** 「쪽」 모드로 가거나 나옴 */
    internal fun organize(on: Boolean) {
        val load = state.value.load as? DocumentLoad.Ready ?: return
        capture(false)
        if (on) {
            load.ink.showMarkup(false)
            load.search.close()
        }
        organizer.show(on)
    }

    /** [at] 자리에 빈 쪽을 넣음. [show]면 그 쪽을 봄 */
    internal fun addBlankPage(
        at: Int,
        show: Boolean = false,
    ) = changePages(PageCommand.Blank(at), goTo = at.takeIf { show })

    /** 노트를 고르는 창의 처음 값 */
    internal val noteStyle get() = options.note

    /** [at] 자리에 넣을 노트를 고르는 창을 띄움 */
    internal fun askNote(at: Int) {
        if (permit(Permission.ASSEMBLE)) showDialog(SaveDialog.Note(at))
    }

    /** [at] 자리에 [page]를 넣고 그 쪽을 봄 */
    internal fun addNote(
        at: Int,
        page: NotePage,
    ) {
        viewModelScope.launch { settings.update { it.copy(note = page.style) } }
        changePages(PageCommand.Note(at, page), goTo = at)
    }

    internal fun rotatePages(pages: List<Int>) = changePages(PageCommand.Rotate(pages))

    internal fun movePages(
        pages: List<Int>,
        at: Int,
    ) {
        val move = PageCommand.Move(pages, at)
        if (move.moves) changePages(move) else organizer.forget()
    }

    internal fun deletePages(pages: List<Int>) {
        if (pages.size >= organizer.ids.size) {
            say(R.string.pages_keep_one)
            return
        }
        changePages(PageCommand.Delete(pages)) { mutableEvents.trySend(DocumentEvent.PagesDeleted(pages.size)) }
    }

    /** 쪽을 지운 알림의 「실행 취소」. 그 뒤에 다른 일을 했으면 그 일을 되돌리게 되므로 하지 않음 */
    internal fun undoDelete() {
        if (commands.lastOrNull() is PageCommand.Delete) ink?.undo()
    }

    private fun changePages(
        command: PageCommand,
        goTo: Int? = null,
        onDone: () -> Unit = {},
    ) {
        if (!permit(Permission.ASSEMBLE)) return
        val before = organizer.ids
        exclusively {
            // 앞서 보낸 실행 취소가 쪽을 바꿨으면 [command]의 쪽 번호가 틀림
            if (organizer.ids === before && runPages(command, goTo)) onDone()
        }
    }

    private suspend fun runPages(
        command: PageCommand,
        goTo: Int? = null,
    ): Boolean {
        if ((document as? EditableDocument)?.execute(command) != null) {
            say(R.string.pages_failed)
            return false
        }
        onDocumentChanged(command)
        repaged(goTo)
        return true
    }

    /** 문서의 쪽이 바뀐 뒤 화면을 맞춤. 보던 쪽을 따라가고, 찾은 곳은 옛 쪽 번호라 찾기를 닫음 */
    private fun repaged(goTo: Int? = null) {
        val document = document ?: return
        val load = state.value.load as? DocumentLoad.Ready ?: return
        val before = load.canvas.position
        val position =
            when {
                goTo != null -> before.copy(page = goTo, offsetInPage = 0f)
                else -> document.placeOf(organizer.ids.getOrNull(before.page), before)
            }
        load.search.close()
        ready(document, position, reopened = true)
    }

    /** 고른 PDF [source]를 앱 안에 베껴 [PageOrganizer.insertAt] 자리에 끼워 넣음 */
    internal fun insertPages(source: Uri) {
        // 고르는 동안 앱이 다시 켜져 넣을 자리를 잊었음
        val at = organizer.insertAt ?: return say(R.string.pages_insert_late)
        val key = draftKey ?: return say(R.string.pages_failed)
        exclusively {
            val file = drafts.newFile(key)
            val name = withContext(Dispatchers.IO) { files.copyInto(file, source) }
            if (name == null) {
                dropCopy(file)
                say(R.string.pages_insert_broken)
            } else {
                tryInsert(InsertRequest(at, file, name), password = null)
            }
        }
    }

    /** 끼워 넣을 PDF의 암호 창에서 「넣기」 */
    internal fun submitInsertPassword(password: String) {
        val request = state.value.insert ?: return
        exclusively { tryInsert(request, password) }
    }

    internal fun cancelInsert() {
        val request = state.value.insert ?: return
        // 넣은 암호를 보는 중에는 사본을 지우지 않음
        if (state.value.saving != null) return
        mutableState.update { it.copy(insert = null) }
        viewModelScope.launch { dropCopy(request.file) }
    }

    private suspend fun tryInsert(
        request: InsertRequest,
        password: String?,
    ) {
        val check = engine.checkInsert(request.file, password)
        val owner = check == InsertCheck.NeedsOwner
        val next =
            when (check) {
                InsertCheck.NeedsPassword, InsertCheck.NeedsOwner ->
                    request.copy(owner = owner, wrong = password != null && request.owner == owner)
                else -> null
            }
        mutableState.update { it.copy(insert = next) }
        when (check) {
            is InsertCheck.Ready -> {
                val command = PageCommand.Insert(request.at, request.file.path, password.takeIf { check.locked })
                when {
                    !runPages(command) -> dropCopy(request.file)
                    check.leavesOut -> say(R.string.pages_insert_left_out)
                }
            }
            InsertCheck.Broken -> {
                dropCopy(request.file)
                say(R.string.pages_insert_broken)
            }
            else -> Unit
        }
    }

    private suspend fun dropCopy(file: File) = withContext(Dispatchers.IO) { file.delete() }

    /** 고른 쪽만 새 파일 [target]에 저장. 문서와 고른 쪽은 그대로 둠 */
    internal fun extractPages(target: Uri) {
        val pages = organizer.picked
        toNewFile(target) {
            val document = document as? EditableDocument
            if (document == null || pages.isEmpty()) return@toNewFile dropPicked(target)
            val position = position
            val leavesOut = document.extractLeavesOut(pages)
            val saved = saver.extract(document, pages, target, password, ::onStep)
            reopen(position)
            say(
                when {
                    !saved -> R.string.save_failed
                    leavesOut -> R.string.pages_extracted_left_out
                    else -> R.string.pages_extracted
                },
            )
        }
    }

    // ---------- 발표 모드(S30) ----------

    /** [forRecord]는 녹화를 시작하며 켜는지 */
    internal fun present(
        on: Boolean,
        forRecord: Boolean = false,
    ) {
        val load = state.value.load as? DocumentLoad.Ready ?: return
        capture(false)
        if (on) {
            load.search.close()
            if (organizer.on) organize(false)
            load.ink.startPresenting(forRecord)
        } else {
            load.ink.stopPresenting()
        }
    }

    // ---------- 내보내기 ----------

    /** 「인쇄…」(S34) */
    internal fun askPrint() {
        if (permit(Permission.PRINT)) showDialog(SaveDialog.Print)
    }

    /** [pages]를 인쇄할 파일을 만들어 안드로이드 인쇄 화면으로 넘김. 저장하지 않은 변경도 들어감 */
    internal fun print(
        pages: List<Int>,
        marks: Boolean,
    ) = exclusively(R.string.print_progress) {
        val document = document as? EditableDocument ?: return@exclusively
        val position = position
        val target = workFiles.newFile()
        val made = saver.print(document, pages, marks, target, password, ::onStep)
        reopen(position)
        val event =
            if (made) {
                DocumentEvent.Print(target, file?.displayName.orEmpty(), pages.size)
            } else {
                DocumentEvent.Say(R.string.print_failed)
            }
        mutableEvents.trySend(event)
    }

    /** 「파일 크기 줄이기…」(S33). 줄인 파일을 앱 안에 만들어 크기를 견주고, 줄었을 때만 저장할 곳을 물음 */
    internal fun compress() =
        exclusively(R.string.zip_progress) {
            val document = document as? EditableDocument ?: return@exclusively
            val position = position
            val from = file?.size ?: 0
            val signed = document.isSigned()
            val target = workFiles.newFile()
            val made = saver.compress(document, target, password, ::onStep)
            reopen(position)
            val to = target.length()
            when {
                !made -> say(R.string.zip_failed)
                savedPercent(from, to) > 0 -> showDialog(SaveDialog.Compressed(target, from, to, signed))
                else -> {
                    dropCopy(target)
                    say(R.string.zip_no_gain)
                }
            }
        }

    /** 줄인 파일을 새 파일 [target]에 저장. 문서는 원래 파일을 계속 따름 */
    internal fun saveCompressed(target: Uri) {
        val made = (state.value.dialog as? SaveDialog.Compressed)?.file
        toNewFile(target, R.string.zip_progress) {
            if (made == null) return@toNewFile dropPicked(target)
            val saved = saver.saveMade(made, target)
            dropCopy(made)
            say(if (saved) R.string.save_copy_done else R.string.zip_failed)
        }
    }

    internal fun dropCompressed() {
        val made = (state.value.dialog as? SaveDialog.Compressed)?.file ?: return
        closeDialog()
        viewModelScope.launch { dropCopy(made) }
    }

    /** 「영역 캡처」. 켜면 쪽 위에서 영역을 고르게 함. 글 복사를 막은 문서에서는 하지 않음 */
    internal fun capture(on: Boolean) {
        if (on && !permit(Permission.COPY)) return
        if (on) ink?.letGo()
        mutableState.update { it.copy(capturing = on) }
    }

    /** 고른 영역을 PNG로 만들고 보낼 곳을 물음 */
    internal fun takeCapture(
        page: Int,
        area: FloatRect,
    ) {
        capture(false)
        val load = state.value.load as? DocumentLoad.Ready ?: return
        val scale = captureScale(area, load.canvas.pxPerPt)
        viewModelScope.launch {
            // 방금 그은 선도 들어가게 함
            load.ink.settle()
            val bitmap = drawArea(load.document, page, area, scale)
            val file = bitmap?.let { withContext(Dispatchers.IO) { captures.save(it) } }
            bitmap?.recycle()
            if (file == null) say(R.string.capture_failed) else showDialog(SaveDialog.Captured(file))
        }
    }

    /** 「공유」. 파일에는 저장한 것만 들어 있으므로 저장하지 않은 변경이 있으면 먼저 알림 */
    internal fun askShare() {
        viewModelScope.launch {
            // 저장하는 중에는 파일이 반쯤 쓰여 있을 수 있음
            state.first { it.saving == null }
            ink?.settle()
            if (state.value.unsaved > 0) showDialog(SaveDialog.Share) else share()
        }
    }

    internal fun share() {
        closeDialog()
        mutableEvents.trySend(DocumentEvent.Share(uri))
    }

    // ---------- 수업을 강의로 저장하기 ----------

    /**
     * 지금 문서를 [target]에 씀. 저장하지 않은 판서는 강의의 획이 되므로 빼고, 원래 파일에 있던 판서를 돌려줌.
     * 보던 문서는 건드리지 않게 파일을 하나 더 열어 같은 변경을 다시 함
     */
    private suspend fun copyForClass(target: File): FiledInk {
        state.first { it.saving == null }
        ink?.settle()
        if (changedOutside()) throw ClassRefused(R.string.class_changed)
        val opened =
            (withContext(Dispatchers.IO) { files.open(uri) } as? Outcome.Ok)?.value ?: throw IOException("cannot open the document")
        return opened.use {
            when (val result = engine.open(OpenSource(it.descriptor), password = null) {}) {
                is OpenResult.Opened -> result.document.use { fresh -> copyForClass(fresh as EditableDocument, target) }
                OpenResult.NeedsPassword -> throw ClassRefused(R.string.class_locked)
                is OpenResult.Failed -> throw IOException("cannot open the document")
            }
        }
    }

    private suspend fun copyForClass(
        fresh: EditableDocument,
        target: File,
    ): FiledInk {
        val filed = FiledInk.of(fresh)
        if (commands.isEmpty() && !fresh.repaired) {
            if (withContext(Dispatchers.IO) { files.copyInto(target, uri) } == null) throw IOException("cannot copy the document")
            return filed
        }
        password?.let { fresh.unlock(it) }
        for (command in commands.toList()) if (fresh.execute(command) != null) throw IOException("cannot repeat the changes")
        val left = filed.copy()
        for (page in 0 until fresh.pageCount) {
            val unsaved = left.missing(fresh.annotator.annots(page).filter { it.isWritten })
            for (annot in unsaved) {
                if (fresh.execute(AnnotCommand.Delete(page, annot.ref)) != null) throw IOException("cannot leave out the ink")
            }
        }
        if (fresh.writeCopy(target, security = null) {} != null) throw IOException("cannot write the document")
        return filed
    }

    // ---------- 저장 ----------

    /** 「모든 파일에 대한 접근」을 켜는 시스템 화면. 이미 켰거나 없는 기기면 null */
    internal val accessSettings get() = if (storage.supported && !storage.granted) storage.settingsIntent() else null

    /**
     * 쓸 수 없는 주소로 연 문서의 실제 파일을 찾아 그 파일을 따르게 함. 찾지 못하면 [file]은 쓸 수 없는 채로 남음.
     * 엔진은 연 설명자를 계속 읽으므로 판서와 보던 자리가 그대로 남음
     */
    private suspend fun useOriginal() {
        val opened = file ?: return
        val fingerprint = fingerprint ?: return
        if (opened.writable || noOriginal || !storage.granted) return
        val original = withContext(Dispatchers.IO) { files.direct(uri) }
        if (original == null) {
            noOriginal = true
            return
        }
        val modified = withContext(Dispatchers.IO) { (files.open(original) as? Outcome.Ok)?.value?.use { it.lastModified } }
        // 기다리는 동안 다시 열렸을 수 있음
        if (file !== opened) return
        val moved = OpenedFile(original, opened.descriptor, writable = true, opened.displayName, opened.size, modified)
        uri = original
        file = moved
        mutableState.update { it.copy(file = it.file?.copy(writable = true)) }
        // 연 때의 지문으로 적어야 그 사이에 다른 앱이 바꾼 파일을 저장할 때 알아봄
        recent.opened(moved, fingerprint, files.hasKeptAccess(original), System.currentTimeMillis())
        draftKey?.let { drafts.place(it, original.toString(), modified) }
    }

    /** 위 막대와 S18의 「저장」. 원래 자리에 쓸 수 없는 파일은 사본으로 저장함. [breaksSignature]는 서명이 깨져도 된다고 답한 것 */
    fun save(
        leave: DocumentEvent.Leave? = null,
        breaksSignature: Boolean = false,
    ) {
        viewModelScope.launch {
            ink?.settle()
            if (file == null || state.value.unsaved == 0) return@launch
            if (gone) return@launch showDialog(SaveDialog.Gone(leave))
            useOriginal()
            val opened = file?.takeIf { it.writable }
            when {
                opened == null && accessSettings != null && !options.storageAsked -> showDialog(SaveDialog.Access(leave))
                opened == null -> saveCopy(leave)
                !breaksSignature && wouldBreakSignature() -> showDialog(SaveDialog.BreaksSignature(leave))
                else -> exclusively { saveHere(opened, leave) }
            }
        }
    }

    /** 권한을 켜는 화면에서 돌아옴. 켰으면 저장을 잇고, 아니면 묻던 창을 그대로 둠 */
    internal fun onAccessAnswered(leave: DocumentEvent.Leave?) {
        if (storage.granted) save(leave)
    }

    /** 원래 자리에 쓸 수 없는 문서를 묻지 않고 [COPY_FOLDER]에 저장하고 그 사본을 따름 */
    internal fun saveCopy(leave: DocumentEvent.Leave?) {
        viewModelScope.launch { settings.update { it.copy(storageAsked = true) } }
        exclusively {
            val name = withPdfExtension(file?.displayName.orEmpty())
            val target = withContext(Dispatchers.IO) { files.newCopy(name) } ?: return@exclusively say(R.string.save_failed)
            writeTo(target, flatten = false, state.value.security, leave, copied = true)
        }
    }

    private suspend fun wouldBreakSignature(): Boolean {
        val document = document as? EditableDocument ?: return false
        return (state.value.security != null || !document.canAppend()) && document.isSigned()
    }

    private suspend fun saveHere(
        opened: OpenedFile,
        leave: DocumentEvent.Leave?,
    ) {
        val document = document as? EditableDocument ?: return
        if (changedOutside()) return showDialog(SaveDialog.ChangedOutside)
        val position = position
        val security = state.value.security
        val shown = state.value.bookmarks.takeIf { it != savedBookmarks }
        var logDropped = false
        val result =
            saver.save(
                document,
                opened,
                password,
                security,
                onStep = ::onStep,
                beforeReplace = {
                    setLoad(DocumentLoad.Opening(percent = 100))
                    document.close()
                    // 열기 암호를 건 뒤에 앱이 꺼져도 글이 그대로 든 임시 보관이 남지 않게 함. 변경은 새 파일에 다 들어 있음
                    if (security is SecurityChange.Lock && security.user.isNotEmpty()) {
                        logDropped = true
                        draftKey?.let { drafts.deleteLog(it) }
                    }
                },
            )
        if (result != SaveResult.Failed) {
            password = security.passwordAfter(password)
            locked = security.lockedAfter(locked)
        }
        when (result) {
            SaveResult.Saved -> {
                forgetChanges()
                reopen(position)
                // 새 지문으로 적음. 옛 지문의 북마크는 내용이 같은 사본이 쓰고 있을 수 있음
                shown?.let { writeBookmarks(it) }
                mutableEvents.trySend(leave?.copy(notice = R.string.save_done) ?: DocumentEvent.Say(R.string.save_done))
            }
            SaveResult.Failed -> {
                reopen(position)
                if (logDropped) commands.toList().forEach(::keepDraft)
                if (gone) showDialog(SaveDialog.Gone(leave)) else say(R.string.save_failed)
            }
            SaveResult.ReplaceFailed -> {
                // 변경은 앱 안에 남은 파일에 다 들어 있음. 그 파일로 저장을 끝낼 때까지 임시 보관도 남김
                shown?.let { writeBookmarks(it) }
                clearChanges()
                showDialog(SaveDialog.ReplaceFailed)
            }
        }
    }

    /** S19 창을 띄움 */
    fun askSaveAs(leave: DocumentEvent.Leave? = null) = showDialog(SaveDialog.SaveAs(leave))

    /** 자리를 고르는 동안 앱이 다시 켜져 하려던 일을 잊었음. 저장 창이 만든 빈 파일 [target]을 지우고 알림 */
    internal fun dropPicked(target: Uri) {
        viewModelScope.launch {
            saver.discard(target)
            say(R.string.save_picked_late)
        }
    }

    /** 저장 창에서 고른 새 파일 [target]에 저장하고 [security]대로 암호를 바꿈. 함께 저장하면 문서가 새 파일을 따르고, 굳혀 저장하면 원래 파일을 계속 따름 */
    fun saveAs(
        target: Uri,
        flatten: Boolean,
        security: SecurityChange?,
        leave: DocumentEvent.Leave?,
    ) = toNewFile(target) { writeTo(target, flatten, security, leave) }

    private suspend fun writeTo(
        target: Uri,
        flatten: Boolean,
        security: SecurityChange?,
        leave: DocumentEvent.Leave?,
        copied: Boolean = false,
    ) {
        val document = document as? EditableDocument ?: return
        val position = position
        val saved = saver.saveAs(document, target, password, security, flatten, ::onStep)
        if (saved && !flatten) return follow(target, position, leave, security, copied)
        reopen(position)
        say(if (saved) R.string.save_copy_done else R.string.save_failed)
    }

    /** 원래 파일을 바꾸다 실패했을 때 앱 안에 남은 내용을 새 파일에 저장 */
    fun rescue(target: Uri) =
        toNewFile(target) {
            val origin = file?.descriptor
            if (origin != null && saver.rescue(uri, origin, target)) {
                follow(target, position = null, leave = null)
            } else {
                say(R.string.save_failed)
                showDialog(SaveDialog.ReplaceFailed)
            }
        }

    /**
     * 새 파일을 최근 목록에 넣어 읽던 자리를 물려주고, [leave]가 없으면 이 화면이 그 파일을 따르게 함. 화면을 새로 만들지 않아
     * 고른 도구와 보던 자리가 남음. 새 파일의 암호는 [security]대로 바뀌었음. [copied]면 쓸 수 없는 원래 파일 대신 목록에 둠
     */
    private suspend fun follow(
        target: Uri,
        position: PagePosition?,
        leave: DocumentEvent.Leave?,
        security: SecurityChange? = null,
        copied: Boolean = false,
    ) {
        withContext(Dispatchers.IO) {
            files.keepAccess(target, CREATED_FLAGS)
            val opened = (files.open(target) as? Outcome.Ok)?.value
            val fingerprint = files.fingerprint(target)
            if (opened != null && fingerprint != null) {
                // 사본은 앱이 만든 파일이라 늘 다시 열 수 있음
                opened.use { recent.opened(it, fingerprint, copied || files.hasKeptAccess(target), System.currentTimeMillis()) }
                if (copied) recent.remove(uri)
                bookmarks.replace(fingerprint, state.value.bookmarks)
                if (position != null) recent.savePosition(target, position.page, position.offsetInPage, position.zoom)
            }
        }
        forgetChanges()
        if (copied) mutableEvents.trySend(DocumentEvent.Copied(withPdfExtension(file?.displayName.orEmpty())))
        val notice = R.string.save_copy_done.takeUnless { copied }
        if (leave != null) {
            mutableEvents.trySend(leave.copy(notice = notice))
            return
        }
        // 원래 파일은 목록에 남음. 원래 파일의 암호를 보고 그림을 남긴 뒤에 새 파일의 것으로 바꿈
        if (!copied && position != null) document?.let { writeLast(it, position) }
        password = security.passwordAfter(password)
        locked = security.lockedAfter(locked)
        uri = target
        reopen(position)
        notice?.let(::say)
    }

    /** 저장이나 쪽 바꾸기처럼 문서를 통째로 다루는 일 하나. [title]은 진행 창의 제목. 하는 동안 판서를 멈추고, 이미 하고 있으면 하지 않음 */
    private fun exclusively(
        title: Int = R.string.save_progress_title,
        block: suspend () -> Unit,
    ) {
        if (saveJob?.isActive == true) return
        mutableState.update { it.copy(saving = Saving(title = title), dialog = null) }
        val position = position
        saveJob =
            viewModelScope.launch {
                try {
                    // 기다리는 동안 실행 취소가 쪽을 바꾸면 세션이 새로 생김
                    do {
                        val session = ink
                        session?.pause()
                    } while (ink !== session)
                    classroom.settle()
                    block()
                } catch (e: CancellationException) {
                    // 저장하다 멈춘 문서는 다시 열어야 함. 화면이 사라져 취소된 것이면 열지 않음
                    if (viewModelScope.isActive) withContext(NonCancellable) { reopen(position) }
                    throw e
                } finally {
                    ink?.resume()
                    mutableState.update { it.copy(saving = null) }
                }
            }
    }

    /** 저장 창에서 고른 [target]에 쓰는 [exclusively]. 열려 있는 파일을 골랐으면 까닭만 알리고, 다른 곳을 다시 고르게 떠 있던 창을 그대로 둠 */
    private fun toNewFile(
        target: Uri,
        title: Int = R.string.save_progress_title,
        block: suspend () -> Unit,
    ) {
        viewModelScope.launch {
            val refusal = files.refusal(target, uri, openUris())
            if (refusal == null) exclusively(title, block) else say(refusal)
        }
    }

    // 쓸 때마다 엔진 스레드에서도 옴. 1%가 바뀔 때만 상태가 바뀜
    private fun onStep(
        step: SaveStep,
        written: Long,
    ) {
        val percent = progressPercent(written, file?.size ?: 0)
        mutableState.update { it.copy(saving = it.saving?.copy(step = step, percent = percent)) }
    }

    /** S21 「취소」. 파일을 쓰기 시작한 뒤에는 되지 않음 */
    fun cancelSaving() {
        if (state.value.saving?.step != SaveStep.Replacing) saveJob?.cancel()
    }

    /** 저장했거나 버린 변경을 잊고 임시 보관본도 지움 */
    private fun forgetChanges() {
        clearChanges()
        draftStopped = false
        val key = draftKey ?: return
        // 이어서 여는 파일은 새 이름으로 보관함
        draftKey = null
        closeScope.launch(start = CoroutineStart.UNDISPATCHED) { drafts.delete(key) }
    }

    private fun clearChanges() {
        commands.clear()
        newBookmarks = emptyList()
        organizer.forget()
        mutableState.update { it.copy(changes = 0, security = null) }
    }

    /**
     * 파일을 다시 열어 [position]에서 보여 줌. 저장하지 못한 변경은 [commands]로 다시 실행함.
     * 그 사이에 원래 자리의 파일이 없어졌거나 다른 앱이 바꿨으면, 변경이 맞는 연 때의 파일로 이어 감
     */
    private suspend fun reopen(position: PagePosition?) {
        val oldFile = file
        val oldDocument = document
        val now = withContext(Dispatchers.IO) { (files.open(uri) as? Outcome.Ok)?.value }
        val changed = now != null && commands.isNotEmpty() && isChanged(now)
        // 파일을 제자리에서 고쳤으면 연 때의 내용이 없으므로 바뀐 것을 엶
        val useOld = now == null || (changed && oldFile != null && !isChanged(oldFile))
        if (useOld) now?.close()
        val opened = (if (useOld) oldFile?.again(writable = now != null) else now) ?: return setLoad(DocumentLoad.Failed(AppError.Lost))
        val result = engine.open(OpenSource(opened.descriptor), password) {}
        if (result !is OpenResult.Opened) {
            opened.close()
            return setLoad(DocumentLoad.Failed((result as? OpenResult.Failed)?.error ?: AppError.WrongPassword))
        }
        file = opened
        document = result.document
        gone = now == null
        if (commands.isNotEmpty()) replay(result.document as EditableDocument, commands.toList(), sameFile = !changed)
        // 연 때의 지문을 남겨 두어야 저장할 때 바뀐 것을 알아봄
        if (!changed && !gone) {
            withContext(Dispatchers.IO) { record(opened) }
            draftKey?.let { drafts.place(it, uri.toString(), opened.lastModified) }
        }
        mutableState.update { it.copy(file = FileInfo(opened.displayName, opened.size, opened.writable)) }
        ready(result.document, position, reopened = true)
        oldDocument?.close()
        oldFile?.close()
        if (changed) showDialog(SaveDialog.ChangedOutside)
    }

    /** [file]의 내용이 연 때와 다른지. 알 수 없으면 거짓 */
    private suspend fun isChanged(file: OpenedFile): Boolean {
        val now = withContext(Dispatchers.IO) { files.fingerprint(file.descriptor) }
        return now != null && fingerprint != null && now != fingerprint
    }

    private suspend fun changedOutside(): Boolean {
        val now = withContext(Dispatchers.IO) { files.fingerprint(uri) }
        return now != null && fingerprint != null && now != fingerprint
    }

    /** 화면이 다시 앞에 올 때 부름. 그 사이 권한을 켰으면 원래 자리에 저장하게 함. 저장하지 않은 변경이 있으면 바뀐 것은 저장할 때 알림 */
    fun checkOutside() {
        if (state.value.load !is DocumentLoad.Ready || state.value.saving != null) return
        viewModelScope.launch {
            useOriginal()
            if (state.value.unsaved == 0 &&
                changedOutside() &&
                state.value.saving == null
            ) {
                mutableEvents.trySend(DocumentEvent.ChangedOutside)
            }
        }
    }

    /** 다른 앱이 바꾼 파일을 다시 엶 */
    fun reload() =
        exclusively {
            if (state.value.unsaved > 0) return@exclusively
            classroom.close()
            // 바뀐 파일에는 실행 취소한 명령을 다시 실행하지 않음
            forgetChanges()
            reopen(position)
        }

    // ---------- 탭 ----------

    override val names: Flow<String> = state.map { it.file?.displayName.orEmpty() }.distinctUntilChanged()
    override val addresses: Flow<String> = address.map { it.toString() }
    override val failed get() = state.value.load is DocumentLoad.Failed
    override val asksOnLeave get() = state.value.let { it.unsaved > 0 || it.saving != null } || ink?.isWriting == true

    /** 임시 보관에 적히지 않은 변경. 다음에 저장할 때 바꿀 암호와 권한은 늘 적지 않음 */
    override val losesMarks: Boolean
        get() {
            val kept = options.drafts && !draftStopped && password == null && fingerprint != null
            return state.value.let { it.security != null || (it.changes > 0 && !kept) }
        }

    override suspend fun awaitIdle() {
        state.first { it.saving == null }
    }

    override fun showPage(page: Int) {
        val now = document?.pagesById()?.get(page) ?: return
        (state.value.load as? DocumentLoad.Ready)?.canvas?.jumpTo(now)
    }

    /** 저장하지 않은 변경이 있으면 먼저 물음(S18) */
    override fun leave(to: String?) {
        val leave = DocumentEvent.Leave(to)
        viewModelScope.launch {
            state.first { it.saving == null }
            ink?.settle()
            if (state.value.unsaved > 0) showDialog(SaveDialog.Unsaved(leave)) else mutableEvents.trySend(leave)
        }
    }

    /** S18 「저장하지 않고 닫기」 */
    fun discard(leave: DocumentEvent.Leave) {
        closeDialog()
        // 되살린 변경은 끝나지 않은 저장에도 들어 있어, 두면 다음에 열 때 파일에 써짐
        if (restored) closeScope.launch { saver.forget(uri) }
        forgetChanges()
        mutableEvents.trySend(leave)
    }

    internal fun showDialog(dialog: SaveDialog) = mutableState.update { it.copy(dialog = dialog) }

    fun closeDialog() = mutableState.update { it.copy(dialog = (it.dialog as? SaveDialog.Security)?.back) }

    private fun setLoad(load: DocumentLoad) = mutableState.update { it.copy(load = load) }

    // 엔진 스레드에서 읽을 때마다 옴. 여는 중일 때만, 1%가 바뀔 때만 상태를 고침
    private fun onProgress(progress: OpenProgress) =
        mutableState.update { state ->
            val load = state.load as? DocumentLoad.Opening ?: return@update state
            val percent = progressPercent(progress.read, progress.total)
            if (percent == load.percent) state else state.copy(load = DocumentLoad.Opening(percent))
        }

    /** S24 「열기」 */
    fun submitPassword(password: String) {
        val load = state.value.load as? DocumentLoad.NeedsPassword ?: return
        val opened = file ?: return
        if (load.checking) return
        setLoad(load.copy(checking = true))
        viewModelScope.launch { openWith(opened, password) }
    }

    /** S25 「고쳐서 열기」: 엔진이 고쳐서 연 문서를 그대로 보여 줌 */
    fun openRepaired() {
        val load = state.value.load as? DocumentLoad.Failed ?: return
        val opened = file ?: return
        val document = document ?: return
        if (!load.repairable) return
        viewModelScope.launch { show(opened, document) }
    }

    /** S25 「목록에서 빼기」. 영구 권한도 돌려줌. 화면은 이어서 닫음 */
    fun removeFromRecent() {
        closeScope.launch {
            thumbnails.delete(uri.toString())
            recent.remove(uri)
        }
    }

    fun toggleSide() = mutableState.update { it.copy(sideOpen = !it.sideOpen) }

    fun pickSideTab(tab: SideTab) = mutableState.update { it.copy(sideTab = tab) }

    /** 「더 보기」에서 고른 보기 방식. 다음에 여는 문서도 이렇게 엶 */
    fun pickLayout(layout: PageLayout) {
        (state.value.load as? DocumentLoad.Ready)?.canvas?.show(layout)
        viewModelScope.launch { settings.update { it.copy(layout = layout) } }
    }

    fun pickTheme(theme: ReadTheme) {
        mutableState.update { it.copy(theme = theme) }
        viewModelScope.launch { settings.update { it.copy(readTheme = theme) } }
    }

    /** [page]의 북마크를 넣거나 뺌. 새 북마크의 이름은 그 쪽이 든 장의 제목 */
    fun toggleBookmark(page: Int) {
        val fingerprint = fingerprint ?: return
        val now = state.value
        now.bookmarks.firstOrNull { it.page == page }?.let { return removeBookmark(it) }
        val name = now.outline?.let { it.getOrNull(it.indexAt(page))?.title }.orEmpty()
        putBookmark(Bookmark(fingerprint, page, name, System.currentTimeMillis()))
    }

    fun removeBookmark(bookmark: Bookmark) {
        val stored = stored(bookmark)
        if (stored.page < 0) return keepNew(newBookmarks.filter { it.page != stored.page })
        writing { bookmarks.delete(stored) }
    }

    /** 이름을 고치는 북마크. 이름은 지금까지 쓴 것이고, 화면을 돌려도 남게 여기에 둠 */
    internal var renaming by mutableStateOf<Bookmark?>(null)

    fun renameBookmark(
        bookmark: Bookmark,
        name: String,
    ) = putBookmark(bookmark.copy(name = name))

    private fun putBookmark(bookmark: Bookmark) {
        val stored = stored(bookmark)
        if (stored.page < 0) return keepNew(newBookmarks.filter { it.page != stored.page } + stored)
        writing { bookmarks.put(stored) }
    }

    private fun writing(write: suspend () -> Boolean) {
        viewModelScope.launch { if (!write()) say(R.string.bookmark_failed) }
    }

    private fun stored(shown: Bookmark) = shown.copy(page = organizer.ids[shown.page])

    private fun keepNew(list: List<Bookmark>) {
        newBookmarks = list
        showBookmarks()
    }

    /** 북마크를 지금 쪽 번호로 바꿔 보임. 지운 쪽의 것은 숨기고, 실행 취소하면 다시 보임 */
    private fun showBookmarks() {
        val pages = (document ?: return).pagesById()
        val shown = (savedBookmarks + newBookmarks).mapNotNull { mark -> pages[mark.page]?.let { mark.copy(page = it) } }
        mutableState.update { it.copy(bookmarks = shown.sortedBy(Bookmark::page)) }
    }

    /** 쪽을 바꿔 저장했을 때 앱 안의 북마크를 저장한 파일의 쪽 번호로 된 [shown]으로 바꿈 */
    private suspend fun writeBookmarks(shown: List<Bookmark>) {
        fingerprint?.let { bookmarks.replace(it, shown) }
    }

    private fun watchBookmarks(fingerprint: String) {
        watchingBookmarks?.cancel()
        watchingBookmarks =
            viewModelScope.launch {
                bookmarks.of(fingerprint).collect {
                    savedBookmarks = it
                    showBookmarks()
                }
            }
    }

    /** 최근 목록에 넣고 읽던 자리를 돌려줌. 처음 여는 문서면 null. 옮긴 파일(지문이 같음)이면 옛 줄의 자리를 이어받음 */
    private suspend fun record(opened: OpenedFile): PagePosition? {
        val fingerprint = files.fingerprint(uri)
        val isSame = fingerprint == this.fingerprint
        this.fingerprint = fingerprint
        if (!isSame || draftKey == null) draftKey = fingerprint?.let(Draft::newKey)
        if (fingerprint == null) return recent.position(uri)
        val position = recent.opened(opened, fingerprint, files.hasKeptAccess(uri), System.currentTimeMillis())
        watchBookmarks(fingerprint)
        return position
    }

    // 문서를 그리기 전이면 null
    private val position get() = (state.value.load as? DocumentLoad.Ready)?.canvas?.lastingPosition

    /** 화면이 뒤로 갈 때 부름. 그 뒤 프로세스가 죽어도 쓰던 글은 임시 보관에 남고, 다시 열면 같은 자리 */
    fun onStop() {
        ink?.finishEditing()
        val position = position ?: return
        val document = document ?: return
        closeScope.launch { writeLast(document, position) }
    }

    private suspend fun writePosition(position: PagePosition) =
        recent.savePosition(uri, position.page, position.offsetInPage, position.zoom)

    override fun onCleared() {
        val position = position
        val document = document
        val file = file
        draftKey?.let(drafts::release)
        classroom.close()
        closeScope.launch {
            try {
                // 보여 주지 않은 문서(고쳐서 열기를 고르지 않음)는 최근 목록에 없으므로 쓰지 않음
                if (document != null && position != null) writeLast(document, position)
            } finally {
                document?.close()
                file?.close()
            }
        }
    }

    /** 파일을 떠날 때 최근 목록에 남길 것. 그림을 먼저 써야 읽던 자리를 쓸 때 바뀌는 최근 목록을 보고 첫 화면이 새 그림을 읽음 */
    private suspend fun writeLast(
        document: OpenDocument,
        position: PagePosition,
    ) {
        writeThumbnail(document)
        writePosition(document.placeInFile(position))
    }

    /** 첫 쪽을 그려 최근 카드 위 작은 그림으로 둠. 열 때 암호를 묻는 문서의 내용은 암호 없이 보이지 않게, 전에 둔 그림도 지움 */
    private suspend fun writeThumbnail(document: OpenDocument) {
        // 그리는 동안 다른 이름으로 저장하면 바뀜
        val uri = uri.toString()
        if (locked) return withContext(Dispatchers.IO) { thumbnails.delete(uri) }
        val bitmap = drawPage(document, 0, THUMBNAIL_WIDTH) ?: return
        try {
            withContext(Dispatchers.IO) { thumbnails.write(uri, bitmap) }
        } finally {
            bitmap.recycle()
        }
    }

    private companion object {
        // 무대의 첫 화면에서 카드 폭(약 400dp)에 맞춰 늘려도 흐리지 않은 폭
        const val THUMBNAIL_WIDTH = 640
        const val CREATED_FLAGS =
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
    }
}

/** 같은 파일을 한 번 더 엶. 이 파일을 닫아도 읽을 수 있음 */
private fun OpenedFile.again(writable: Boolean) =
    OpenedFile(uri, descriptor.dup(), writable && this.writable, displayName, size, lastModified)

/** 지금 쪽 번호를 [OpenDocument.pageId]로 찾음 */
private fun OpenDocument.pagesById(): Map<Int, Int> = (0 until pageCount).associateBy(::pageId)

/** 번호가 [id]인 쪽의 [at] 자리. 그 쪽이 없어졌으면 [at] 번호 자리에 있는 쪽의 위끝 */
private fun OpenDocument.placeOf(
    id: Int?,
    at: PagePosition,
): PagePosition {
    val page = id?.let { pagesById()[it] }
    return if (page != null) at.copy(page = page) else at.copy(page = at.page.coerceIn(0, pageCount - 1), offsetInPage = 0f)
}

/** 지금 보는 [at] 자리를 저장한 파일의 쪽 번호로 바꿈. 아직 파일에 없는 쪽이면 그 앞의 파일에 있는 쪽 */
private fun OpenDocument.placeInFile(at: PagePosition): PagePosition {
    val page = (at.page downTo 0).firstOrNull { pageId(it) >= 0 } ?: return at.copy(page = 0, offsetInPage = 0f)
    return if (page == at.page) at.copy(page = pageId(page)) else at.copy(page = pageId(page), offsetInPage = 0f)
}
