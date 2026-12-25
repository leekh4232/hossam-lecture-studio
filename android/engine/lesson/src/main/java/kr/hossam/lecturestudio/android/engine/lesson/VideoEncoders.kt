package kr.hossam.lecturestudio.android.engine.lesson

import android.media.MediaCodec
import android.media.MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
import android.media.MediaCodecInfo.CodecProfileLevel.AACObjectLC
import android.media.MediaCodecList
import android.media.MediaFormat
import kr.hossam.lecturestudio.android.core.media.Encoder
import kr.hossam.lecturestudio.android.core.media.Mp4Writer
import kr.hossam.lecturestudio.android.core.model.lesson.LessonException
import kr.hossam.lecturestudio.android.core.model.lesson.LessonVideo
import java.io.FileDescriptor
import java.io.IOException
import java.nio.ByteOrder

/** 강의 영상의 화면 압축기와 소리 압축기, 그 결과를 담는 [file]. 한 장씩 차례로 넣음 */
internal class VideoEncoders(
    file: FileDescriptor,
    private val video: LessonVideo,
) : AutoCloseable {
    private val writer = Mp4Writer(file, trackCount = 2)
    private val picture = Encoder(pictureCodec(video), writer)
    private var packets = 0L
    private val sound: Encoder

    /** 넣은 샘플 수 */
    private var samples = 0L

    val bytes get() = writer.bytes

    init {
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        sound = Encoder(codec, writer) { packetTime(codec) }
        try {
            codec.configure(soundFormat(), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            picture.codec.start()
            codec.start()
        } catch (e: IllegalStateException) {
            close()
            throw e
        }
    }

    /** 소리 압축기는 앞에 빈 소리를 덧붙임. 그만큼 당겨야 음성이 정한 시각에 나고, 0보다 앞의 것은 [Encoder]가 버림 */
    private fun packetTime(codec: MediaCodec): Long {
        val added = codec.outputFormat.getInteger(MediaFormat.KEY_ENCODER_DELAY, USUAL_DELAY)
        return (packets++ * PACKET - added) * 1_000_000 / RATE
    }

    /** [index]번째 장 */
    fun addFrame(
        index: Int,
        frames: VideoFrames,
    ) {
        val codec = picture.codec
        val at = inputOf(codec)
        // 그림으로 얻기 전에 재야 함. 뒤에 얻으면 그림을 쓸 수 없게 됨
        val size = codec.getInputBuffer(at)!!.capacity()
        frames.put(codec.getInputImage(at) ?: throw IOException("no image to fill"))
        codec.queueInputBuffer(at, 0, size, timeOf(index), 0)
    }

    /** 왼쪽과 오른쪽을 번갈아 적은 소리 */
    fun addSound(stereo: ShortArray) {
        val codec = sound.codec
        var done = 0
        while (done < stereo.size) {
            val at = inputOf(codec)
            val room = codec.getInputBuffer(at)!!.order(ByteOrder.nativeOrder()).asShortBuffer()
            val count = minOf(room.remaining() / 2 * 2, stereo.size - done)
            room.put(stereo, done, count)
            codec.queueInputBuffer(at, 0, count * Short.SIZE_BYTES, samples * 1_000_000 / RATE, 0)
            samples += count / 2
            done += count
        }
    }

    /** 모두 [frames]장. 남은 것을 받아 파일을 끝맺음 */
    fun finish(frames: Int) {
        for (codec in listOf(picture.codec, sound.codec)) {
            codec.queueInputBuffer(inputOf(codec), 0, 0, timeOf(frames), MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        }
        waitFor { if (picture.ended && sound.ended) true else null }
        if (!writer.finish(timeOf(frames))) throw IOException("nothing was written")
    }

    private fun timeOf(frame: Int) = frame * 1_000_000L / video.fps

    private fun inputOf(codec: MediaCodec): Int = waitFor { codec.dequeueInputBuffer(0).takeIf { it >= 0 } }

    /** 압축기에서 나온 것을 옮기며 [ready]가 값을 줄 때까지 기다림 */
    private fun <T : Any> waitFor(ready: () -> T?): T {
        val until = System.nanoTime() + STUCK_NS
        while (true) {
            ready()?.let { return it }
            picture.drain(POLL_US)
            sound.drain(0)
            if (System.nanoTime() > until) throw IOException("the encoder is stuck")
        }
    }

    override fun close() {
        picture.release()
        sound.release()
        writer.release()
    }

    private companion object {
        /** AAC 한 토막의 샘플 수 */
        const val PACKET = 1024L

        /** 안드로이드에 든 압축기가 덧붙이는 길이. 알려 주지 않는 기기에서 씀 */
        const val USUAL_DELAY = 2048
        const val POLL_US = 2_000L
        const val STUCK_NS = 20_000_000_000L
    }
}

private fun soundFormat() =
    MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 2).apply {
        setInteger(MediaFormat.KEY_BIT_RATE, 320_000)
        setInteger(MediaFormat.KEY_AAC_PROFILE, AACObjectLC)
    }

private fun pictureCodec(video: LessonVideo): MediaCodec {
    val type = MediaFormat.MIMETYPE_VIDEO_AVC
    val (info, able) =
        MediaCodecList(MediaCodecList.REGULAR_CODECS)
            .codecInfos
            .filter { it.isEncoder && type in it.supportedTypes }
            .map { it to it.getCapabilitiesForType(type) }
            .find { (_, able) ->
                COLOR_FormatYUV420Flexible in able.colorFormats &&
                    able.videoCapabilities?.isSizeSupported(video.width, video.height) == true
            } ?: throw LessonException("이 기기는 ${video.width}×${video.height} 영상을 만들지 못합니다")
    val format =
        MediaFormat.createVideoFormat(type, video.width, video.height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
            setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
            setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            setInteger(MediaFormat.KEY_BIT_RATE, able.videoCapabilities!!.bitrateRange.clamp(video.bitRate))
            setInteger(MediaFormat.KEY_FRAME_RATE, video.fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            // 실시간이 아니므로 다른 일에 양보함
            setInteger(MediaFormat.KEY_PRIORITY, 1)
        }
    return MediaCodec.createByCodecName(info.name).apply { configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE) }
}

/** PC판과 같음 */
private val LessonVideo.bitRate: Int
    get() {
        val base =
            when {
                minOf(width, height) <= 720 -> 5_000_000
                minOf(width, height) <= 1080 -> 8_000_000
                else -> 16_000_000
            }
        return if (fps > 30) base / 2 * 3 else base
    }
