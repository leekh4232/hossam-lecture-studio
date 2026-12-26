package kr.hossam.lecturestudio.android.feature.document.lesson

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kr.hossam.lecturestudio.android.core.data.files.DocumentFiles
import kr.hossam.lecturestudio.android.core.data.files.LessonSaved
import kr.hossam.lecturestudio.android.core.data.files.LessonSaving
import kr.hossam.lecturestudio.android.core.data.files.LessonStamp
import kr.hossam.lecturestudio.android.core.data.files.OpenedFile
import kr.hossam.lecturestudio.android.core.data.recent.RecentDocuments
import kr.hossam.lecturestudio.android.core.data.settings.AppSettings
import kr.hossam.lecturestudio.android.core.model.AppError
import kr.hossam.lecturestudio.android.core.model.Outcome
import kr.hossam.lecturestudio.android.core.model.lesson.LessonDraft
import kr.hossam.lecturestudio.android.core.model.lesson.LessonMark
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.engine.lesson.LessonOpener
import kr.hossam.lecturestudio.android.engine.lesson.LessonPicture
import kr.hossam.lecturestudio.android.engine.lesson.LessonPlayer
import kr.hossam.lecturestudio.android.engine.lesson.OpenedLesson
import kr.hossam.lecturestudio.android.engine.lesson.VideoMaker
import kr.hossam.lecturestudio.android.feature.document.TabDocument
import kr.hossam.lecturestudio.android.feature.document.save.DocumentEvent
import kr.hossam.lecturestudio.android.feature.document.save.refusal
import java.io.File
import java.util.UUID

/** 강의 화면에 보일 것 */
internal sealed interface LessonLoad {
    data object Checking : LessonLoad

    /** 파일을 열 수 없음 */
    data class Lost(
        val error: AppError,
    ) : LessonLoad

    /** lesson.json이 든 폴더를 읽을 권한이 없음 */
    data object NeedsFolder : LessonLoad

    /** 검사에서 찾은 문제 모두 */
    data class Faulty(
        val faults: List<String>,
    ) : LessonLoad

    class Ready(
        val opened: OpenedLesson,
        val picture: LessonPicture,
        val player: LessonPlayer,
    ) : LessonLoad
}

/** 고친 강의를 두고 사용자에게 물을 것. 저장한 뒤 [then]을 함 */
internal sealed interface EditAsk {
    val then: (() -> Unit)?

    /** 저장하지 않은 채 끝내거나 떠나려 함 */
    data class Unsaved(
        override val then: () -> Unit,
    ) : EditAsk

    /** 연 뒤에 다른 프로그램이 파일을 고쳤음 */
    data class Changed(
        override val then: (() -> Unit)?,
    ) : EditAsk

    /** 원래 자리에 쓸 수 없음 */
    data class NoPlace(
        override val then: (() -> Unit)?,
    ) : EditAsk

    /** 저장 공간이 모자라는 것처럼 쓰지 못했음. 원래 파일은 그대로임 */
    data class Failed(
        override val then: (() -> Unit)?,
    ) : EditAsk
}

