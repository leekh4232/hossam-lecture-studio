package kr.hossam.lecturestudio.android.core.data.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import kotlin.random.Random

class FileFingerprintTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val mb = FileFingerprint.CHUNK.toInt()

    private fun file(
        name: String,
        bytes: ByteArray,
    ): File = folder.newFile(name).apply { writeBytes(bytes) }

    private fun fingerprint(file: File): String = RandomAccessFile(file, "r").use { FileFingerprint.of(it.channel) }

    private fun sha256(vararg parts: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        parts.forEach(digest::update)
        return digest.digest().toHexString()
    }

    @Test
    fun smallFileHashesWholeFileOnce() {
        val bytes = Random(1).nextBytes(1000)
        assertEquals("1000-" + sha256(bytes), fingerprint(file("small.pdf", bytes)))
    }

    @Test
    fun overlappingHeadAndTailReadOnce() {
        val bytes = Random(2).nextBytes(mb + mb / 2)
        assertEquals("${bytes.size}-" + sha256(bytes), fingerprint(file("overlap.pdf", bytes)))
    }

    @Test
    fun largeFileHashesHeadAndTail() {
        val bytes = Random(3).nextBytes(3 * mb)
        val expected = sha256(bytes.copyOfRange(0, mb), bytes.copyOfRange(2 * mb, 3 * mb))
        assertEquals("${bytes.size}-$expected", fingerprint(file("large.pdf", bytes)))
    }

    /** 크기를 모르는 흐름(파이프)도 파일과 같은 지문이어야 같은 문서로 봄 */
    @Test
    fun streamsMatchFiles() {
        for (size in listOf(0, 1000, mb, mb + 5, 2 * mb - 1, 2 * mb, 2 * mb + 1, 3 * mb + 7)) {
            val bytes = Random(size).nextBytes(size)
            assertEquals(fingerprint(file("$size.pdf", bytes)), FileFingerprint.of(bytes.inputStream()))
        }
    }

    @Test
    fun sameContentDifferentNameSameFingerprint() {
        val bytes = Random(4).nextBytes(2 * mb + 10)
        assertEquals(fingerprint(file("a.pdf", bytes)), fingerprint(file("b.pdf", bytes)))
    }

    @Test
    fun appendedBytesChangeFingerprint() {
        val bytes = Random(5).nextBytes(3 * mb)
        assertNotEquals(fingerprint(file("before.pdf", bytes)), fingerprint(file("after.pdf", bytes + byteArrayOf(1))))
    }

    @Test
    fun middleOnlyChangeIsNotSeen() {
        // 알려진 위험: 크기가 같고 가운데만 바뀌면 같은 지문
        val bytes = Random(6).nextBytes(3 * mb)
        val changed = bytes.copyOf().also { it[mb + mb / 2] = (it[mb + mb / 2] + 1).toByte() }
        assertEquals(fingerprint(file("one.pdf", bytes)), fingerprint(file("two.pdf", changed)))
    }

    @Test
    fun readingDoesNotMoveChannelPosition() {
        RandomAccessFile(file("pos.pdf", Random(7).nextBytes(10)), "r").use {
            it.channel.position(4)
            FileFingerprint.of(it.channel)
            assertEquals(4L, it.channel.position())
        }
    }
}
