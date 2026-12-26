package kr.hossam.lecturestudio.android.feature.record

import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjection
import android.net.Uri
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.core.ui.RecordStage
import java.io.IOException

sealed interface RecordState {
    /** 준비하거나 저장하는 동안에도 참 */
    val busy get() = this !is Idle && this !is Done

    data object Idle : RecordState

    /** 시스템 허락을 받고 코덱과 소리 장치를 여는 중 */
    data object Preparing : RecordState

    /** 시작하기 전 3, 2, 1 */
    data class Counting(
        val left: Int,
    ) : RecordState

    /** 숫자를 지움. 화면은 지운 것이 그려지면 [ScreenRecorder.onCleared]를 부름 */
    data object Clearing : RecordState

    data class Recording(
        /** 손으로 멈춤 */
        val paused: Boolean,
        /** 다른 앱으로 나가 저절로 멈춤 */
        val away: Boolean,
        val seconds: Long,
        /** 마이크가 막혀 저절로 멈췄음을 알림 */
        val muted: Boolean = false,
    ) : RecordState

    data object Finishing : RecordState

    /** 끝남. 남은 영상이 없으면 [video]가 null */
    data class Done(
        val video: Uri?,
        val name: String,
        val end: RecordEnd,
        /** 넣으려던 소리 가운데 열지 못한 것이 있음 */
        val soundMissing: Boolean,
    ) : RecordState
}

/** [RecordService]가 녹화 상태를 얻는 곳. Application이 구현함 */
interface RecorderOwner {
    val recorder: ScreenRecorder
}

/** 영상 녹화(ARCHITECTURE 「영상 녹화」). 앱에 하나이고 화면이 다시 만들어져도 이어짐. 모두 메인 스레드에서 부름 */
class ScreenRecorder(
    private val context: Context,
) {
    private val scope = MainScope()
    private val mutableState = MutableStateFlow<RecordState>(RecordState.Idle)
    val state: StateFlow<RecordState> = mutableState.asStateFlow()

    /** 지금 보이는 문서의 파일 이름. 영상 이름에 씀 */
    var title: String? = null

    /** 녹화할 문서 자리. 준비를 시작할 때부터 끝날 때까지 문서 화면이 이것을 보고 발표 모드가 됨 */
    val stage = RecordStage()

    private var sound = SoundChoice(mic = false, device = false)
    private var document = ""
    private var job: Job? = null
    private var session: RecordSession? = null
    private var cleared = CompletableDeferred<Unit>()

    /** 지금 보이는 문서의 확장자를 뺀 이름. 문서가 없으면 앱 이름 */
    internal fun documentNow(): String =
        title
            ?.substringBeforeLast('.')
            ?.trim()
            .orEmpty()
            .ifEmpty { context.getString(R.string.app_name) }

    /** 시스템 허락 창의 답 [code]와 [data]로 시작함. [document]는 영상 이름에 넣을 문서 이름 */
    internal fun begin(
        code: Int,
        data: Intent,
        sound: SoundChoice,
        document: String,
    ) {
        // 허락 창에 다녀오는 사이에 문서가 닫혔으면 녹화할 것이 없음
        if (state.value !is RecordState.Idle || !stage.start()) return
        this.sound = sound
        this.document = document
        show(RecordState.Preparing)
        try {
            context.startForegroundService(RecordService.start(context, code, data, sound.any))
        } catch (_: IllegalStateException) {
            // 허락 창이 닫히는 사이에 앱이 뒤로 감
            fail()
        }
    }

    /** 서비스가 앞쪽으로 올라와 화면을 받을 수 있게 됨 */
    internal fun start(projection: MediaProjection) {
        if (state.value !is RecordState.Preparing || job?.isActive == true) return projection.stop()
        val stopped =
            object : MediaProjection.Callback() {
                override fun onStop() = finish(RecordEnd.REVOKED)
            }
        projection.registerCallback(stopped, Handler(Looper.getMainLooper()))
        val session = RecordSession(context, projection, sound, document, stage)
        job =
            scope.launch {
                var result: RecordState = RecordState.Idle
                try {
                    withContext(Dispatchers.IO) { session.prepare() }
                    countDown()
                    this@ScreenRecorder.session = session
                    val video = record(session)
                    result = RecordState.Done(video, session.fileName, session.end ?: RecordEnd.ERROR, session.soundMissing)
                } catch (_: CancellationException) {
                    // 시작하기 전에 그만둠. 남길 것이 없음
                } catch (_: NoCropException) {
                    result = FAILED.copy(end = RecordEnd.NO_CROP)
                } catch (_: IOException) {
                    result = FAILED
                } catch (_: RuntimeException) {
                    result = FAILED
                } finally {
                    this@ScreenRecorder.session = null
                    try {
                        toTheEnd { session.release() }
                    } finally {
                        projection.unregisterCallback(stopped)
                        projection.stop()
                        show(result)
                    }
                }
            }
    }

    /** 숫자를 다 지운 화면이 나올 때까지 기다림. 앱이 뒤에 있으면 답이 없지만 그때는 숫자도 화면에 없음 */
    private suspend fun countDown() {
        for (left in 3 downTo 1) {
            show(RecordState.Counting(left))
            delay(1_000)
        }
        cleared = CompletableDeferred()
        show(RecordState.Clearing)
        withTimeoutOrNull(CLEAR_WITHIN_MS) { cleared.await() }
    }

    private fun show(next: RecordState) {
        mutableState.value = next
        if (!next.busy || next is RecordState.Finishing) stage.stop()
    }

    private suspend fun record(session: RecordSession): Uri? =
        coroutineScope {
            val video = async(Dispatchers.IO) { session.run() }
            while (session.end == null) {
                show(stateOf(session))
                delay(TICK_MS)
            }
            show(RecordState.Finishing)
            video.await()
        }

    internal fun onCleared() {
        cleared.complete(Unit)
    }

    internal fun togglePause() {
        val session = session ?: return
        session.pause = !session.pause
        dismissMuted()
    }

    /** 마이크가 막혔다는 알림을 닫음. 멈춘 것은 그대로임 */
    internal fun dismissMuted() {
        val session = session ?: return
        session.muted = false
        show(stateOf(session))
    }

    private fun stateOf(session: RecordSession) = RecordState.Recording(session.pause, session.away, session.seconds, session.muted)

    /** 녹화를 끝내고 저장함. 아직 시작하기 전이면 그만둠 */
    internal fun finish(end: RecordEnd = RecordEnd.USER) {
        val session = session
        when {
            session != null -> if (session.end == null) session.end = end
            job?.isActive == true -> job?.cancel()
            state.value is RecordState.Preparing -> show(RecordState.Idle)
        }
    }

    internal fun fail() {
        show(FAILED)
    }

    /** 결과 창을 닫음 */
    internal fun dismiss() {
        if (state.value is RecordState.Done) show(RecordState.Idle)
    }

    private companion object {
        const val CLEAR_WITHIN_MS = 1_000L
        const val TICK_MS = 200L
        val FAILED = RecordState.Done(video = null, name = "", RecordEnd.ERROR, soundMissing = false)
    }
}
