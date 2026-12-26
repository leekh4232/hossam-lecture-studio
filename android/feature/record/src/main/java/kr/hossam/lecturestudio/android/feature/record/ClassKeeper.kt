package kr.hossam.lecturestudio.android.feature.record

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioRecord
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kr.hossam.lecturestudio.android.core.data.files.ClassFolders
import kr.hossam.lecturestudio.android.core.data.files.ClassParts
import kr.hossam.lecturestudio.android.core.media.safeName
import kr.hossam.lecturestudio.android.core.model.classroom.CLASS_BYTES
import kr.hossam.lecturestudio.android.core.model.classroom.CLASS_FRAMES
import kr.hossam.lecturestudio.android.core.model.classroom.ClassClock
import kr.hossam.lecturestudio.android.core.model.classroom.ClassHead
import kr.hossam.lecturestudio.android.core.model.classroom.ClassNote
import kr.hossam.lecturestudio.android.core.model.classroom.ClassScribe
import kr.hossam.lecturestudio.android.core.model.classroom.ClassTape
import kr.hossam.lecturestudio.android.core.ui.ClassRefused
import kr.hossam.lecturestudio.android.core.ui.ClassView
import kr.hossam.lecturestudio.android.core.ui.R
import java.io.File
import java.io.IOException

sealed interface ClassState {
    /** 준비하거나 강의로 만드는 동안에도 참 */
    val busy get() = this !is Idle && this !is Told

    data object Idle : ClassState

    /** 문서를 복사하고 마이크를 여는 중 */
    data object Starting : ClassState

    data class Keeping(
        val paused: Boolean,
        val seconds: Long,
        /** 저절로 멈췄거나 이어 가지 못한 까닭의 문자열 자원. 알림 창을 닫으면 null */
        val notice: Int? = null,
    ) : ClassState

    /** 강의로 만드는 중 */
    data object Finishing : ClassState

    /** 끝남. 문자열 자원 [title]과 [detail]을 알리고, 강의를 만들었으면 그 [lesson]을 엶 */
    data class Told(
        val title: Int,
        val detail: Int? = null,
        val lesson: File? = null,
        /** 마무리하지 못한 수업이 있어 「다시 마무리」를 보임 */
        val again: Boolean = false,
    ) : ClassState
}

/** [ClassService]가 수업 저장의 상태를 얻는 곳. Application이 구현함 */
interface ClassKeeperOwner {
    val classKeeper: ClassKeeper
}

/**
 * 수업을 강의로 저장함(docs/LESSON.md 「수업을 강의로 저장하기」, PC판 desktop/src/shell/class.ts를 옮김). 앱에 하나이고 화면이 다시 만들어져도 이어짐.
 * 모두 메인 스레드에서 부름. 녹음과 판서는 기기 밖으로 보내지 않고 로그에도 적지 않음
 */
