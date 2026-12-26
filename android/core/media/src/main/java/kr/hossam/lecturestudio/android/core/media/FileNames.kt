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

/** [safeName]과 같되 확장자는 자르지 않음. 확장자가 없으면 강의가 부르는 문서의 종류를 알 수 없음 */
fun safeFileName(name: String): String {
    val end = name.substringAfterLast('.', "").takeIf { it.length in 1..LONGEST_END } ?: return safeName(name)
    val ending = safeName(".$end")
    return safeName(name.dropLast(end.length + 1), NAME_BYTES - ending.toByteArray().size) + ending
}

/** 이보다 길면 확장자가 아니라 점이 든 제목임 */
private const val LONGEST_END = 10
