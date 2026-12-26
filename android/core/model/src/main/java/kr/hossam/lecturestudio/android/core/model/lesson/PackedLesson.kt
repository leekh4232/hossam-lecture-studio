package kr.hossam.lecturestudio.android.core.model.lesson

import kr.hossam.lecturestudio.android.core.model.composed
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.charset.CharacterCodingException
import java.util.zip.CRC32
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

/**
 * `.lecture`(zip). 디스크에 풀지 않고 놓인 자리에서 읽음. 쓰지 않는 파일이라도 폴더 밖 경로나 링크가 하나라도 있으면 열지 않음.
 * 자바의 ZipFile은 링크인지 알려 주지 않고 파일 설명자로 열 수도 없어 목록을 직접 읽음
 */
class PackedLesson(
    private val channel: FileChannel,
) : LessonFiles {
    /** 폴더까지 적힌 차례대로 모두 */
    private val listed = mutableListOf<PackedEntry>()
    private val entries: Map<List<String>, PackedEntry> =
        try {
            readEntries()
        } catch (e: IOException) {
            throw broken(e.message)
        }

    // 한글을 모아 적은 경로
    private val composed by lazy { entries.mapKeys { (path) -> path.map(::composed) } }

    override fun open(
        path: List<String>,
        name: String,
    ): InputStream {
        val entry = entries[path] ?: composed[path.map(::composed)] ?: throw LessonException("파일이 없습니다: $name")
        try {
            val raw = Part(startOf(entry), entry.packed)
            val inner =
                when (entry.method) {
                    STORED -> raw
                    DEFLATED -> Inflating(raw)
                    else -> throw IOException("모르는 압축 방식입니다")
                }
            return Checked(inner, entry)
        } catch (e: IOException) {
            throw broken(e.message)
        }
    }

    override fun close() = channel.close()

    /** [entry]의 묶인 내용이 시작하는 자리 */
    private fun startOf(entry: PackedEntry): Long {
        val head = read(entry.header, LOCAL_SIZE)
        if (head.getInt(0) != LOCAL) throw IOException("파일의 머리가 없습니다")
        return entry.header + LOCAL_SIZE + head.short(26) + head.short(28)
    }

    /** lesson.json을 [lesson]으로 바꾼 묶음을 [out]에 씀. 원래 것은 [LessonFiles.BEFORE]로 남기고, 이미 있으면 그대로 둠 */
    fun repack(
        lesson: ByteArray,
        out: OutputStream,
    ) {
        val packer = LessonPacker(out)
        val old = entries.getValue(listOf(LessonFiles.LESSON))
        for (entry in listed) {
            if (entry === old) packer.add(entry.name, lesson, entry) else packer.copy(entry, channel, startOf(entry))
        }
        if (listOf(LessonFiles.BEFORE) !in entries) {
            // 맨 위 폴더를 「./」로 적은 묶음에서도 lesson.json 옆에 둠
            val beside = old.name.decodeToString().removeSuffix(LessonFiles.LESSON)
            packer.copy(old.renamed((beside + LessonFiles.BEFORE).encodeToByteArray()), channel, startOf(old))
        }
        packer.finish()
    }

    private fun readEntries(): Map<List<String>, PackedEntry> {
        val (count, from, size) = readEnd()
        if (count > LessonFiles.MOST_FILES) {
            throw LessonException("강의 파일에 든 파일이 너무 많습니다(${LessonFiles.MOST_FILES}개까지)")
        }
        if (size > count * MOST_ENTRY) throw IOException("목록이 깨졌습니다")
        val list = read(from, size.toInt())
        var total = 0L
        val found = LinkedHashMap<List<String>, PackedEntry>()
        repeat(count.toInt()) {
            if (list.remaining() < ENTRY_SIZE || list.getInt(list.position()) != ENTRY) throw IOException("목록이 깨졌습니다")
            val at = list.position()
            val flags = list.short(at + 8)
            val nameEnd = at + ENTRY_SIZE + list.short(at + 28)
            val extraEnd = nameEnd + list.short(at + 30)
            val end = extraEnd + list.short(at + 32)
            if (end > list.limit()) throw IOException("목록이 깨졌습니다")
            val bytes = { from: Int, to: Int -> list.array().copyOfRange(from, to) }
            val name = nameOf(bytes(at + ENTRY_SIZE, nameEnd), flags)
            val path = lessonPath(name)
            if (list.getInt(at + 38) ushr 16 and TYPE_BITS == LINK_BITS) throw LessonException("강의 파일에 링크가 들어 있습니다: $name")
            val large = list.largeSizes(nameEnd, extraEnd, listOf(list.int(at + 24), list.int(at + 20), list.int(at + 42)))
            val entry =
                PackedEntry(
                    name = bytes(at + ENTRY_SIZE, nameEnd),
                    madeBy = list.short(at + 4),
                    flags = flags,
                    method = list.short(at + 10),
                    time = list.getInt(at + 12),
                    crc = list.int(at + 16),
                    packed = large[1],
                    size = large[0],
                    inner = list.short(at + 36),
                    outer = list.getInt(at + 38),
                    header = large[2],
                )
            total += entry.size
            if (entry.size < 0 || total > LessonFiles.MOST_BYTES) throw LessonException(LessonFiles.TOO_BIG)
            if (flags and ENCRYPTED != 0) throw LessonException("암호가 걸린 강의 파일은 열지 못합니다: $name")
            listed += entry
            if (!name.endsWith('/')) found[path] = entry
            list.position(end)
        }
        return found
    }

    /** 목록에 든 수, 시작하는 자리, 크기 */
    private fun readEnd(): Triple<Long, Long, Long> {
        val size = channel.size()
        val tail = minOf(size, END_SIZE + 0xFFFFL).toInt()
        val bytes = read(size - tail, tail)
        val at = (tail - END_SIZE downTo 0).firstOrNull { bytes.getInt(it) == END } ?: throw IOException("zip 파일이 아닙니다")
        val end = Triple(bytes.short(at + 10).toLong(), bytes.int(at + 16), bytes.int(at + 12))
        val isLarge = end.first == 0xFFFFL || end.second == LARGE || end.third == LARGE
        if (!isLarge || at < 20 || bytes.getInt(at - 20) != LOCATOR) return end
        val large = read(bytes.getLong(at - 12), 56)
        if (large.getInt(0) != LARGE_END) throw IOException("목록이 깨졌습니다")
        return Triple(large.getLong(32), large.getLong(48), large.getLong(40))
    }

    private fun read(
        from: Long,
        size: Int,
    ): ByteBuffer {
        if (from < 0 || size < 0 || from + size > channel.size()) throw IOException("파일이 잘렸습니다")
        val bytes = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        while (bytes.hasRemaining()) if (channel.read(bytes, from + bytes.position()) < 0) throw IOException("파일이 잘렸습니다")
        bytes.flip()
        return bytes
    }

    /** 묶음 파일의 [from]부터 [left]바이트 */
    private inner class Part(
        private var from: Long,
        private var left: Long,
    ) : InputStream() {
        override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 0) -1 else it[0].toInt() and 0xFF }

        override fun read(
            to: ByteArray,
            offset: Int,
            length: Int,
        ): Int {
            if (length == 0) return 0
            if (left <= 0) return -1
            val count = channel.read(ByteBuffer.wrap(to, offset, minOf(left, length.toLong()).toInt()), from)
            if (count < 0) throw IOException("파일이 잘렸습니다")
            from += count
            left -= count
            return count
        }
    }

    private class Inflating(
        from: InputStream,
    ) : InflaterInputStream(from, Inflater(true), BUFFER) {
        // 밖에서 준 풀개는 저절로 놓이지 않음
        override fun close() {
            super.close()
            inf.end()
        }
    }

    /** 적힌 크기와 검사 값이 맞는지 보며 읽음. 적힌 것보다 많이 풀리는 묶음을 막음 */
    private class Checked(
        private val from: InputStream,
        private val entry: PackedEntry,
    ) : InputStream(),
        Sized {
        override val size get() = entry.size
        private val crc = CRC32()
        private var count = 0L

        override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 0) -1 else it[0].toInt() and 0xFF }

        override fun read(
            to: ByteArray,
            offset: Int,
            length: Int,
        ): Int {
            val read = from.read(to, offset, length)
            if (read < 0) {
                if (count != entry.size || crc.value != entry.crc) throw IOException("강의 파일을 풀지 못했습니다: 내용이 깨졌습니다")
                return read
            }
            count += read
            if (count > entry.size) throw IOException("강의 파일을 풀지 못했습니다: 적힌 크기보다 큽니다")
            crc.update(to, offset, read)
            return read
        }

        override fun close() = from.close()
    }

    private companion object {
        const val END = 0x06054b50
        const val END_SIZE = 22
        const val LOCATOR = 0x07064b50
        const val LARGE_END = 0x06064b50
        const val ENTRY = 0x02014b50
        const val ENTRY_SIZE = 46
        const val LOCAL = 0x04034b50
        const val LOCAL_SIZE = 30

        /** 이 값이면 큰 zip(ZIP64)의 자리에 진짜 값이 있음 */
        const val LARGE = 0xFFFFFFFFL
        const val STORED = 0
        const val DEFLATED = 8
        const val ENCRYPTED = 1
        const val UTF8 = 0x800

        // 유닉스 파일 종류
        const val TYPE_BITS = 0xF000
        const val LINK_BITS = 0xA000

        /** 목록 한 줄의 가장 큰 크기: 머리와 이름, 덧붙임, 설명 */
        const val MOST_ENTRY = ENTRY_SIZE + 3 * 0xFFFFL
        const val BUFFER = 64 * 1024

        fun broken(why: String?) = LessonException("강의 파일을 풀지 못했습니다: $why")

        fun ByteBuffer.short(at: Int) = getShort(at).toInt() and 0xFFFF

        fun ByteBuffer.int(at: Int) = getInt(at).toLong() and LARGE

        /** 표시가 없어도 UTF-8로 읽히면 그대로 씀. macOS가 만든 묶음에는 표시가 없음 */
        fun nameOf(
            bytes: ByteArray,
            flags: Int,
        ): String =
            try {
                Charsets.UTF_8
                    .newDecoder()
                    .decode(ByteBuffer.wrap(bytes))
                    .toString()
            } catch (_: CharacterCodingException) {
                if (flags and UTF8 != 0) throw IOException("파일 이름을 읽지 못했습니다")
                String(bytes, Charsets.ISO_8859_1)
            }

        /** [LARGE]로 적힌 값을 덧붙임([from]부터 [end])에 있는 진짜 값으로 바꿈. 푼 크기, 묶은 크기, 자리의 차례로 있음 */
        fun ByteBuffer.largeSizes(
            from: Int,
            end: Int,
            said: List<Long>,
        ): List<Long> {
            if (LARGE !in said) return said
            var at = from
            while (at + 4 <= end) {
                val size = short(at + 2)
                if (short(at) == 1) {
                    var next = at + 4
                    return said.map {
                        if (it != LARGE) return@map it
                        if (next + 8 > minOf(end, at + 4 + size)) throw IOException("목록이 깨졌습니다")
                        getLong(next).also { next += 8 }
                    }
                }
                at += 4 + size
            }
            return said
        }
    }
}
