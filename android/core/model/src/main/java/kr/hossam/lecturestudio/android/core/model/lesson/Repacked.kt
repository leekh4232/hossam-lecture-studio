package kr.hossam.lecturestudio.android.core.model.lesson

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.time.LocalDateTime
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream

/** 묶음(zip)의 목록 한 줄. [flags], [madeBy], [inner], [outer]는 적힌 그대로의 속성이고 [time]은 날짜와 시각 */
internal class PackedEntry(
    val name: ByteArray,
    val madeBy: Int,
    val flags: Int,
    val method: Int,
    val time: Int,
    val crc: Long,
    val packed: Long,
    val size: Long,
    val inner: Int,
    val outer: Int,
    /** 묶음 안에서 파일의 머리가 있는 자리 */
    val header: Long,
) {
    fun renamed(to: ByteArray) = PackedEntry(to, madeBy, flags, method, time, crc, packed, size, inner, outer, header)
}

/** 새 묶음을 [out]에 씀. 이미 묶인 파일은 풀지 않고 옮기므로 내용이 바뀌지 않음 */
internal class LessonPacker(
    private val out: OutputStream,
) {
    // 쓴 파일과 그 머리의 자리
    private val written = mutableListOf<Pair<PackedEntry, Long>>()
    private var at = 0L

    /** [from]의 [start]에 묶여 있는 [entry]를 그대로 옮김 */
    fun copy(
        entry: PackedEntry,
        from: FileChannel,
        start: Long,
    ) {
        begin(entry)
        val part = ByteBuffer.allocate(BUFFER)
        var left = entry.packed
        while (left > 0) {
            part.clear().limit(minOf(left, BUFFER.toLong()).toInt())
            val count = from.read(part, start + entry.packed - left)
            if (count < 0) throw IOException("파일이 잘렸습니다")
            write(part.array(), count)
            left -= count
        }
    }

    /** [bytes]를 [name]으로 넣음. 속성은 [like]의 것 */
    fun add(
        name: ByteArray,
        bytes: ByteArray,
        like: PackedEntry,
    ) {
        val packed = ByteArrayOutputStream()
        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION, true)
        DeflaterOutputStream(packed, deflater).use { it.write(bytes) }
        deflater.end()
        val crc = CRC32().apply { update(bytes) }.value
        val size = bytes.size.toLong()
        begin(like.run { PackedEntry(name, madeBy, flags, DEFLATED, now(), crc, packed.size().toLong(), size, inner, outer, header) })
        write(packed.toByteArray())
    }

    private fun begin(entry: PackedEntry) {
        written += entry to at
        write(
            buffer(30) {
                putInt(LOCAL).putShort(VERSION).common(entry).putShort(entry.name.size.toShort())
            },
        )
        write(entry.name)
    }

    /** 목록을 쓰고 마침 */
    fun finish() {
        val from = at
        for ((entry, header) in written) {
            write(
                buffer(46) {
                    putInt(ENTRY)
                        .putShort(entry.madeBy.toShort())
                        .putShort(VERSION)
                        .common(entry)
                        .putShort(entry.name.size.toShort())
                    position(36)
                    putShort(entry.inner.toShort()).putInt(entry.outer).putInt(small(header))
                },
            )
            write(entry.name)
        }
        val size = at - from
        write(
            buffer(22) {
                putInt(END)
                position(8)
                putShort(written.size.toShort()).putShort(written.size.toShort()).putInt(small(size)).putInt(small(from))
            },
        )
    }

    private fun ByteBuffer.common(entry: PackedEntry) =
        // 크기를 앞에 적으므로 뒤에 따로 적었다는 표시는 뺌
        putShort((entry.flags and SIZE_AFTER.inv()).toShort())
            .putShort(entry.method.toShort())
            .putInt(entry.time)
            .putInt(entry.crc.toInt())
            .putInt(small(entry.packed))
            .putInt(small(entry.size))

    private fun write(
        bytes: ByteArray,
        count: Int = bytes.size,
    ) {
        out.write(bytes, 0, count)
        at += count
    }

    private companion object {
        const val BUFFER = 256 * 1024
        const val LOCAL = 0x04034b50
        const val ENTRY = 0x02014b50
        const val END = 0x06054b50
        const val VERSION: Short = 20
        const val DEFLATED = 8
        const val SIZE_AFTER = 8

        inline fun buffer(
            size: Int,
            fill: ByteBuffer.() -> Unit,
        ): ByteArray =
            ByteBuffer
                .allocate(size)
                .order(ByteOrder.LITTLE_ENDIAN)
                .apply(fill)
                .array()

        /** 강의 파일은 2GB까지라 큰 zip(ZIP64)이 될 일이 없음 */
        fun small(value: Long): Int = if (value in 0 until 0xFFFFFFFFL) value.toInt() else throw IOException(LessonFiles.TOO_BIG)

        fun now(): Int {
            val now = LocalDateTime.now()
            val date = (now.year - 1980 shl 9) or (now.monthValue shl 5) or now.dayOfMonth
            return (date shl 16) or (now.hour shl 11) or (now.minute shl 5) or (now.second / 2)
        }
    }
}
