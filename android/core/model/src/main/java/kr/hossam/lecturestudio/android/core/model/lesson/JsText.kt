package kr.hossam.lecturestudio.android.core.model.lesson

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.math.BigDecimal
import java.math.MathContext

// PC판(자바스크립트)과 같은 글이 나와야 하는 것. 판서의 흔들림이 이 글에서 나오므로 한 글자만 달라도 선의 모양이 달라짐

/** 자바스크립트의 `\s` */
internal fun Char.isJsSpace() =
    this in '\t'..'\r' ||
        this == ' ' ||
        this == '\u00A0' ||
        this == '\u1680' ||
        this in '\u2000'..'\u200A' ||
        this == '\u2028' ||
        this == '\u2029' ||
        this == '\u202F' ||
        this == '\u205F' ||
        this == '\u3000' ||
        this == '\uFEFF'

internal fun String.jsTrim() = trim(Char::isJsSpace)

/** `JSON.stringify` */
internal fun JsonElement.toJs(): String =
    when (this) {
        JsonNull -> "null"
        is JsonPrimitive -> if (isString) quoted(content) else numberOrNull()?.let(::jsNumber) ?: content
        is JsonArray -> joinToString(",", "[", "]") { it.toJs() }
        is JsonObject -> entries.joinToString(",", "{", "}") { (name, value) -> "${quoted(name)}:${value.toJs()}" }
    }

/** 숫자로 적힌 값. 글자나 참·거짓이면 null */
internal fun JsonElement.numberOrNull(): Double? = (this as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toDoubleOrNull()

/** `String(number)`: 되읽으면 같은 수가 되는 가장 짧은 글 */
internal fun jsNumber(value: Double): String {
    if (!value.isFinite()) return "null"
    if (value == 0.0) return "0"
    val short =
        (1..MOST_DIGITS)
            .asSequence()
            .map { BigDecimal(value).round(MathContext(it)) }
            .first { it.toDouble() == value }
            .stripTrailingZeros()
    val digits = short.unscaledValue().abs().toString()
    // 소수점이 첫 숫자 뒤로 몇 칸인지
    val point = digits.length - short.scale()
    val text =
        when {
            point in digits.length..21 -> digits + "0".repeat(point - digits.length)
            point in 1..21 -> "${digits.take(point)}.${digits.drop(point)}"
            point in -5..0 -> "0.${"0".repeat(-point)}$digits"
            else -> {
                val rest = if (digits.length > 1) ".${digits.drop(1)}" else ""
                "${digits[0]}${rest}e${if (point > 0) "+" else "-"}${kotlin.math.abs(point - 1)}"
            }
        }
    return if (value < 0) "-$text" else text
}

private fun quoted(text: String): String =
    buildString {
        append('"')
        text.forEachIndexed { i, c ->
            when {
                c == '"' || c == '\\' -> append('\\').append(c)
                c == '\b' -> append("\\b")
                c == '\u000C' -> append("\\f")
                c == '\n' -> append("\\n")
                c == '\r' -> append("\\r")
                c == '\t' -> append("\\t")
                c < ' ' || text.isLoneSurrogate(i) -> append("\\u").append(c.code.toString(16).padStart(4, '0'))
                else -> append(c)
            }
        }
        append('"')
    }

private fun String.isLoneSurrogate(i: Int) =
    when {
        this[i].isHighSurrogate() -> getOrNull(i + 1)?.isLowSurrogate() != true
        this[i].isLowSurrogate() -> getOrNull(i - 1)?.isHighSurrogate() != true
        else -> false
    }

/** 배정도 수를 틀림없이 적는 데 드는 가장 많은 자릿수 */
private const val MOST_DIGITS = 17