/** 강의 파일 하나(docs/LESSON.md). 장면 편집([editor])에서 저장할 때만 파일을 고치며, 읽던 자리로 장면의 차례를 씀 */
class LessonViewModel(
    context: Context,
    internal val uri: Uri,
    private val files: DocumentFiles,
    private val recent: RecentDocuments,
    private val opener: LessonOpener,
    private val saving: LessonSaving,
    internal val maker: VideoMaker,
    settings: AppSettings,
    private val openUris: () -> List<String>,
    private val closeScope: CoroutineScope,
) : ViewModel(),
    TabDocument {
    private val app = context.applicationContext

    // 닫을 때 하던 일이 다 멈춘 뒤에 강의를 닫아야 해서 따로 둠
    private val scope = MainScope()
    internal val ink = LessonInk(settings, scope)

    /** 파일의 이름. 다 열면 강의의 제목 */
    internal var name by mutableStateOf("")
        private set
    internal var load by mutableStateOf<LessonLoad>(LessonLoad.Checking)
        private set

    /** 재생하는 자리(ms) */
    internal var now by mutableDoubleStateOf(0.0)
        private set

    /** 그림으로 보이는 시각. 쪽을 그리는 동안에는 [now]보다 늦음 */
    internal var shown by mutableDoubleStateOf(-1.0)
        private set
    internal var captions by mutableStateOf(false)
        private set

    /** 멈춤 문제에서 고른 보기(1부터). 그 장면을 떠나거나 다시 물으면 잊음 */
    internal var picked by mutableStateOf<Int?>(null)
        private set
    private var drawing: Job? = null
    private var folder: Uri? = null
    override var fingerprint: String? = null
        private set
    private val mutableEvents = Channel<DocumentEvent>(Channel.UNLIMITED)
    internal val events: Flow<DocumentEvent> = mutableEvents.receiveAsFlow()
    private val ready get() = load as? LessonLoad.Ready

    /** 장면 편집 중이면 있음 */
    internal var editor by mutableStateOf<LessonEditor?>(null)
        private set
    internal var asking by mutableStateOf<EditAsk?>(null)
        private set

    /** 연 때의 파일 */
    private var stamp = LessonStamp("")

    init {
        scope.launch { settings.all.collect(ink::follow) }
        check()
    }

    /** 원본을 다시 읽어 전체를 검사함 */
    internal fun check() {
        load = LessonLoad.Checking
        scope.launch {
            val scene =
                when (val file = withContext(Dispatchers.IO) { files.open(uri) }) {
                    is Outcome.Ok -> withContext(Dispatchers.IO) { file.value.use { record(it) } }
                    is Outcome.Failed -> {
                        load = LessonLoad.Lost(file.error)
                        return@launch
                    }
                }
            val stamp = withContext(Dispatchers.IO) { saving.stamp(uri) }
            val opened = opener.open(uri, folder)
            opened?.lesson?.let { if (it.title.isNotEmpty()) name = it.title }
            load =
                when {
                    opened == null -> LessonLoad.NeedsFolder
                    opened.errors.isNotEmpty() -> {
                        withContext(Dispatchers.IO) { opened.close() }
                        LessonLoad.Faulty(opened.errors.map { it.toString() })
                    }
                    else -> {
                        this@LessonViewModel.stamp = stamp.copy(lesson = opened.text)
                        val picture = LessonPicture(opened, captions).apply { asks = true }
                        ink.picture = picture
                        LessonLoad.Ready(opened, picture, LessonPlayer(app, opened, scope))
                    }
                }
            goTo(scene)
        }
    }

    /** 최근 목록에 넣고 전에 보던 장면을 돌려줌 */
    private suspend fun record(file: OpenedFile): Int {
        name = file.displayName
        val fingerprint = files.fingerprint(uri) ?: return 0
        this.fingerprint = fingerprint
        val position = recent.opened(file, fingerprint, files.hasKeptAccess(uri), System.currentTimeMillis())
        folder = recent.folder(uri)
        return position?.page ?: 0
    }

    /** lesson.json이 든 폴더를 고름 */
    internal fun pickFolder(tree: Uri) {
        scope.launch {
            withContext(Dispatchers.IO) { files.keepAccess(tree, FOLDER_FLAGS) }
            recent.saveFolder(uri, tree)
            check()
        }
    }

    // ---------- 재생 ----------

    internal val scene get() = ready?.opened?.times?.sceneAt(now) ?: 0

    internal fun toggle() {
        val (opened, _, player) = ready?.run { Triple(opened, picture, player) } ?: return
        when {
            player.playing.value -> player.pause()
            opened.errors.isNotEmpty() -> return
            else -> {
                editor?.pick(null)
                player.play()
            }
        }
        show()
    }

    internal fun seek(t: Double) {
        ready?.player?.seek(t)
        show()
    }

    /** [scene]번째 장면의 처음으로 감. 재생하고 있었으면 이어서 재생함 */
    internal fun goTo(scene: Int) {
        val times = ready?.opened?.times ?: return
        seek(times.scenes[scene.coerceIn(times.scenes.indices)].start)
    }

    internal fun step(next: Boolean) = goTo(if (next) scene + 1 else scene - 1)

    /** 멈춤 문제의 [choice]번째 보기를 고름. 정답을 보이는 때로 가서 멈춰 있음 */
    internal fun pick(choice: Int) {
        val asked = ready?.opened?.times?.askedAt(now) ?: return
        seek(asked.answered)
        remember(choice)
    }

    /** 멈춤 문제를 마치거나 건너뛰고 다음 장면을 재생함. 마지막 장면이면 끝에서 멈춤 */
    internal fun goOn() {
        val ready = ready ?: return
        val times = ready.opened.times
        val next = times.scenes[scene].end
        seek(next)
        if (next < times.total) ready.player.play()
    }

    private fun remember(choice: Int?) {
        picked = choice
        ready?.picture?.picked = choice
    }

    internal fun toggleCaptions() {
        captions = !captions
        ready?.picture?.captions = captions
    }

    /** 재생하는 자리에 맞춰 그림을 바꿈. 재생하는 동안에는 화면이 그려질 때마다 부름 */
    internal fun show() {
        val (opened, picture, player) = ready?.run { Triple(opened, picture, player) } ?: return
        val t = player.now
        val last = scene
        now = t
        if (picked != null && (scene != last || t < opened.times.scenes[scene].answered)) remember(null)
        if (picture.has(t)) {
            shown = t
            return
        }
        // 쪽을 그리는 동안에는 앞의 그림을 그대로 둠
        if (drawing?.isActive == true) return
        drawing =
            scope.launch {
                try {
                    picture.ready(t)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    player.pause()
                    say(R.string.lesson_show_failed)
                    return@launch
                }
                // 그리는 사이에 다른 쪽으로 갔으면 그 쪽을 다시 그림
                drawing = null
                show()
                try {
                    picture.prepareAfter(t)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // 그 장면이 되면 다시 읽어 보고 알림
                }
            }
    }

    /** 이 강의를 영상으로 만듦. [captions]면 자막을 영상 안에도 넣음 */
    internal fun make(captions: Boolean) {
        if (editor?.isDirty == true) return say(R.string.edit_save_first)
        if (!maker.make(uri, folder, name, captions)) say(R.string.make_busy)
    }

    internal fun say(text: Int) {
        mutableEvents.trySend(DocumentEvent.Say(text))
    }

    // ---------- 장면 편집 ----------

    private val screen =
        object : EditedScreen {
            override val ready get() = this@LessonViewModel.ready
            override val scene get() = this@LessonViewModel.scene
            override val now get() = this@LessonViewModel.now

            override fun say(text: Int) = this@LessonViewModel.say(text)

            override fun pause() {
                ready?.player?.pause()
                show()
            }

            override suspend fun revise(
                draft: LessonDraft,
                place: () -> Int,
            ) = this@LessonViewModel.revise(draft, place)
        }

    internal fun edit() {
        val ready = ready ?: return
        ready.player.pause()
        show()
        editor = LessonEditor(ready.opened.text, screen, scope)
    }

    /** 그림에서 누른 [mark]를 고름. 빈 곳(null)이면 고른 것을 놓음. 이 장면에서 고칠 수 있으면 참 */
    internal fun pickMark(mark: LessonMark?): Boolean {
        val own =
            ready
                ?.opened
                ?.times
                ?.scenes
                ?.get(scene)
                ?.ownMarks
                .orEmpty()
        val carried = mark != null && mark !in own
        if (carried) say(R.string.edit_carried)
        editor?.pick(mark?.at.takeUnless { carried })
        return mark != null && !carried
    }

    /** 고친 강의로 바꿈. 새 그림이 다 준비된 뒤에 바꿔 화면이 비지 않게 함 */
    private suspend fun revise(
        draft: LessonDraft,
        place: () -> Int,
    ) {
        val old = ready ?: return
        old.player.pause()
        val opened = old.opened.revised(withContext(Dispatchers.Default) { draft.text })
        val picture = LessonPicture(opened, captions, before = old.picture).apply { asks = true }
        var t: Double
        do {
            val seen = scene
            val before = old.opened.times.scenes[seen]
            val timed = opened.times.scenes[place()]
            val passed = if (timed.scene.id == before.scene.id) now - before.start else 0.0
            t = timed.start + passed.coerceIn(0.0, maxOf(0.0, timed.length - 1))
            drawing?.cancelAndJoin()
            drawing = null
            if (opened.errors.isEmpty()) picture.ready(t)
            // 그리는 사이에 다른 장면으로 갔으면 그 장면을 그림
        } while (scene != seen)
        // 검사하는 사이에 다시 재생했을 수 있음
        old.player.pause()
        ink.picture = picture
        picked = null
        load = LessonLoad.Ready(opened, picture, LessonPlayer(app, opened, scope))
        seek(t)
    }

    /** 고친 것을 파일에 씀. [force]면 다른 프로그램이 고친 것도 덮어씀. 다 쓴 뒤 [then]을 함 */
    internal fun save(
        force: Boolean = false,
        then: (() -> Unit)? = null,
    ) {
        val editor = editor ?: return
        asking = null
        editor.work {
            if (ready?.opened?.errors?.isNotEmpty() == true) return@work say(R.string.edit_faulty)
            val draft = editor.draft
            when (val saved = withContext(Dispatchers.IO) { saving.save(uri, draft.text, stamp, force) }) {
                is LessonSaved.Done -> {
                    stamp = saved.stamp
                    editor.saved(draft)
                    say(R.string.save_done)
                    // 저장하는 동안 고친 것이 있으면 다시 물음
                    then?.let(::unlessDirty)
                }
                LessonSaved.Changed -> asking = EditAsk.Changed(then)
                LessonSaved.NoPlace -> asking = EditAsk.NoPlace(then)
                LessonSaved.Failed -> asking = EditAsk.Failed(then)
            }
        }
    }

    /** 고친 강의 전체를 막 만든 파일 [target]에 묶고 그것을 이어서 엶 */
    internal fun saveAs(target: Uri) {
        val editor = editor ?: return dropPicked(target)
        asking = null
        editor.work {
            val refusal = files.refusal(target, uri, openUris())
            if (refusal != null) return@work say(refusal)
            val work = File(app.cacheDir, "lesson-${UUID.randomUUID()}")
            val draft = editor.draft
            val made =
                withContext(Dispatchers.IO) {
                    // 저장 창에서 확장자를 지우면 다른 프로그램이 강의로 알아보지 못함
                    val named = files.withExtension(target, "lecture")
                    files.keepAccess(named, FOLDER_FLAGS or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                    named.takeIf { saving.saveAs(uri, folder, draft.text, it, work) }
                }
            if (made == null) return@work say(R.string.save_failed)
            leaveFor(made, draft)
        }
    }

    /** [draft]를 묶은 [made]로 감. 묶는 동안 고친 것이 있으면 물음 */
    private fun leaveFor(
        made: Uri,
        draft: LessonDraft,
    ) {
        val leave = {
            editor = null
            mutableEvents.trySend(DocumentEvent.Leave(made.toString()))
            Unit
        }
        editor?.leave(kept = { draft }, ask = { asking = EditAsk.Unsaved(leave) }, then = leave)
    }

    /** 자리를 고르는 동안 앱이 다시 켜져 고치던 것을 잊었음. 저장 창이 만든 빈 파일 [target]을 지우고 알림 */
    private fun dropPicked(target: Uri) {
        scope.launch {
            withContext(Dispatchers.IO) { if (files.isEmpty(target)) files.delete(target) }
            say(R.string.edit_picked_late)
        }
    }

    /** 장면 편집을 끝냄. 저장하지 않은 것이 있으면 물음 */
    internal fun endEdit() = unlessDirty { editor = null }

    private fun unlessDirty(then: () -> Unit) {
        editor?.leave(ask = { asking = EditAsk.Unsaved(then) }, then = then) ?: then()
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

    internal fun closeAsk() {
        asking = null
    }

    // ---------- 탭 ----------

    override val names: Flow<String> = snapshotFlow { name }
    override val failed get() = load is LessonLoad.Lost
    override val asksOnLeave get() = editor?.run { isDirty || busy } == true
    override val losesMarks get() = ink.canUndo || editor?.isDirty == true

    override suspend fun awaitIdle() {
        editor?.awaitIdle()
    }

    override fun leave(to: String?) = unlessDirty { mutableEvents.trySend(DocumentEvent.Leave(to)) }

    internal fun removeFromRecent() {
        closeScope.launch { recent.remove(uri) }
    }

    fun onStop() {
        ready?.player?.pause()
        savePlace()
    }

    private fun savePlace() {
        if (ready == null) return
        val scene = scene
        closeScope.launch { recent.savePosition(uri, scene, offsetInPage = 0f, zoom = 1f) }
    }

    override fun onCleared() {
        savePlace()
        val ready = ready
        ready?.player?.pause()
        closeScope.launch {
            scope.coroutineContext.job.cancelAndJoin()
            ready?.opened?.close()
        }
    }
}

internal const val FOLDER_FLAGS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
