package kr.hossam.lecturestudio.android.core.media

/** 저장소가 파일 이름에 받지 않는 글자 */
private const val BANNED = "\"*/:<>?\\|"

/** 파일 이름은 255바이트까지임. 확장자와 번호, 다 쓸 때까지 시스템이 앞에 붙이는 「.pending-…-」의 자리를 뺌 */
const val NAME_BYTES = 220

/** [title]에서 파일 이름에 쓸 수 없는 글자를 바꾸고 [most]바이트에서 자름 */
fun safeName(
    title: String,
    most: Int = NAME_BYTES,
): String {
    val name = StringBuilder()
    var bytes = 0
    // 두 칸을 쓰는 글자의 가운데를 자르지 않게 코드 포인트로 셈
    for (code in title.codePoints().toArray()) {
        val letter = if (code < 0x20 || code == 0x7F || BANNED.any { it.code == code }) "_" else String(Character.toChars(code))
        bytes += letter.toByteArray().size
        if (bytes > most) break
        name.append(letter)
    }
    return name.toString()
}
