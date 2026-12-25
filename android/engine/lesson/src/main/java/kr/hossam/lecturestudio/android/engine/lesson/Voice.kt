package kr.hossam.lecturestudio.android.engine.lesson

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 풀어 놓은 음성 하나. [RATE]의 16비트이고 채널은 하나나 둘. 긴 음성이 메모리를 채우지 않게 파일에 둠 */
internal class Voice(
    private val file: File,
    private val channels: Int,
    /** 채널마다의 샘플 수 */
    val frames: Long,
) : AutoCloseable {
    private val channel = RandomAccessFile(file, "r").channel

    /** [from]번째부터 [count]개를 왼쪽과 오른쪽을 번갈아 [to]의 [at]번째부터 적음. 소리가 하나면 양쪽에 같이 적음 */
    fun read(
        from: Long,
        count: Int,
        to: ShortArray,
        at: Int,
    ) {
        val bytes = ByteBuffer.allocate(count * channels * Short.SIZE_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        while (bytes.hasRemaining()) {
            if (channel.read(bytes, from * channels * Short.SIZE_BYTES + bytes.position()) < 0) throw IOException("voice is cut short")
        }
        bytes.flip()
        val samples = bytes.asShortBuffer()
        for (i in 0 until count) {
            for (side in 0..1) to[(at + i) * 2 + side] = samples.get(i * channels + minOf(side, channels - 1))
        }
    }

    override fun close() {
        channel.close()
        file.delete()
    }
}

/** 음성 파일 [source]를 풀어 [target]에 둠. 읽을 수 없으면 던짐. [onStep]은 푸는 동안 자주 부르며, 던지면 멈춤 */
internal fun decodeVoice(
    source: File,
    target: File,
    onStep: () -> Unit,
): Voice {
    val extractor = MediaExtractor()
    var codec: MediaCodec? = null
    try {
        extractor.setDataSource(source.path)
        val track =
            (0 until extractor.trackCount).firstOrNull { extractor.getTrackFormat(it).mime.startsWith("audio/") }
                ?: throw IOException("no sound in the file")
        extractor.selectTrack(track)
        val format = extractor.getTrackFormat(track)
        codec = MediaCodec.createDecoderByType(format.mime)
        codec.configure(format, null, null, 0)
        codec.start()
        val writer =
            FileOutputStream(target).buffered(BUFFER).use { out ->
                VoiceWriter(out::write).also { decode(extractor, codec, it, onStep) }
            }
        return Voice(target, writer.channels, writer.frames)
    } catch (e: Exception) {
        target.delete()
        throw e
    } finally {
        codec?.release()
        extractor.release()
    }
}

private fun decode(
    extractor: MediaExtractor,
    codec: MediaCodec,
    writer: VoiceWriter,
    onStep: () -> Unit,
) {
    val info = MediaCodec.BufferInfo()
    var fed = false
    var movedAt = System.nanoTime()
    while (true) {
        onStep()
        if (!fed) {
            val at = codec.dequeueInputBuffer(WAIT_US)
            if (at >= 0) {
                val size = extractor.readSampleData(codec.getInputBuffer(at)!!, 0)
                fed = size < 0
                codec.queueInputBuffer(
                    at,
                    0,
                    maxOf(size, 0),
                    maxOf(extractor.sampleTime, 0),
                    if (fed) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0,
                )
                extractor.advance()
                movedAt = System.nanoTime()
            }
        }
        val at = codec.dequeueOutputBuffer(info, if (fed) WAIT_US else 0)
        if (at >= 0) {
            movedAt = System.nanoTime()
            val data = codec.getOutputBuffer(at)
            if (data != null && info.size > 0) {
                data.position(info.offset).limit(info.offset + info.size)
                writer.add(codec.getOutputFormat(at), data)
            }
            codec.releaseOutputBuffer(at, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return writer.finish()
        }
        // 깨진 파일에서 아무 말 없이 멈추는 해독기가 있음
        if (System.nanoTime() - movedAt > STUCK_NS) throw IOException("the decoder is stuck")
    }
}

/** 해독기에서 나온 소리를 [RATE]의 16비트로 바꿔 [write]로 넘김 */
private class VoiceWriter(
    private val write: (ByteArray) -> Unit,
) {
    private var resampler: Resampler? = null
    private var rate = 0
    var channels = 0
        private set
    var frames = 0L
        private set

    fun add(
        format: MediaFormat,
        data: ByteBuffer,
    ) {
        val given = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val samples =
            samplesOf(data.order(ByteOrder.nativeOrder()), format.getInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT))
        if (channels == 0) {
            channels = minOf(given, 2)
            rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            if (rate != RATE) resampler = Resampler(channels, rate)
        } else if (minOf(given, 2) != channels || format.getInteger(MediaFormat.KEY_SAMPLE_RATE) != rate) {
            throw IOException("the sound changes its form")
        }
        val count = samples.size / given
        // 채널이 셋 이상이면 앞의 둘만 씀
        val kept = if (given == channels) samples else ShortArray(count * channels) { samples[it / channels * given + it % channels] }
        put(resampler?.add(kept, count) ?: kept)
    }

    fun finish() {
        if (channels == 0) throw IOException("no sound in the file")
        resampler?.let { put(it.finish()) }
    }

    private fun put(samples: ShortArray) {
        val bytes = ByteBuffer.allocate(samples.size * Short.SIZE_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        bytes.asShortBuffer().put(samples)
        write(bytes.array())
        frames += samples.size / channels
    }

    private fun samplesOf(
        data: ByteBuffer,
        encoding: Int,
    ): ShortArray =
        when (encoding) {
            AudioFormat.ENCODING_PCM_16BIT -> data.asShortBuffer().let { from -> ShortArray(from.remaining()).also(from::get) }
            AudioFormat.ENCODING_PCM_FLOAT ->
                data.asFloatBuffer().let { from ->
                    ShortArray(from.remaining()) { (from.get() * 32768f).toInt().coerceIn(-32768, 32767).toShort() }
                }
            AudioFormat.ENCODING_PCM_8BIT -> ShortArray(data.remaining()) { ((data.get().toInt() and 0xFF) - 128 shl 8).toShort() }
            else -> throw IOException("unknown sound form $encoding")
        }
}

private val MediaFormat.mime get() = getString(MediaFormat.KEY_MIME).orEmpty()
private const val BUFFER = 64 * 1024
private const val WAIT_US = 10_000L
private const val STUCK_NS = 10_000_000_000L
