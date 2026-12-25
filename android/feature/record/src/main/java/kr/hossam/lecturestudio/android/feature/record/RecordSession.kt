package kr.hossam.lecturestudio.android.feature.record

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.projection.MediaProjection
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.view.Surface
import kr.hossam.lecturestudio.android.core.ui.RecordStage
import java.io.File
import java.io.IOException
import java.time.LocalDateTime

/** 녹화가 끝난 까닭 */
enum class RecordEnd {
    /** 화면이나 알림의 「끝」, 또는 최근 앱에서 지움 */
    USER,

    /** 시스템이나 상태 표시줄에서 화면 녹화를 그만둠 */
    REVOKED,
    NO_SPACE,
    FILE_LIMIT,

    /** 문서 자리만 자르는 그림 장치를 열지 못함. 도구가 들어간 영상을 대신 찍지 않음 */
    NO_CROP,
    ERROR,
}

/**
 * 녹화 한 번(ARCHITECTURE 「영상 녹화」). [prepare] → [run] → [release] 차례로, 화면을 막지 않는 스레드에서 부름.
 * [run]은 [end]가 정해질 때까지 돌아오지 않음
 */
internal class RecordSession(
    private val context: Context,
    private val projection: MediaProjection,
    private val sound: SoundChoice,
    private val document: String,
    private val stage: RecordStage,
) {
    private val clock = RecordClock()
    private val disk = videoDisk(context)
    private val sources = mutableListOf<SoundSource>()
    private var file: RecordFile? = null
    private var writer: Mp4Writer? = null
    private var video: Encoder? = null
    private var track: SoundTrack? = null
    private var input: Surface? = null
    private var camera: StageCamera? = null

    private var checkedAt = 0L

    /** 다른 앱으로 나가서 멈춤. 돌아와 문서가 다시 보이면 풀림 */
    @Volatile
    var away = false
        private set

    /** 참이면 일시 정지, 거짓이면 이어서. 손으로 정한 것이라 [away]가 풀려도 그대로임 */
    @Volatile
    var pause = false

    /** 정하면 끝냄 */
    @Volatile
    var end: RecordEnd? = null

    /** 저장하는 파일의 이름 */
    val fileName get() = file?.name.orEmpty()

    /** 지금까지의 길이(초) */
    @Volatile
    var seconds = 0L
        private set

    /** 넣으려던 소리 가운데 열지 못한 것이 있음 */
    val soundMissing get() = sources.size < listOf(sound.mic, sound.device).count { it }

    /** 코덱과 소리 장치, 파일을 미리 엶. 화면은 아직 받지 않음 */
    fun prepare() {
        if (sound.mic) openMic()?.let { sources += SoundSource(it, MIC_GAIN) }
        if (sound.device) openDevice(projection)?.let { sources += SoundSource(it, DEVICE_GAIN) }
        val file = RecordFile(context.contentResolver, videoName(LocalDateTime.now(), document)).also { file = it }
        val writer = Mp4Writer(file.descriptor.fileDescriptor, if (sources.isEmpty()) 1 else 2).also { writer = it }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        video = Encoder(codec, writer, clock::timeOf)
        val size = codec.sizeFor(stage.ratio ?: 1f)
        codec.configure(videoFormat(size), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val input = codec.createInputSurface().also { input = it }
        camera = StageCamera(context, projection, stage, input, size)
        codec.start()
        if (sources.isNotEmpty()) track = SoundTrack(sources, writer)
    }

    /** 부른 때의 화면부터 녹화함. 저장한 파일을 돌려주고, 남은 것이 없으면 null */
    fun run(): Uri? {
        try {
            track?.pull(keep = false)
            clock.start(now())
            file?.title = videoName(LocalDateTime.now(), document)
            camera?.start(document, now())
            while (end == null) step()
        } catch (_: RuntimeException) {
            // 코덱이나 파일이 고장 남. 그때까지 쓴 것은 살림
            end = RecordEnd.ERROR
        }
        return save()
    }

    private fun step() {
        val now = now()
        // 나갔다 오는 사이를 놓치지 않게, 돌아온 뒤에도 문서만 보일 때까지 멈춰 둠
        away = stage.away || away && camera?.isClear(now) == false
        // 첫 장을 내보내기 전에 문서가 덮이면(시스템의 전체 화면 안내) 소리도 기다렸다가 함께 시작함
        val waiting = camera?.run { !begun && !isClear(now) } == true
        if ((pause || away || waiting) != clock.paused) {
            if (clock.paused) {
                clock.resume(now)
                camera?.resume(now)
            } else {
                track?.feedRest(clock.timeOf(now))
                clock.pause(now)
                camera?.pause()
            }
        }
        if (!clock.paused) camera?.tick(now)
        val time = clock.timeOf(now)
        seconds = time / 1_000_000
        track?.run {
            pull(keep = !clock.paused)
            // 장치가 소리를 늦게 주므로 조금 뒤처져 섞음
            if (!clock.paused) feed(time - SOUND_DELAY)
            drain()
        }
        video?.drain(POLL)
        if (now - checkedAt < CHECK_EVERY) return
        checkedAt = now
        when {
            disk.space() < SPACE_TO_KEEP -> end = RecordEnd.NO_SPACE
            (writer?.bytes ?: 0) > MAX_FILE -> end = RecordEnd.FILE_LIMIT
        }
    }

    private fun save(): Uri? {
        val writer = writer ?: return null
        val time = clock.timeOf(now())
        try {
            if (!clock.paused) track?.feedRest(time)
            camera?.stop()
            video?.codec?.signalEndOfInputStream()
            val deadline = now() + FINISH_WITHIN
            var told = false
            while (now() < deadline && (video?.ended == false || track?.ended == false)) {
                track?.run {
                    feed(time)
                    if (!told) told = end()
                    drain()
                }
                video?.drain(POLL)
            }
        } catch (_: RuntimeException) {
            // 마지막 조각만 잃음
        }
        return try {
            if (writer.finish(time)) file?.publish() else null
        } catch (_: RuntimeException) {
            null
        }
    }

    /** 저장하지 못한 파일은 지움 */
    fun release() {
        val all =
            listOf(
                { sources.forEach { it.release() } },
                { track?.release() },
                { camera?.release() },
                { video?.release() },
                { input?.release() },
                { writer?.release() },
                { file?.close() },
            )
        for (close in all) {
            try {
                close()
            } catch (_: Exception) {
                // 고장 난 것 하나 때문에 나머지를 놓지 못하는 일이 없게 함
            }
        }
    }

    private companion object {
        const val POLL = 10_000L
        const val CHECK_EVERY = 1_000_000L
        const val FINISH_WITHIN = 3_000_000L
        const val SOUND_DELAY = 120_000L

        // PC판의 권장 크기와 같음
        const val MIC_GAIN = 1f
        const val DEVICE_GAIN = 0.7f

        /** 다 채우면 파일의 색인을 쓰지 못하므로 남겨 둘 자리 */
        const val SPACE_TO_KEEP = 500L * 1024 * 1024

        /** MediaMuxer가 만드는 MP4는 4GB를 넘지 못함 */
        const val MAX_FILE = 3_900L * 1024 * 1024
    }
}

/** 화면이 코덱에 닿을 때와 같은 단조 시계(마이크로초) */
private fun now() = System.nanoTime() / 1000

/** 영상이 놓일 저장소. 찾지 못하면 null */
internal fun videoDisk(context: Context): File? = context.getExternalFilesDir(null)

/** 남은 자리. 모르면 막지 않게 가장 큰 값 */
internal fun File?.space(): Long = this?.usableSpace ?: Long.MAX_VALUE

private fun MediaCodec.sizeFor(ratio: Float): Pair<Int, Int> {
    val able = codecInfo.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).videoCapabilities
    val sizes =
        listOf(1920, 1280).map { longest ->
            videoSize(ratio, longest, able?.widthAlignment ?: 2, able?.heightAlignment ?: 2)
        }
    return sizes.firstOrNull { (width, height) -> able?.isSizeSupported(width, height) != false } ?: sizes.last()
}

