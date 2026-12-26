package kr.hossam.lecturestudio.android.engine.lesson

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTimestamp
import android.media.AudioTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 강의를 재생하는 시계. 소리 장치가 실제로 낸 샘플의 수가 기준이고, 쪽과 판서와 자막이 [now]를 따름.
 * 모두 메인 스레드에서 부르고, 소리는 [scope]의 다른 스레드에서 채움
 */
class LessonPlayer(
    context: Context,
    private val opened: OpenedLesson,
    private val scope: CoroutineScope,
) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val sound = LessonSound(opened)
    private val mutablePlaying = MutableStateFlow(false)
    val playing = mutablePlaying.asStateFlow()

    /** 멈춰 있을 때의 자리(ms) */
    private var at = 0.0
    private var run: Run? = null
    private var job: Job? = null

    private val attributes =
        AudioAttributes
            .Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()

    // 전화가 오거나 다른 앱이 소리를 내면 멈춤
    private val focus =
        AudioFocusRequest
            .Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attributes)
            .setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener { if (it < 0) pause() }
            .build()

    /** 지금 보일 시각(ms) */
    val now: Double get() = run?.now() ?: at

    fun play() {
        if (mutablePlaying.value) return
        if (at >= opened.times.total) at = 0.0
        // 멈춤 문제의 답을 기다리는 중
        if (opened.times.askedAt(at) != null) return
        audio.requestAudioFocus(focus)
        start()
    }

    /** 멈추고 [now]에 머묾 */
    fun pause() {
        if (!mutablePlaying.value) return
        stop()
        audio.abandonAudioFocusRequest(focus)
    }

    /** [t]로 감. 재생하고 있었으면 이어서 재생함 */
    fun seek(t: Double) {
        val playing = mutablePlaying.value
        if (playing) stop()
        at = t.coerceIn(0.0, opened.times.total)
        if (!playing) return
        if (opened.times.askedAt(at) == null) start() else audio.abandonAudioFocusRequest(focus)
    }

    private fun start() {
        mutablePlaying.value = true
        val before = job
        val from = at
        job =
            scope.launch {
                before?.cancelAndJoin()
                val made = Run(from)
                try {
                    run = made
                    at = if (made.play()) made.end else made.now()
                } finally {
                    if (run === made) run = null
                    made.release()
                }
                mutablePlaying.value = false
                audio.abandonAudioFocusRequest(focus)
            }
    }

    private fun stop() {
        at = now
        run?.silence()
        run = null
        job?.cancel()
        mutablePlaying.value = false
    }

    /** [from]ms부터 한 번에 이어서 재생하는 것 */
    private inner class Run(
        private val from: Double,
    ) {
        /** 강의의 끝이나 멈춤 문제의 답을 기다릴 때 */
        val end = opened.times.nextStop(from)
        private val first = LessonSound.sampleAt(from)
        private val track =
            AudioTrack
                .Builder()
                .setAudioAttributes(attributes)
                .setAudioFormat(
                    AudioFormat
                        .Builder()
                        .setSampleRate(RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .build(),
                ).setBufferSizeInBytes(BUFFERED * 2 * Short.SIZE_BYTES)
                .build()
        private val stamp = AudioTimestamp()
        private var last = 0L

        @Synchronized
        fun now(): Double {
            // 장치가 알려 주는 때가 귀에 들리는 때에 가장 가까움. 시작한 직후에는 아직 없음
            val heard =
                if (track.getTimestamp(stamp) && stamp.framePosition > 0) {
                    stamp.framePosition + (System.nanoTime() - stamp.nanoTime) * RATE / 1_000_000_000
                } else {
                    // 부호 없는 32비트 수임
                    track.playbackHeadPosition.toLong() and 0xFFFFFFFFL
                }
            // 두 가지를 오가도 뒤로 가지 않게 함
            last = maxOf(last, heard)
            return LessonSound.msAfter(from, last, end)
        }

        /** [end]까지 다 냈으면 참 */
        suspend fun play(): Boolean =
            withContext(Dispatchers.IO) {
                val samples = ShortArray(CHUNK * 2)
                val last = LessonSound.sampleAt(end)
                var next = first
                var scene = -1
                track.play()
                // 마지막 소리가 다 나올 때까지 빈 소리를 이어 넣음. 장치가 때를 알려 주지 않아도 끝나게 함
                while (isActive && next < last + RATE && (next < last || now() < end)) {
                    try {
                        sound.read(next, samples)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // 검사한 뒤에 사라진 음성은 소리 없이 지나감. 해독기마다 던지는 예외가 다름
                    }
                    if (track.write(samples, 0, samples.size) < 0) return@withContext false
                    next += CHUNK
                    val at = opened.times.sceneAt(next * 1000.0 / RATE)
                    if (at != scene) {
                        scene = at
                        launch { sound.prepareAfter(next * 1000.0 / RATE) }
                    }
                }
                true
            }

        /** 넣어 둔 소리까지 바로 그침. 채우던 스레드도 풀려남 */
        fun silence() {
            track.pause()
            track.flush()
        }

        fun release() = track.release()
    }

    private companion object {
        /** 소리 장치에 미리 넣어 두는 샘플 수(0.2초) */
        const val BUFFERED = RATE / 5
        const val CHUNK = RATE / 50
    }
}
