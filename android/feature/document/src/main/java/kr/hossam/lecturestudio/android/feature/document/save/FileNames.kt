package kr.hossam.lecturestudio.android.feature.document.save

/** S19에 처음 넣어 둘 이름: 「강의노트.pdf」 → 「강의노트-메모.pdf」 */
internal fun copyName(name: String): String = stem(name) + "-메모.pdf"

/** 추출한 쪽의 이름: 「강의노트.pdf」 → 「강의노트-추출.pdf」 */
internal fun extractName(name: String): String = stem(name) + "-추출.pdf"

/** 줄인 파일의 이름: 「강의노트.pdf」 → 「강의노트-압축.pdf」 */
internal fun compressedName(name: String): String = stem(name) + "-압축.pdf"

/** 끝에 `.pdf`가 하나만 붙게 함 */
fun withPdfExtension(name: String): String = stem(name.trim()) + ".pdf"

private fun stem(name: String) = if (name.endsWith(".pdf", ignoreCase = true)) name.dropLast(4) else name
