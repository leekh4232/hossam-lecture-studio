package kr.hossam.lecturestudio.android.feature.record

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import kr.hossam.lecturestudio.android.core.media.Encoder
import kr.hossam.lecturestudio.android.core.media.Mp4Writer
import java.nio.ByteOrder

/** 소리를 받는 장치 하나 */
internal class SoundSource(
    private val record: AudioRecord,
    private val gain: Float,
) {
    private val queue = SoundQueue()
    private val buffer = ShortArray(SAMPLE_RATE / 10)

    /** 그동안 온 소리를 받아 둠. [keep]이 거짓이면 버림 */
    fun pull(keep: Boolean) {
        while (true) {
            val count = record.read(buffer, 0, buffer.size, AudioRecord.READ_NON_BLOCKING)
            if (count <= 0) break
            if (keep) queue.add(buffer, count, record.channelCount)
        }
        if (!keep) queue.clear()
    }

    fun addTo(mix: FloatArray) = queue.addTo(mix, gain)

    val isSilenced get() = record.isSilenced

    fun release() = record.release()
}

/** 시스템이 이 앱에 소리 없는 것만 주는지: 전화 같은 다른 앱이 마이크를 가져갔거나, 「마이크 액세스」가 꺼져 있음 */
internal val AudioRecord.isSilenced get() = activeRecordingConfiguration?.isClientSilenced == true

/** 장치들의 소리를 섞어 AAC 트랙 하나로 만듦 */
internal class SoundTrack(
    private val sources: List<SoundSource>,
    writer: Mp4Writer,
) {
    private val encoder = Encoder(soundEncoder(), writer)
    private val mix = FloatArray(CHUNK * 2)
    private val pcm = ShortArray(mix.size)

    // 코덱에 넣은 길이. 스테레오 한 쌍의 수
    private var fed = 0L

    val ended get() = encoder.ended

    fun pull(keep: Boolean) = sources.forEach { it.pull(keep) }

    /** 영상의 [until]마이크로초까지 섞어 넣음 */
    fun feed(until: Long) {
        while (micros(fed + CHUNK) <= until) {
            val at = encoder.codec.dequeueInputBuffer(0)
            if (at < 0) return
            mix.fill(0f)
            sources.forEach { it.addTo(mix) }
            mix.toPcm(pcm)
            encoder.codec
                .getInputBuffer(at)
                ?.order(ByteOrder.nativeOrder())
                ?.asShortBuffer()
                ?.put(pcm)
            encoder.codec.queueInputBuffer(at, 0, pcm.size * Short.SIZE_BYTES, micros(fed), 0)
            fed += CHUNK
        }
    }

    /** 멈추거나 끝내기 전에, 뒤처져 섞느라 남은 소리를 [until]까지 다 넣음 */
    fun feedRest(until: Long) {
        pull(keep = true)
        feed(until)
    }

    /** 더 넣을 것이 없음을 알림. 자리가 없으면 거짓이고 다시 불러야 함 */
    fun end(): Boolean {
        val at = encoder.codec.dequeueInputBuffer(0)
        if (at < 0) return false
        encoder.codec.queueInputBuffer(at, 0, 0, micros(fed), MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        return true
    }

    fun drain() = encoder.drain(wait = 0)

    fun release() = encoder.release()

    private fun micros(pairs: Long) = pairs * 1_000_000 / SAMPLE_RATE

    private companion object {
        /** 한 번에 섞는 길이. AAC 한 토막과 같음 */
        const val CHUNK = 1024
    }
}

private fun soundEncoder(): MediaCodec {
    val format =
        MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, 2).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 192_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
        }
    return MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
        configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        start()
    }
}

/** 듣기 시작한 마이크. [device]가 null이면 시스템이 고른 것. 권한이 없거나 다른 앱이 쓰고 있어 열지 못하면 null */
internal fun openMic(device: AudioDeviceInfo? = null): AudioRecord? =
    listen(AudioFormat.CHANNEL_IN_MONO, device) { setAudioSource(MediaRecorder.AudioSource.MIC) }

/** 다른 앱과 이 앱이 내는 소리. 녹음을 막은 앱의 소리는 시스템이 빼고 줌 */
internal fun openDevice(projection: MediaProjection): AudioRecord? =
    listen(AudioFormat.CHANNEL_IN_STEREO) {
        setAudioPlaybackCaptureConfig(
            AudioPlaybackCaptureConfiguration
                .Builder(projection)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build(),
        )
    }

// 권한은 부르는 쪽이 확인하고, 그 사이에 거둬도 예외를 받음
@SuppressLint("MissingPermission")
private fun listen(
    channels: Int,
    device: AudioDeviceInfo? = null,
    from: AudioRecord.Builder.() -> Unit,
): AudioRecord? =
    try {
        val format =
            AudioFormat
                .Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SAMPLE_RATE)
                .setChannelMask(channels)
                .build()
        // 1초 분량. 녹화 스레드가 잠깐 늦어도 끊기지 않게 함
        val record =
            AudioRecord
                .Builder()
                .setAudioFormat(format)
                .setBufferSizeInBytes(SAMPLE_RATE * format.channelCount * Short.SIZE_BYTES)
                .apply(from)
                .build()
        record.preferredDevice = device
        record.startRecording()
        if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
            record
        } else {
            record.release()
            null
        }
    } catch (_: SecurityException) {
        null
    } catch (_: UnsupportedOperationException) {
        null
    } catch (_: IllegalStateException) {
        null
    }
