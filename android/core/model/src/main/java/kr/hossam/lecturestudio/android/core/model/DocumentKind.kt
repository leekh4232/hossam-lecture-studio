package kr.hossam.lecturestudio.android.core.model

import kr.hossam.lecturestudio.android.core.model.lesson.LessonFiles

/** 앱이 여는 문서 종류(ARCHITECTURE 「문서 종류 확장점」). [mimes]는 받는 형식이고 첫 값([mime])으로 다른 앱에 보냄 */
enum class DocumentKind(
    val mimes: List<String>,
    private val extensions: Set<String>,
) {
    PDF(listOf("application/pdf"), setOf("pdf")),
    MARKDOWN(listOf("text/markdown", "text/x-markdown"), setOf("md", "markdown")),
    NOTEBOOK(listOf("application/x-ipynb+json", "application/json"), setOf("ipynb")),
    HTML(listOf("text/html"), setOf("html", "htm")),

    /** 강의 파일(docs/LESSON.md). 묶지 않은 강의는 폴더의 lesson.json으로 엶 */
    LESSON(listOf("application/x-hossam-lecture"), setOf("lecture")),

    /** 강의의 초안(docs/DRAFT.md). 폴더의 draft.json으로만 엶 */
    DRAFT(listOf("application/json"), emptySet()),
    ;

    val mime get() = mimes.first()

    companion object {
        /** 이름의 확장자를 먼저 봄. 파일 관리자마다 md와 ipynb의 MIME 형식을 다르게 줌. 모르는 것은 PDF로 보고 엔진이 열 수 없음을 알리게 함 */
        fun of(
            name: String,
            mime: String? = null,
        ): DocumentKind = known(name, mime) ?: PDF

        /** [of]와 같되 이름으로도 형식으로도 모르면 null */
        fun known(
            name: String,
            mime: String?,
        ): DocumentKind? = byExtension(name) ?: entries.firstOrNull { mime in it.mimes }

        /** 이름만 보고 앱이 여는 파일인지. 폴더 트리에서 보일 파일을 가림 */
        fun opens(name: String): Boolean = byExtension(name) != null

        /** 여러 문서를 함께 보낼 때의 형식. 섞이면 앞부분이 같을 때 그 묶음, 아니면 모든 형식 */
        fun commonMime(kinds: List<DocumentKind>): String {
            val mimes = kinds.map { it.mime }.distinct()
            val groups = mimes.map { it.substringBefore('/') }.distinct()
            return mimes.singleOrNull() ?: groups.singleOrNull()?.let { "$it/*" } ?: "*/*"
        }

        private fun byExtension(name: String): DocumentKind? {
            when (name.substringAfterLast('/')) {
                LessonFiles.LESSON -> return LESSON
                LessonFiles.DRAFT -> return DRAFT
            }
            val extension = name.substringAfterLast('.', "").lowercase()
            return entries.firstOrNull { extension in it.extensions }
        }
    }
}
