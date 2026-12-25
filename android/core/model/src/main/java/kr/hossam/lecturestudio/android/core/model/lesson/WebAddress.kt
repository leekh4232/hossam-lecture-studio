package kr.hossam.lecturestudio.android.core.model.lesson

import java.net.IDN
import java.net.URLDecoder

/** PC판(자바스크립트의 `URL`)이 여는 http나 https 주소인지 */
fun isWebAddress(text: String): Boolean {
    val rest = SCHEME.find(text)?.let { text.drop(it.value.length) } ?: return false
    val address = rest.trimEnd { it <= ' ' }.filterNot { it in "\t\r\n" }.trimStart('/', '\\')
    val host = address.takeWhile { it !in "/\\?#" }.substringAfterLast('@')
    val end = if (host.startsWith('[')) host.indexOf(']') + 1 else host.indexOf(':').takeIf { it >= 0 } ?: host.length
    val port = host.drop(end)
    if (port.isNotEmpty() && !(port[0] == ':' && port.drop(1).let { it.isEmpty() || it.isPort() })) return false
    val name = host.take(end)
    return if (name.startsWith('[')) isIpv6(name.removeSurrounding("[", "]")) else isHost(name)
}

private val SCHEME = Regex("^https?://", RegexOption.IGNORE_CASE)

private fun String.isDigits() = isNotEmpty() && all { it in '0'..'9' }

private fun String.isPort() = isDigits() && trimStart('0').let { it.length <= 5 && (it.ifEmpty { "0" }).toInt() <= 65535 }

private fun isHost(said: String): Boolean {
    val name =
        try {
            val plain = if ('%' in said) URLDecoder.decode(said.replace("+", "%2B"), "UTF-8") else said
            if (plain.all { it.code < 0x80 }) plain else IDN.toASCII(plain, IDN.ALLOW_UNASSIGNED)
        } catch (_: IllegalArgumentException) {
            return false
        }
    if (name.isEmpty() || name.any { it <= ' ' || it == '\u007F' || it in "#/:<>?@[\\]^|%" }) return false
    val parts = name.removeSuffix(".").split('.')
    val isNumber = parts.last().isDigits() || numberOf(parts.last()) != null
    return !isNumber || isIpv4(parts)
}

/** 8진수와 16진수로도 적을 수 있음 */
private fun numberOf(part: String): Long? =
    when {
        part.startsWith("0x", ignoreCase = true) -> part.drop(2).let { if (it.isEmpty()) 0 else it.toHexOrNull() }
        !part.isDigits() -> null
        part.length > 1 && part[0] == '0' -> part.toLongOrNull(8)
        else -> part.toLongOrNull()
    }

private fun String.toHexOrNull() = takeIf { all { c -> c.isHex() } }?.toLongOrNull(16)

private fun Char.isHex() = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'

private fun isIpv4(parts: List<String>): Boolean {
    val numbers = parts.map { numberOf(it) ?: return false }
    return numbers.size <= 4 && numbers.dropLast(1).all { it <= 255 } && numbers.last() < 1L shl 8 * (5 - numbers.size)
}

private fun isIpv6(text: String): Boolean {
    val halves = text.split("::")
    if (halves.size > 2) return false
    val groups = halves.flatMap { if (it.isEmpty()) emptyList() else it.split(':') }
    // 맨 끝은 IPv4로 적을 수 있고 두 칸을 차지함
    val last = groups.lastOrNull()?.takeIf { '.' in it }?.split('.')
    val plain = if (last == null) groups else groups.dropLast(1)
    if (last != null && !(last.size == 4 && last.all { it.isDigits() && it.length <= 3 && it.toInt() <= 255 })) return false
    if (!plain.all { it.length in 1..4 && it.all { c -> c.isHex() } }) return false
    val count = plain.size + if (last == null) 0 else 2
    return if (halves.size == 1) count == 8 else count <= 7
}
