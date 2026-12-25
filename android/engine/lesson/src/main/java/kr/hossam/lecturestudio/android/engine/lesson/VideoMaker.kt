package kr.hossam.lecturestudio.android.engine.lesson

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.PowerManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kr.hossam.lecturestudio.android.core.media.MovieFile
import kr.hossam.lecturestudio.android.core.media.safeName
import kr.hossam.lecturestudio.android.core.media.space
import kr.hossam.lecturestudio.android.core.media.videoDisk
import kr.hossam.lecturestudio.android.core.model.lesson.LessonException
import kr.hossam.lecturestudio.android.core.model.lesson.chapterText
import kr.hossam.lecturestudio.android.core.model.lesson.srtOf

/** [VideoMaker]가 앱에서 하나뿐이라 서비스가 Application에서 찾음 */
interface VideoMakerOwner {
    val videoMaker: VideoMaker
}

sealed interface MakeState {
    data object Idle : MakeState

    /** [percent]는 다 된 정도, [scenesLeft]는 다 그리지 않은 장면의 수. 강의를 검사하는 동안에는 둘 다 null */
    data class Making(
        val title: String,
        val percent: Int?,
        val scenesLeft: Int?,
    ) : MakeState

    data class Done(
        val video: Uri,
        val name: String,
        /** 챕터 목록을 저장한 자리. 챕터가 없으면 null */
        val chapters: String?,
    ) : MakeState

    data class Failed(
        val reason: String,
    ) : MakeState

    data object Cancelled : MakeState
}

/**
 * 강의 파일을 영상으로 만듦(docs/LESSON.md 「영상 만들기」). 화면을 찍지 않고 시각마다 그려 묶으므로, 앱이 뒤로 가거나 화면이 꺼져도
 * [MakeService]가 붙들어 이어감. 한 번에 하나만 만듦. [scope]는 화면을 막지 않는 스레드여야 함
 */
class VideoMaker(
    private val context: Context,
    private val opener: LessonOpener,
    private val scope: CoroutineScope,
) {
    private val mutableState = MutableStateFlow<MakeState>(MakeState.Idle)
    val state = mutableState.asStateFlow()
    val busy get() = state.value is MakeState.Making
    private var job: Job? = null

    /** 그만둔 까닭. 사용자가 취소했으면 null */
    @Volatile
    private var stopReason: String? = null

    /**
     * [uri]의 강의를 원본에서 다시 열어 영상으로 만듦. [captions]면 자막을 화면에도 넣음. [name]은 제목을 읽기 전에 보일 이름.
     * 이미 만들고 있으면 거짓
     */
    fun make(
        uri: Uri,
        folder: Uri?,
        name: String,
        captions: Boolean,
    ): Boolean {
        if (busy) return false
        mutableState.value = MakeState.Making(name, percent = null, scenesLeft = null)
        stopReason = null
        job =
            scope.launch {
                mutableState.value =
                    try {
                        awake { make(uri, folder, captions) }
                    } catch (_: CancellationException) {
                        stopReason?.let(MakeState::Failed) ?: MakeState.Cancelled
                    } catch (e: LessonException) {
                        MakeState.Failed(e.message.orEmpty())
                    } catch (e: Exception) {
                        // 압축기와 저장소가 던지는 예외는 기기마다 다름
                        MakeState.Failed("영상을 압축하거나 저장하지 못했습니다(${e.message ?: e.javaClass.simpleName})")
                    }
            }
        MakeService.start(context)
        return true
    }

    fun cancel() {
        job?.cancel()
    }

    /** 시스템이 더 이어가지 못하게 함 */
    internal fun stop(reason: String) {
        stopReason = reason
        cancel()
    }

    /** 끝난 것을 사용자가 보았음 */
    fun forget() {
        if (busy) return
        mutableState.value = MakeState.Idle
        MakeService.clear(context)
    }

    /** 화면이 꺼져도 기기가 잠들지 않게 함 */
    @SuppressLint("WakelockTimeout")
    private suspend fun <T> awake(work: suspend () -> T): T {
        val lock = context.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "hossam:lesson-video")
        // 서비스의 시간 제한이 끝을 정하므로 여기서는 두지 않음
        lock.acquire()
        try {
            return work()
        } finally {
            lock.release()
        }
    }

    private suspend fun make(
        uri: Uri,
        folder: Uri?,
        captions: Boolean,
    ): MakeState.Done {
        if (videoDisk(context).space() < SPACE_TO_START) throw LessonException("저장 공간이 1GB보다 적게 남아 영상을 만들지 못합니다")
        val opened = opener.open(uri, folder) ?: throw LessonException("강의 폴더를 읽을 수 없습니다")
        try {
            if (opened.errors.isNotEmpty()) throw LessonException(opened.errors.joinToString("\n"))
            val lesson = opened.lesson!!
            val file = MovieFile(context.contentResolver, safeName(lesson.title))
            try {
                VideoEncoders(file.descriptor.fileDescriptor, lesson.video).use { draw(opened, it, captions) }
                val said = opened.times.captions
                val chapters = opened.chapters
                val video =
                    file.publish(
                        if (said.isEmpty()) null else srtOf(said),
                        if (chapters.isEmpty()) null else chapterText(chapters, opened.times.total),
                    )
                return MakeState.Done(video, file.name, file.chaptersPath)
            } finally {
                file.close()
            }
        } finally {
            opened.close()
        }
    }

    private suspend fun draw(
        opened: OpenedLesson,
        encoders: VideoEncoders,
        captions: Boolean,
    ) {
        val lesson = opened.lesson!!
        val video = lesson.video
        val total = opened.frames
        val picture = LessonPicture(opened, captions)
        val sound = LessonSound(opened)
        val bitmap = Bitmap.createBitmap(video.width, video.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val frames = VideoFrames(video.width, video.height)
        val disk = videoDisk(context)
        var shown: Any? = null
        var heard = 0L
        for (i in 0 until total) {
            currentCoroutineContext().ensureActive()
            val t = i * 1000.0 / video.fps
            // 바뀐 것이 없으면 앞 장을 다시 씀
            val key = picture.keyAt(t)
            if (key != shown) {
                picture.ready(t)
                picture.draw(canvas, t)
                frames.take(bitmap)
                shown = key
            }
            encoders.addFrame(i, frames)
            val until = LessonSound.sampleAt((i + 1) * 1000.0 / video.fps)
            val samples = ShortArray((until - heard).toInt() * 2)
            sound.read(heard, samples)
            encoders.addSound(samples)
            heard = until
            if (i % video.fps == 0) {
                if (disk.space() < SPACE_TO_KEEP) throw LessonException("저장 공간이 모자라 영상 만들기를 멈췄습니다")
                if (encoders.bytes > MAX_FILE) throw LessonException("영상이 4GB를 넘어 만들지 못합니다. 강의를 나누세요")
            }
            val now = MakeState.Making(lesson.title, i * 100 / total, lesson.scenes.size - opened.times.sceneAt(t))
            mutableState.value = now
        }
        encoders.finish(total)
    }

    private companion object {
        const val SPACE_TO_START = 1024L * 1024 * 1024
        const val SPACE_TO_KEEP = 500L * 1024 * 1024

        /** MediaMuxer가 만드는 MP4는 4GB를 넘지 못함 */
        const val MAX_FILE = 3_900L * 1024 * 1024
    }
}
