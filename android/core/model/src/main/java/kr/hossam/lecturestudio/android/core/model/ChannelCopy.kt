package kr.hossam.lecturestudio.android.core.model

import java.io.IOException
import java.nio.channels.FileChannel

/**
 * 앞 [count]바이트를 [target]의 지금 위치부터 씀. 받는 채널의 위치는 쓴 만큼 앞으로 감.
 * 나눠 쓰면서 그때마다 [beforeChunk]를 부르므로, 여기서 예외를 던져 멈출 수 있음
 */
fun FileChannel.copyTo(
    target: FileChannel,
    count: Long,
    beforeChunk: () -> Unit = {},
) {
    var done = 0L
    while (done < count) {
        beforeChunk()
        val n = transferTo(done, minOf(count - done, CHUNK), target)
        if (n <= 0) throw IOException("could not copy")
        done += n
    }
}

private const val CHUNK = 4L * 1024 * 1024
