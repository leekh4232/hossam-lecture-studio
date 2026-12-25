package kr.hossam.lecturestudio.android.core.media

import android.media.MediaCodec
import android.media.MediaCodec.BufferInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.FileDescriptor
import java.nio.ByteBuffer

/** MP4 하나. 트랙이 [trackCount]개 모일 때까지 온 것은 두었다가 한꺼번에 씀 */
class Mp4Writer(
    file: FileDescriptor,
    private val trackCount: Int,
) {
    private class Sample(
        val track: Int,
        val data: ByteBuffer,
        val info: BufferInfo,
    )

    private val muxer = MediaMuxer(file, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    private val waiting = mutableListOf<Sample>()

    // 트랙마다 마지막으로 쓴 시각
    private val written = mutableListOf<Long>()
    private var started = false

    var bytes = 0L
        private set

    fun addTrack(format: MediaFormat): Int {
        val track = muxer.addTrack(format)
        written += -1L
        if (written.size == trackCount) start()
        return track
    }

    fun write(
        track: Int,
        data: ByteBuffer,
        info: BufferInfo,
        time: Long,
    ) {
        data.position(info.offset)
        data.limit(info.offset + info.size)
        // 한 트랙의 시각은 늘 커져야 함
        val at = maxOf(time, written[track] + 1)
        written[track] = at
        bytes += info.size
        val next = BufferInfo().apply { set(0, info.size, at, info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME) }
        if (started) {
            muxer.writeSampleData(track, data.slice(), next)
        } else {
            val copy = ByteBuffer.allocateDirect(info.size)
            copy.put(data)
            copy.flip()
            waiting += Sample(track, copy, next)
        }
    }

    /** 마지막 화면을 [end]까지 보이게 하고 파일을 닫음. 쓴 것이 없으면 거짓 */
    fun finish(end: Long): Boolean {
        if (bytes == 0L) return false
        // 소리가 오기 전에 끝냈으면 화면만 씀
        if (!started) start()
        try {
            written.forEachIndexed { track, last ->
                val info = BufferInfo().apply { set(0, 0, maxOf(end, last + 1), MediaCodec.BUFFER_FLAG_END_OF_STREAM) }
                if (last >= 0) muxer.writeSampleData(track, ByteBuffer.allocateDirect(0), info)
            }
        } catch (_: RuntimeException) {
            // 받지 않는 기기에서는 마지막 화면이 조금 일찍 끝남
        }
        muxer.stop()
        return true
    }

    fun release() = muxer.release()

    private fun start() {
        muxer.start()
        started = true
        for (sample in waiting) muxer.writeSampleData(sample.track, sample.data, sample.info)
        waiting.clear()
    }
}

/** 코덱 하나에서 나온 것을 [writer]로 옮김. [timeOf]는 코덱의 시각을 영상의 시각으로 바꾸고, 0보다 작으면 그것을 버림 */
class Encoder(
    val codec: MediaCodec,
    private val writer: Mp4Writer,
    private val timeOf: (Long) -> Long = { it },
) {
    private val info = BufferInfo()
    private var track = -1

    /** 마지막 것까지 나왔는지 */
    var ended = false
        private set

    /** 나온 것이 더 없으면 [wait]마이크로초 기다려 보고 돌아옴 */
    fun drain(wait: Long) {
        while (!ended) {
            val at = codec.dequeueOutputBuffer(info, wait)
            if (at == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                track = writer.addTrack(codec.outputFormat)
            } else if (at < 0) {
                return
            } else {
                // 코덱 설정은 트랙의 형식에 이미 들어 있음
                val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                val data = codec.getOutputBuffer(at)
                if (data != null && info.size > 0 && !config) {
                    val time = timeOf(info.presentationTimeUs)
                    if (time >= 0) writer.write(track, data, info, time)
                }
                ended = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                codec.releaseOutputBuffer(at, false)
            }
        }
    }

    fun release() = codec.release()
}
