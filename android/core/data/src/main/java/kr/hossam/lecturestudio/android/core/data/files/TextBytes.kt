package kr.hossam.lecturestudio.android.core.data.files

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset

/** 파일의 글. UTF-16(BOM으로 가림), UTF-8, 옛 한글 프로그램이 저장하는 CP949의 차례로 봄. BOM은 뺌 */
internal fun ByteArray.asText(): String {
    if (isUtf16()) return toString(Charsets.UTF_16)
    strictly(Charsets.UTF_8)?.let { return it.removePrefix("\uFEFF") }
    // 몇 바이트만 깨진 UTF-8은 나머지 글자를 살림
    val loose = decodeToString().removePrefix("\uFEFF")
    val broken = loose.count { it == '\uFFFD' }
    if (loose.count { it > '\u007F' } - broken > broken) return loose
    return strictly(CP949) ?: loose
}

/** UTF-16의 BOM으로 시작하는지 */
fun ByteArray.isUtf16() = size >= 2 && setOf(this[0].toInt() and 0xFF, this[1].toInt() and 0xFF) == setOf(0xFF, 0xFE)

/** [charset]에 없는 바이트가 있으면 null */
private fun ByteArray.strictly(charset: Charset): String? =
    try {
        charset.newDecoder().decode(ByteBuffer.wrap(this)).toString()
    } catch (_: CharacterCodingException) {
        null
    }

private val CP949 = Charset.forName("windows-949")