class ClassKeeper(
    private val context: Context,
    private val folders: ClassFolders,
) {
    private class Going(
        val view: ClassView,
        val folder: File,
        val parts: ClassParts,
        val notes: Channel<ClassNote>,
        val writing: Job,
        val clock: ClassClock,
        /** 강의 폴더에 복사한 것의 크기 */
        val copied: Long,
    ) {
        val tape = ClassTape(parts::sound)
        var listening: Listening? = null
        var notice: Int? = null

        /** 멈추거나 이어 가거나 끝내는 중 */
        var changing = false
    }

    private val scope = MainScope()
    private val mutableState = MutableStateFlow<ClassState>(ClassState.Idle)
    val state: StateFlow<ClassState> = mutableState.asStateFlow()
    val busy get() = state.value.busy

    /** 고른 마이크. 시스템이 정하게 두면 null */
    internal var mic: AudioDeviceInfo? = null
    private var going: Going? = null

    private var starting: Job? = null

    /** 시작하는 동안 그만둔 까닭. 사용자가 끝냈으면 null */
    private var stopped: Int? = null

    internal val isPrivate get() = folders.isPrivate

    internal suspend fun space() = withContext(Dispatchers.IO) { folders.space() }

    /**
     * 앱이 꺼져서 끝내지 못한 수업이 있으면 강의로 마무리하고 마지막 것의 결과를 알림. 앱을 켤 때 부름.
     * 이미 해 보다 막힌 것은 앱을 켤 때마다 다시 꺼지지 않게 남아 있다고만 알림
     */
    fun finishLeft() {
        val left = folders.left
        if (left.isEmpty()) return
        val (stuck, fresh) = left.partition(folders::hasTried)
        finishAll(fresh) { if (stuck.isEmpty()) it else leftFailed }
    }

    /** 사용자가 「다시 마무리」를 누름 */
    internal fun finishAgain() {
        dismiss()
        finishAll(folders.left) { it }
    }

    private fun finishAll(
        left: List<File>,
        told: (ClassState) -> ClassState,
    ) {
        if (state.value !is ClassState.Idle) return
        mutableState.value = ClassState.Finishing
        scope.launch {
            val made = left.map { finish(it, R.string.class_left_made, leftFailed) }
            mutableState.value = told(made.lastOrNull() ?: ClassState.Idle)
        }
    }

    private val leftFailed = ClassState.Told(R.string.class_left_failed, R.string.class_parts_left, again = true)

    // ---------- 시작 ----------

    internal fun begin(view: ClassView) {
        if (state.value !is ClassState.Idle) return
        mutableState.value = ClassState.Starting
        stopped = null
        starting =
            scope.launch {
                try {
                    context.startForegroundService(ClassService.start(context))
                    start(view)
                } catch (_: CancellationException) {
                    stopped?.let(::refuse) ?: run { mutableState.value = ClassState.Idle }
                } catch (e: ClassRefused) {
                    refuse(e.reason)
                } catch (_: IOException) {
                    refuse(R.string.class_failed_detail)
                } catch (_: IllegalStateException) {
                    // 시작하는 사이에 앱이 뒤로 감
                    refuse(R.string.class_failed_detail)
                }
            }
    }

    private fun refuse(reason: Int) {
        mutableState.value = ClassState.Told(R.string.class_failed, reason)
    }

    private suspend fun start(view: ClassView) {
        val clock = ClassClock()
        // 파일이 다 준비될 때까지 들은 것은 여기에 모임
        val notes = Channel<ClassNote>(Channel.UNLIMITED)
        val title = view.name.substringBeforeLast('.')
        val plain = safeName(title).trim().trimStart('.').ifEmpty { context.getString(R.string.app_name) }
        val folder = withContext(NonCancellable + Dispatchers.IO) { folders.create(plain) }
        var parts: ClassParts? = null
        try {
            val document = view.begin(folder, plain, ClassScribe(clock, { end(R.string.class_end_closed) }) { notes.trySend(it) })
            val copied = withContext(Dispatchers.IO) { folders.sizeOf(folder) }
            if (copied + SPARE > LARGEST) throw ClassRefused(R.string.class_document_big)
            val opened = withContext(NonCancellable + Dispatchers.IO) { folders.open(folder, ClassHead(title, document)) }
            parts = opened
            val record = openMicrophone() ?: throw ClassRefused(R.string.record_mic_busy)
            // 여는 사이에 그만두었으면 녹음하지 않음
            if (!currentCoroutineContext().isActive) {
                record.release()
                throw CancellationException()
            }
            val writing =
                scope.launch(Dispatchers.IO) {
                    try {
                        for (note in notes) opened.note(note)
                    } catch (_: IOException) {
                        scope.launch { end(R.string.class_end_error) }
                    }
                }
            val going = Going(view, folder, opened, notes, writing, clock, copied)
            this.going = going
            listen(going, record)
            show(going)
            scope.launch { watch(going) }
        } catch (e: Exception) {
            withContext(NonCancellable) {
                view.end()
                withContext(Dispatchers.IO) {
                    parts?.close()
                    folders.drop(folder)
                }
            }
            throw e
        }
    }

    // ---------- 녹음 ----------

    /** 연 마이크를 놓치지 않게 도중에 그만두지 않음 */
    private suspend fun openMicrophone(): AudioRecord? = withContext(NonCancellable + Dispatchers.IO) { openMic(mic) }

    private fun listen(
        going: Going,
        record: AudioRecord,
    ) {
        val now = SystemClock.uptimeMillis()
        going.tape.go(now)
        going.clock.go(now.toDouble())
        going.listening =
            Listening(
                record,
                going.tape,
                scope,
                onLost = { stop(going, R.string.class_lost) },
                onFailed = { end(R.string.class_end_error) },
            )
    }

    internal fun togglePause() {
        val going = going ?: return
        if (going.listening != null) return stop(going, notice = null)
        if (going.changing) return
        going.changing = true
        scope.launch {
            val record = openMicrophone()
            going.notice = if (record == null) R.string.class_resume_failed else null
            if (record != null) listen(going, record)
            going.changing = false
            show(going)
        }
    }

    private fun stop(
        going: Going,
        notice: Int?,
    ) {
        if (going.changing || going.listening == null) return
        going.changing = true
        scope.launch {
            pause(going)
            going.notice = notice
            going.changing = false
            show(going)
        }
    }

    /** 지금 멈추고 마이크를 놓음 */
    private suspend fun pause(going: Going) {
        val listening = going.listening ?: return
        val now = SystemClock.uptimeMillis()
        listening.stop()
        going.listening = null
        val ms =
            try {
                going.tape.pause(now)
            } catch (_: IOException) {
                // 남은 침묵을 쓰지 못함. 그 앞까지로 끝냄
                end(R.string.class_end_error)
                going.tape.ms
            }
        going.clock.pause(now.toDouble(), ms.toDouble())
    }

    internal fun dismissNotice() {
        val going = going ?: return
        going.notice = null
        show(going)
    }

    private fun show(going: Going) {
        if (going !== this.going || state.value is ClassState.Finishing) return
        val ms = going.clock.ms(SystemClock.uptimeMillis().toDouble())
        mutableState.value = ClassState.Keeping(going.listening == null, (ms / 1000).toLong(), going.notice)
    }

    /** 시간을 보이고, 자리가 모자라거나 강의 파일의 상한에 가까우면 끝냄 */
    private suspend fun watch(going: Going) {
        var ticks = 0
        while (going === this.going && state.value is ClassState.Keeping) {
            if (ticks++ % TICKS_TO_LOOK == 0) {
                val sound = going.clock.ms(SystemClock.uptimeMillis().toDouble()).toLong() * CLASS_FRAMES * CLASS_BYTES
                when {
                    // 장면으로 나누는 동안 녹음이 두 벌임
                    space() < SPACE_LEFT + sound -> return end(R.string.class_end_space)
                    going.copied + sound + SPARE > LARGEST -> return end(R.string.class_end_limit)
                }
            }
            if (!going.changing) show(going)
            delay(TICK_MS)
        }
    }

    // ---------- 끝 ----------

    /** 끝내고 강의로 만듦. 아직 시작하는 중이면 그만둠. 저절로 끝나면 [why]에 까닭 */
    internal fun end(why: Int? = null) {
        if (state.value is ClassState.Starting) {
            stopped = why
            starting?.cancel()
            return
        }
        val going = going ?: return
        if (state.value !is ClassState.Keeping) return
        mutableState.value = ClassState.Finishing
        scope.launch {
            // 멈추거나 이어 가던 것을 마침
            while (going.changing) delay(TICK_MS)
            pause(going)
            going.view.end()
            going.notes.close()
            going.writing.join()
            this@ClassKeeper.going = null
            try {
                withContext(Dispatchers.IO) { going.parts.close() }
            } catch (_: IOException) {
                // 마지막 조각을 쓰지 못함. 그 앞까지로 만듦
            }
            mutableState.value =
                finish(
                    going.folder,
                    why ?: R.string.class_saved,
                    ClassState.Told(R.string.class_finish_failed, R.string.class_parts_left, again = true),
                )
        }
    }

    private suspend fun finish(
        folder: File,
        made: Int,
        failed: ClassState,
    ): ClassState =
        try {
            val lesson = withContext(Dispatchers.IO) { folders.finish(folder) }
            if (lesson != null) ClassState.Told(made, lesson = lesson) else ClassState.Told(R.string.class_nothing)
        } catch (_: IOException) {
            failed
        } catch (_: OutOfMemoryError) {
            // 판서가 아주 많은 수업. 녹음과 판서는 폴더에 남아 있음
            failed
        }

    /** 결과 창을 닫음 */
    internal fun dismiss() {
        if (state.value is ClassState.Told) mutableState.value = ClassState.Idle
    }

    private companion object {
        const val TICK_MS = 200L

        /** 10초 */
        const val TICKS_TO_LOOK = 50
        const val SPACE_LEFT = 500L shl 20

        /** 강의 파일(.lecture)의 상한(docs/LESSON.md 「파일 경로」)과, 그 앞에 남겨 두는 자리 */
        const val LARGEST = 2L shl 30
        const val SPARE = 64L shl 20
    }
}

