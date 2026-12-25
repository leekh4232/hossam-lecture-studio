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
import kr.hossam.lecturestudio.android.core.data.files.OpenedFile
import kr.hossam.lecturestudio.android.core.data.recent.RecentDocuments
import kr.hossam.lecturestudio.android.core.data.settings.AppSettings
import kr.hossam.lecturestudio.android.core.model.AppError
import kr.hossam.lecturestudio.android.core.model.Outcome
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.engine.lesson.LessonOpener
import kr.hossam.lecturestudio.android.engine.lesson.LessonPicture
import kr.hossam.lecturestudio.android.engine.lesson.LessonPlayer
import kr.hossam.lecturestudio.android.engine.lesson.OpenedLesson
import kr.hossam.lecturestudio.android.engine.lesson.VideoMaker
import kr.hossam.lecturestudio.android.feature.document.TabDocument
import kr.hossam.lecturestudio.android.feature.document.save.DocumentEvent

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

/** 강의 파일 하나(docs/LESSON.md). 읽기만 하고 고치지 않으며, 읽던 자리로 장면의 차례를 씀 */
class LessonViewModel(
    context: Context,
    internal val uri: Uri,
    private val files: DocumentFiles,
    private val recent: RecentDocuments,
    private val opener: LessonOpener,
    internal val maker: VideoMaker,
    settings: AppSettings,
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
        val player = ready?.player ?: return
        if (player.playing.value) player.pause() else player.play()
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
                    mutableEvents.trySend(DocumentEvent.Say(R.string.lesson_show_failed))
                    return@launch
                }
                // 그리는 사이에 다른 쪽으로 갔으면 그 쪽을 다시 그림
                drawing = null
                show()
                picture.prepareAfter(t)
            }
    }

    /** 이 강의를 영상으로 만듦. [captions]면 자막을 영상 안에도 넣음 */
    internal fun make(captions: Boolean) {
        if (!maker.make(uri, folder, name, captions)) mutableEvents.trySend(DocumentEvent.Say(R.string.make_busy))
    }

    // ---------- 탭 ----------

    override val names: Flow<String> = snapshotFlow { name }
    override val failed get() = load is LessonLoad.Lost
    override val asksOnLeave get() = false
    override val losesMarks get() = ink.canUndo

    override suspend fun awaitIdle() = Unit

    override fun leave(to: String?) {
        mutableEvents.trySend(DocumentEvent.Leave(to))
    }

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

    private companion object {
        const val FOLDER_FLAGS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
    }
}
