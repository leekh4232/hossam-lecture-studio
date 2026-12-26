package kr.hossam.lecturestudio.android.core.model

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.text.Normalizer

// 문서가 적은 주소로 옆 파일을 찾을 때 씀

/** 주소에 적힌 [text]의 `%XX`를 풂. 파일 이름의 `%`처럼 풀 수 없는 것은 적힌 그대로 둠 */
fun unescaped(text: String): String =
    ESCAPED.replace(text) { run ->
        val bytes =
            run.value
                .split('%')
                .drop(1)
                .map { it.toInt(16).toByte() }
                .toByteArray()
        buildString {
            var at = 0
            while (at < bytes.size) {
                val count = lengthOf(bytes[at].toInt() and 0xFF)
                val letter = bytes.letter(at, count)
                append(letter ?: run.value.substring(at * 3, at * 3 + 3))
                at += if (letter == null) 1 else count
            }
        }
    }

/** 한글을 모아 적은 이름. 맥에서 온 파일은 이름이 풀려 있을 수 있어, 이름을 견줄 때 둘 다 모음 */
fun composed(name: String): String = Normalizer.normalize(name, Normalizer.Form.NFC)

/** 이름이 [name]인 것. 똑같이 적은 것이 없으면 한글을 모으거나 풀어 적은 것 */
fun <T> Map<String, T>.named(name: String): T? =
    this[name] ?: composed(name).let { same -> entries.find { composed(it.key) == same }?.value }

private val ESCAPED = Regex("(?:%[0-9A-Fa-f]{2})+")

/** UTF-8에서 [first]로 시작하는 글자의 바이트 수 */
private fun lengthOf(first: Int) =
    when {
        first < 0xC0 -> 1
        first < 0xE0 -> 2
        first < 0xF0 -> 3
        else -> 4
    }

/** [at]부터 [count]바이트인 글자. UTF-8이 아니면 null */
private fun ByteArray.letter(
    at: Int,
    count: Int,
): String? =
    try {
        if (at + count > size) {
            null
        } else {
            Charsets.UTF_8
                .newDecoder()
                .decode(ByteBuffer.wrap(this, at, count))
                .toString()
        }
    } catch (_: CharacterCodingException) {
        null
    }