/** 마이크 하나를 [tape]에 적음. 소리가 끊기거나 시스템이 막으면 [onLost], 쓰지 못하면 [onFailed]를 [scope]에서 한 번 부름 */
private class Listening(
    private val record: AudioRecord,
    private val tape: ClassTape,
    private val scope: CoroutineScope,
    onLost: () -> Unit,
    onFailed: () -> Unit,
) {
    @Volatile
    private var stopping = false
    private val buffer = ShortArray(SAMPLE_RATE / 10)
    private var pulls = 0

    private val job =
        scope.launch(Dispatchers.IO) {
            try {
                while (!stopping) {
                    if (!pull() || tape.isLost(SystemClock.uptimeMillis()) || pulls++ % PULLS_TO_LOOK == 0 && record.isSilenced) {
                        scope.launch { onLost() }
                        return@launch
                    }
                    delay(PULL_MS)
                }
                pull()
            } catch (_: IOException) {
                scope.launch { onFailed() }
            }
        }

    /** 그동안 온 소리를 적음. 마이크가 빠졌으면 거짓 */
    private fun pull(): Boolean {
        while (true) {
            val count = record.read(buffer, 0, buffer.size, AudioRecord.READ_NON_BLOCKING)
            if (count <= 0) return count == 0
            tape.hear(buffer, count, SystemClock.uptimeMillis())
        }
    }

    /** 남은 소리까지 적고 마이크를 놓음 */
    suspend fun stop() {
        stopping = true
        job.join()
        withContext(Dispatchers.IO) { record.release() }
    }

    private companion object {
        const val PULL_MS = 50L

        /** 0.5초 */
        const val PULLS_TO_LOOK = 10
    }
}
