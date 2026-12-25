package kr.hossam.lecturestudio.android.core.model.classroom

import java.net.URLDecoder

// 빌드한 Slidev 덱을 강의에 복사할 때 무엇을 함께 복사할지(PC판 desktop/src-tauri/src/class.rs의 calls_files를 옮김)

/** 강의에 복사하지 않는 이름: 숨긴 것과 npm이 받은 것 */
fun isLeftOutOfDeck(name: String) = name.startsWith('.') || name == "node_modules"

/** 덱의 폴더를 통째로 복사할 때의 상한 */
const val DECK_FILES = 5_000
const val DECK_BYTES = 500L shl 20

/**
 * [page]가 옆 파일을 하나라도 부르는지. [isFile]은 덱의 폴더에서 그 경로에 파일이 있는지 알려 주며 덱 자신은 아니어야 함.
 * [base]는 하위 경로에 올리려고 빌드한 덱의 그 경로이고, 폴더가 그 자리임
 */
fun callsFiles(
    page: String,
    base: String,
    isFile: (List<String>) -> Boolean,
): Boolean {
    val seen = HashSet<String>()
    // 주소일 수 있는 것 모두: 따옴표 안의 것과, 이름에 괄호가 있을 수 있어 둘레의 코드까지 자른 것
    return ENDS.any { ends ->
        page
            .splitToSequence(*ends)
            .filter { '.' in it && it.length < LONGEST && seen.add(it) }
            .any { word ->
                pathsOf(word, base).any { path ->
                    path.none { it.isEmpty() || it == ".." || isLeftOutOfDeck(it) } && isFile(path)
                }
            }
    }
}

private fun pathsOf(
    word: String,
    base: String,
): List<List<String>> {
    val said = word.substringBefore('?').substringBefore('#')
    val address =
        try {
            URLDecoder.decode(said.replace("+", "%2B"), "UTF-8")
        } catch (_: IllegalArgumentException) {
            said
        }
    return listOf(address, address.removePrefix(base)).distinct().map { it.removePrefix("./").trimStart('/').split('/') }
}

private const val LONGEST = 1000
private const val SPACES = " \t\n\r\u000C"
private val ENDS = listOf("$SPACES\"'`\\", "$SPACES\"'`\\()<>[]{}=,;").map { it.toCharArray() }