private fun videoFormat(size: Pair<Int, Int>) =
    MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, size.first, size.second).apply {
        setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
        setInteger(MediaFormat.KEY_BIT_RATE, 8_000_000)
        setInteger(MediaFormat.KEY_FRAME_RATE, 30)
        setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
    }

/** `Movies/Hossam Lecture Studio`의 영상 하나. [publish]할 때까지 다른 앱에 보이지 않음 */
private class RecordFile(
    private val resolver: ContentResolver,
    /** 확장자를 뺀 이름. [publish]할 때의 것으로 저장함 */
    var title: String,
) {
    var name = freeName()
        private set
    private val uri =
        resolver.insert(
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, VIDEO_TYPE)
                put(MediaStore.MediaColumns.RELATIVE_PATH, FOLDER)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            },
        ) ?: throw IOException("cannot create the video")
    val descriptor = resolver.openFileDescriptor(uri, "rw") ?: throw IOException("cannot open the video")
    private var published = false

    /** 이미 있는 이름이면 뒤에 (2)부터 붙임 */
    private fun freeName() =
        generateSequence(1) { it + 1 }
            .map { if (it == 1) "$title.mp4" else "$title ($it).mp4" }
            .first { !exists(it) }

    private fun exists(name: String): Boolean =
        resolver
            .query(
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                arrayOf(MediaStore.MediaColumns._ID),
                "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND ${MediaStore.MediaColumns.DISPLAY_NAME} = ?",
                arrayOf(FOLDER, name),
                null,
            )?.use { it.count > 0 } == true

    fun publish(): Uri {
        descriptor.close()
        published = true
        name = freeName()
        val values =
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
        resolver.update(uri, values, null, null)
        return uri
    }

    fun close() {
        descriptor.close()
        if (!published) resolver.delete(uri, null, null)
    }
}

internal const val VIDEO_TYPE = "video/mp4"

// MediaStore가 끝에 빗금을 붙여 적어 두므로 찾을 때도 같게 함
private val FOLDER = "${Environment.DIRECTORY_MOVIES}/Hossam Lecture Studio/"
