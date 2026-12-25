package kr.hossam.lecturestudio.android.core.model.lesson

/** 강의의 문서가 보이는 방식: 쪽마다, 슬라이드와 클릭마다, 한 장으로 스크롤하며. [places]는 장면의 자리를 정하는 필드 */
enum class LessonKind(
    internal val said: String,
    internal val places: Set<String>,
) {
    PAGES("PDF", setOf("page")),
    SLIDES("Slidev", setOf("page", "click")),
    FLOW("md, ipynb, html", setOf("show")),
    ;

    companion object {
        private val SLIDEV_META = Regex("<meta[^>]+slidev:version", RegexOption.IGNORE_CASE)
        private val FRONT_MATTER = Regex("^\\uFEFF?---\\r?\\n([\\s\\S]*?)\\r?\\n---\\s*(\\r?\\n|$)")

        /** Slidev만 쓰는 앞머리 항목(PC판 desktop/src/slidev/kind.ts와 같음) */
        private val SLIDEV_KEYS =
            Regex(
                "^(theme|layout|drawings|transition|highlighter|colorSchema|aspectRatio|canvasWidth|routerMode|mdc|presenter|download|" +
                    "exportFilename|fonts|addons|seoMeta|class|background|hideInToc)\\s*:",
                RegexOption.MULTILINE,
            )

        fun isHtml(name: String) = name.substringAfterLast('.', "").lowercase() in setOf("html", "htm")

        /** 문서 [name]의 형식(docs/LESSON.md 「문서의 형식」). 이름만으로 모르면 [text]로 앞부분을 읽음. 쓰지 않는 확장자면 던짐 */
        fun of(
            name: String,
            text: () -> String,
        ): LessonKind =
            when (name.substringAfterLast('.', "").lowercase()) {
                "pdf" -> PAGES
                "ipynb" -> FLOW
                "html", "htm" -> if (SLIDEV_META.containsMatchIn(text())) SLIDES else FLOW
                "md", "markdown" ->
                    if (FRONT_MATTER.find(text())?.let { SLIDEV_KEYS.containsMatchIn(it.groupValues[1]) } ==
                        true
                    ) {
                        SLIDES
                    } else {
                        FLOW
                    }
                else -> throw LessonException("PDF, html, md, ipynb만 됩니다($name)")
            }
    }
}
