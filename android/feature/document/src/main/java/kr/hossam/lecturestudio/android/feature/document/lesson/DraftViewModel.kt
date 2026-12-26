package kr.hossam.lecturestudio.android.feature.document.lesson

import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kr.hossam.lecturestudio.android.core.data.files.DocumentFiles
import kr.hossam.lecturestudio.android.core.data.files.DraftApprovals
import kr.hossam.lecturestudio.android.core.data.files.DraftStanding
import kr.hossam.lecturestudio.android.core.data.files.LessonSaved
import kr.hossam.lecturestudio.android.core.data.files.LessonSaving
import kr.hossam.lecturestudio.android.core.data.files.LessonStamp
import kr.hossam.lecturestudio.android.core.data.files.OpenedFile
import kr.hossam.lecturestudio.android.core.data.files.SharedStorage
import kr.hossam.lecturestudio.android.core.data.recent.RecentDocuments
import kr.hossam.lecturestudio.android.core.model.AppError
import kr.hossam.lecturestudio.android.core.model.Outcome
import kr.hossam.lecturestudio.android.core.model.lesson.DraftChanges
import kr.hossam.lecturestudio.android.core.model.lesson.DraftStage
import kr.hossam.lecturestudio.android.core.model.lesson.LectureDraft
import kr.hossam.lecturestudio.android.core.model.lesson.LessonDraft
import kr.hossam.lecturestudio.android.core.model.lesson.LessonException
import kr.hossam.lecturestudio.android.core.model.lesson.changesSince
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.engine.lesson.LessonOpener
import kr.hossam.lecturestudio.android.engine.lesson.LessonPicture
import kr.hossam.lecturestudio.android.engine.lesson.OpenedDraft
import kr.hossam.lecturestudio.android.feature.document.TabDocument
import kr.hossam.lecturestudio.android.feature.document.save.DocumentEvent
import java.io.IOException

/** 대본 확인 화면에 보일 것 */
internal sealed interface DraftLoad {
    data object Checking : DraftLoad

    /** 파일을 열 수 없음 */
    data class Lost(
        val error: AppError,
    ) : DraftLoad

    /** draft.json이 든 폴더를 읽을 권한이 없음 */
    data object NeedsFolder : DraftLoad

    /** 앱이 보여 주지 않는 문서의 초안 */
    data class Refused(
        val why: String,
    ) : DraftLoad

    /** draft.json을 읽지 못했음 */
    data class Unread(
        val faults: List<String>,
    ) : DraftLoad

    class Ready(
        val opened: OpenedDraft,
        val draft: LectureDraft,
        /** 볼 장면이 없으면 null */
        val picture: LessonPicture?,
        /** 승인할 수 없는 자리의 초안이면 null */
        val standing: DraftStanding?,
        /** 승인한 뒤에 바뀐 것. 승인한 적이 없으면 null */
        val changes: DraftChanges?,
    ) : DraftLoad {
        val approved = changes?.none == true
        val stage = DraftStage.of(draft, opened.errors, approved, standing?.voiced == true)
        val approvable = !approved && opened.errors.isEmpty() && draft.scenes.isNotEmpty() && standing?.files != null
    }
}

/** 초안을 두고 사용자에게 물을 것 */
internal sealed interface DraftAsk {
    /** 저장하지 않은 채 떠나려 함 */
    data class Unsaved(
        val then: () -> Unit,
    ) : DraftAsk

    /** 연 뒤에 다른 프로그램이 파일을 고쳤음 */
    data class Changed(
        val then: () -> Unit,
    ) : DraftAsk

    /** 저장하지 않은 것을 버리고 파일을 다시 읽을지 */
    data object Reread : DraftAsk

    /** 승인하기 전에 저장할지 */
    data object SaveFirst : DraftAsk

    data object Approve : DraftAsk

    /** 묻는 사이에 바뀌어 승인하지 않았음 */
    data object Moved : DraftAsk

    data class NotApproved(
        val why: String,
    ) : DraftAsk
}

/** 창에서 쓰고 있는 것. [scene]은 장면의 차례 */
internal sealed interface DraftWriting {
    val scene: Int

    data class Sentence(
        override val scene: Int,
        val at: Int,
    ) : DraftWriting

    /** [at]번째 자리에 더할 문장 */
    data class NewSentence(
        override val scene: Int,
        val at: Int,
    ) : DraftWriting

    data class Note(
        override val scene: Int,
    ) : DraftWriting
}

/** 강의 초안 하나의 대본 확인 화면(docs/DRAFT.md). 승인은 이 화면의 단추로만 함([approve]) */
class DraftViewModel(
    internal val uri: Uri,
    private val files: DocumentFiles,
    private val storage: SharedStorage,
    private val recent: RecentDocuments,
    private val opener: LessonOpener,
    private val saving: LessonSaving,
    private val approvals: DraftApprovals,
    private val closeScope: CoroutineScope,
) : ViewModel(),
    TabDocument {
    // 닫을 때 하던 일이 다 멈춘 뒤에 초안을 닫아야 해서 따로 둠
    private val scope = MainScope()

    /** 강의의 제목. 없으면 폴더의 이름 */
    internal var name by mutableStateOf("")
        private set
    internal var load by mutableStateOf<DraftLoad>(DraftLoad.Checking)
        private set
    private val ready get() = load as? DraftLoad.Ready

    /** 보고 있는 장면의 차례 */
    internal var scene by mutableIntStateOf(0)
        private set

    /** 그림 [picture]의 [t]에 보이는 것 */
    internal class Seen(
        val picture: LessonPicture,
        val t: Double,
    )

    internal var seen by mutableStateOf<Seen?>(null)
        private set

    /** 보고 있는 장면의 화면을 보여 줄 수 없는지 */
    internal var unseen by mutableStateOf(false)
        private set
    private var drawing: Job? = null

    /** 고칠 수 없는 초안이면 null */
    internal var editor by mutableStateOf<Editor?>(null)
        private set
    internal var asking by mutableStateOf<DraftAsk?>(null)
        private set
    internal var writing by mutableStateOf<DraftWriting?>(null)
        private set

    /** 승인한 뒤에 바뀐 장면만 목록에 보일지 */
    internal var onlyChanged by mutableStateOf(false)
    private var folder: Uri? = null
    override var fingerprint: String? = null
        private set
    private val mutableEvents = Channel<DocumentEvent>(Channel.UNLIMITED)
    internal val events: Flow<DocumentEvent> = mutableEvents.receiveAsFlow()

    /** 저장하고 승인할 수 있는 자리의 초안인지 */
    internal var inPlace by mutableStateOf(true)
        private set

    /** 저장하고 승인하게 허락받는 화면. 이미 허락했거나 그런 화면이 없으면 null */
    internal val accessSettings get() = if (storage.supported && !storage.granted) storage.settingsIntent() else null

    /** 「모든 파일에 대한 접근」이 없는 안드로이드 10인지 */
    internal val isOld get() = !storage.supported

    // ---------- 파일 ----------

    private var stamp = LessonStamp("")

    /** 화면에 보이는 것을 읽을 때의 파일들([DraftApprovals.glance]) */
    private var read: Pair<String, String>? = null

    /** 마지막으로 본 파일들. 이어서 두 번 같아야 다 쓴 것으로 봄 */
    private var last: Pair<String, String>? = null

    /** 다른 프로그램이 고쳤으나 저장하지 않은 편집이 있어 다시 읽지 않았는지 */
    internal var outside by mutableStateOf(false)
        private set
    private var reading by mutableStateOf(false)

    /** 고치거나 승인할 수 있는 때인지 */
    internal val idle get() = !reading && editor?.busy != true

    init {
        check()
    }

    /** 처음부터 다시 엶 */
    private fun check() {
        if (ready == null) load = DraftLoad.Checking
        reading = true
        scope.launch {
            when (val file = withContext(Dispatchers.IO) { files.open(uri) }) {
                is Outcome.Ok -> {
                    val place = withContext(Dispatchers.IO) { file.value.use { record(it) } }
                    read { place }
                }
                is Outcome.Failed -> {
                    withContext(Dispatchers.IO) { ready?.opened?.close() }
                    load = DraftLoad.Lost(file.error)
                    reading = false
                }
            }
        }
    }

    /** 최근 목록에 넣고 전에 보던 장면을 돌려줌 */
    private suspend fun record(file: OpenedFile): Int {
        val fingerprint = files.fingerprint(uri) ?: return 0
        this.fingerprint = fingerprint
        val position = recent.opened(file, fingerprint, files.hasKeptAccess(uri), System.currentTimeMillis())
        folder = recent.folder(uri)
        return position?.page ?: 0
    }

    /** draft.json이 든 폴더를 고름 */
    internal fun pickFolder(tree: Uri) {
        scope.launch {
            withContext(Dispatchers.IO) { files.keepAccess(tree, FOLDER_FLAGS) }
            recent.saveFolder(uri, tree)
            check()
        }
    }

    /** 파일을 읽어 [place]가 고른 장면을 보임 */
    private suspend fun read(place: (LectureDraft) -> Int) {
        reading = true
        try {
            inPlace = withContext(Dispatchers.IO) { approvals.has(uri) }
            // 읽는 사이에 바뀐 것도 알아채게 먼저 봄
            val glance = glance()
            val stamp = withContext(Dispatchers.IO) { saving.stamp(uri) }
            val standing = standing()
            val opened = opener.openDraft(uri, folder)
            val draft = opened?.draft
            val old = ready?.opened
            name = opened?.lesson?.title?.takeIf { it.isNotEmpty() } ?: files.realFolder(uri)?.name ?: NAMELESS
            read = glance?.copy(first = opened?.text ?: glance.first)
            outside = false
            if (opened != null && draft != null && opened.refusal == null) {
                this.stamp = stamp.copy(lesson = opened.text)
                // 자료가 { }가 아니면 고칠 것이 없음
                editor = if (inPlace) runCatching { Editor(opened.text) }.getOrNull() else null
                show(opened, standing, place(draft))
            } else {
                drawing?.cancelAndJoin()
                editor = null
                load =
                    when {
                        opened == null -> DraftLoad.NeedsFolder
                        draft == null -> DraftLoad.Unread(opened.errors.map { it.message })
                        else -> DraftLoad.Refused(opened.refusal!!)
                    }
                withContext(Dispatchers.IO) { opened?.close() }
            }
            withContext(Dispatchers.IO) { old?.close() }
        } finally {
            reading = false
        }
    }

    private suspend fun standing(): DraftStanding? = fromFiles { approvals.standing(uri) }

    /** 파일이 잠깐 없으면 null */
    private suspend fun glance(): Pair<String, String>? = fromFiles { approvals.glance(uri) }

    private suspend fun <T> fromFiles(look: () -> T): T? {
        if (!inPlace) return null
        return withContext(Dispatchers.IO) {
            try {
                look()
            } catch (_: IOException) {
                null
            }
        }
    }

    /** 다시 읽고 보던 장면을 이어 보임 */
    private suspend fun reread() {
        val was =
            ready
                ?.draft
                ?.scenes
                ?.getOrNull(scene)
                ?.id
        read { draft -> draft.scenes.indexOfFirst { it.id == was } }
    }

    /** 저장하지 않은 편집을 버리고 다시 읽음 */
    internal fun rereadNow() {
        asking = null
        if (idle) scope.launch { reread() }
    }

    /** 화면이 보이는 동안 다른 프로그램이 초안이나 문서를 고치는지 지켜봄 */
    internal suspend fun watch() {
        // 그 사이에 파일 접근을 허락했으면 실제 파일로 다시 엶
        if (!inPlace) withContext(Dispatchers.IO) { files.direct(uri) }?.let { return leave(it.toString()) }
        while (true) {
            delay(LOOK_MS)
            // 화면이 가려져도 읽던 것은 마저 읽음
            scope.launch { look() }.join()
        }
    }

    private suspend fun look() {
        val before = read ?: return
        if (!canReread()) return
        val now = glance() ?: return
        val isDone = now == last
        last = now
        when {
            now == before -> outside = false
            !isDone || !canReread() -> Unit
            editor?.isDirty == true -> outside = true
            else -> reread()
        }
    }

    private fun canReread() = idle && asking == null && writing == null

    // ---------- 장면 ----------

    private suspend fun show(
        opened: OpenedDraft,
        standing: DraftStanding?,
        scene: Int,
    ) {
        val changes = changesIn(opened, standing)
        drawing?.cancelAndJoin()
        val draft = opened.draft!!
        load = DraftLoad.Ready(opened, draft, opened.lesson?.let { LessonPicture(opened, captions = false) }, standing, changes)
        if (changes?.scenes.isNullOrEmpty()) onlyChanged = false
        goTo(scene)
    }

    private suspend fun changesIn(
        opened: OpenedDraft,
        standing: DraftStanding?,
    ): DraftChanges? {
        val approval = standing?.approval ?: return null
        return withContext(Dispatchers.Default) { changesSince(approval.draft, opened.text, approval.files == standing.files) }
    }

    internal fun goTo(scene: Int) {
        val last = ready?.draft?.scenes?.lastIndex ?: return
        this.scene = scene.coerceIn(0, maxOf(0, last))
        draw()
    }

    /** [sentence]번째 문장에서 시작하는 판서를 그 때대로 다시 그린 뒤 전체를 보임 */
    internal fun replay(sentence: Int) = draw(sentence)

    /** 보고 있는 장면을 판서까지 다 그린 모습으로 보임. [sentence]가 있으면 그 문장의 판서부터 다시 그림 */
    private fun draw(sentence: Int? = null) {
        val before = drawing
        drawing =
            scope.launch {
                before?.cancelAndJoin()
                val ready = ready ?: return@launch
                val timed =
                    ready.opened.times.scenes
                        .getOrNull(scene)
                val picture = ready.picture
                if (timed == null || picture == null) return@launch hide()
                val whole = timed.start + maxOf(0.0, timed.length - 1)
                try {
                    picture.ready(whole)
                    unseen = false
                    val marks = sentence?.let { ready.opened.marksOf(scene, it) }.orEmpty()
                    if (marks.isNotEmpty()) {
                        val first = marks.minOf { it.begin }
                        val last = marks.maxOf { it.begin + it.duration }
                        val began = SystemClock.uptimeMillis()
                        while (true) {
                            val t = first + (SystemClock.uptimeMillis() - began)
                            if (t >= last + STAY_MS) break
                            seen = Seen(picture, minOf(t, last, whole))
                            delay(FRAME_MS)
                        }
                    }
                    seen = Seen(picture, whole)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // 화면 밖의 웹뷰가 던지는 예외가 저마다 다름. 까닭은 검사가 알렸음
                    hide()
                }
            }
    }

    private fun hide() {
        seen = null
        unseen = true
    }

    // ---------- 고치기 ----------

    internal inner class Editor(
        text: String,
    ) : SceneEdits(text, this@DraftViewModel.scope) {
        override val scene get() = this@DraftViewModel.scene

        override suspend fun revise(
            draft: LessonDraft,
            scene: Int,
        ) {
            val old = ready ?: return
            show(old.opened.revised(withContext(Dispatchers.Default) { draft.text }), old.standing, scene)
        }

        override fun failed() = say(R.string.edit_failed)

        /** [scene]번째 장면을 고칠 수 있게 적었는지 */
        fun has(scene: Int) = runCatching { draft.scene(scene) }.isSuccess

        /** [scene]번째 장면을 고침 */
        fun change(
            scene: Int,
            next: LessonDraft.(Int) -> LessonDraft,
        ) = work { apply(draft.next(scene), scene) }
    }

    internal fun write(writing: DraftWriting) {
        if (idle) this.writing = writing
    }

    internal fun endWriting() {
        writing = null
    }

    /** 고친 것을 파일에 씀. 오류가 있어도 저장함. [force]면 다른 프로그램이 고친 것도 덮어씀. 다 쓴 뒤 [then]을 함 */
    internal fun save(
        force: Boolean = false,
        then: () -> Unit = {},
    ) {
        val editor = editor ?: return
        asking = null
        if (!idle) return
        editor.work {
            val draft = editor.draft
            when (val saved = withContext(Dispatchers.IO) { saving.save(uri, draft.text, stamp, force) }) {
                is LessonSaved.Done -> {
                    stamp = saved.stamp
                    read = read?.copy(first = saved.stamp.lesson)
                    outside = false
                    editor.saved(draft)
                    say(R.string.save_done)
                    // 저장하는 동안 고친 것이 있으면 다시 물음
                    unlessDirty(then)
                }
                LessonSaved.Changed -> asking = DraftAsk.Changed(then)
                LessonSaved.NoPlace -> say(R.string.draft_no_write)
                LessonSaved.Failed -> say(R.string.draft_save_failed)
            }
        }
    }

    // ---------- 승인 ----------

    internal fun askApprove() {
        if (ready?.approvable == true) asking = if (editor?.isDirty == true) DraftAsk.SaveFirst else DraftAsk.Approve
    }

    /** 물은 것에 사용자가 「승인」을 눌렀을 때만 부름 */
    internal fun approve() {
        val ready = ready ?: return
        val editor = editor ?: return
        val shown = read ?: return
        val files = ready.standing?.files ?: return
        if (asking != DraftAsk.Approve || !ready.approvable || editor.isDirty || !idle) return
        asking = null
        editor.work {
            val approved =
                try {
                    glance() == shown &&
                        withContext(Dispatchers.IO) { approvals.approve(uri, shown.first, files, System.currentTimeMillis()) }
                } catch (e: LessonException) {
                    asking = DraftAsk.NotApproved(e.message.orEmpty())
                    return@work
                } catch (e: IOException) {
                    asking = DraftAsk.NotApproved(e.message.orEmpty())
                    return@work
                }
            if (approved) {
                val standing = standing()
                load = DraftLoad.Ready(ready.opened, ready.draft, ready.picture, standing, changesIn(ready.opened, standing))
                onlyChanged = false
            } else {
                reread()
                asking = DraftAsk.Moved
            }
        }
    }

    // ---------- 탭 ----------

    internal fun ask(ask: DraftAsk) {
        asking = ask
    }

    internal fun closeAsk() {
        asking = null
    }

    internal fun say(text: Int) {
        mutableEvents.trySend(DocumentEvent.Say(text))
    }

    override val names: Flow<String> = snapshotFlow { name }
    override val failed get() = load is DraftLoad.Lost
    override val asksOnLeave get() = editor?.run { isDirty || busy } == true
    override val losesMarks get() = editor?.isDirty == true

    override suspend fun awaitIdle() {
        snapshotFlow { editor?.busy != true }.first { it }
    }

    override fun leave(to: String?) = unlessDirty { mutableEvents.trySend(DocumentEvent.Leave(to)) }

    private fun unlessDirty(then: () -> Unit) {
        if (editor?.busy != true) {
            if (editor?.isDirty == true) asking = DraftAsk.Unsaved(then) else then()
            return
        }
        scope.launch {
            awaitIdle()
            unlessDirty(then)
        }
    }

    /** 저장하지 않은 것을 버리고 [then]을 함 */
    internal fun discard(then: () -> Unit) {
        val editor = editor ?: return
        asking = null
        editor.work {
            editor.discard()
            then()
        }
    }

    internal fun removeFromRecent() {
        closeScope.launch { recent.remove(uri) }
    }

    internal fun savePlace() {
        if (ready == null) return
        val scene = scene
        closeScope.launch { recent.savePosition(uri, scene, offsetInPage = 0f, zoom = 1f) }
    }

    override fun onCleared() {
        savePlace()
        closeScope.launch {
            scope.coroutineContext.job.cancelAndJoin()
            ready?.opened?.close()
        }
    }

    private companion object {
        const val NAMELESS = "강의 초안"

        /** 파일을 보는 사이 */
        const val LOOK_MS = 2000L

        /** 한 문장의 판서를 다 그린 뒤 나머지를 보이기까지 */
        const val STAY_MS = 600
        const val FRAME_MS = 16L
    }
}
