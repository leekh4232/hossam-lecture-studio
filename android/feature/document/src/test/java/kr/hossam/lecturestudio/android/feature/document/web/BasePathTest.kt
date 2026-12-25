package kr.hossam.lecturestudio.android.feature.document.web

import org.junit.Assert.assertEquals
import org.junit.Test

class BasePathTest {
    @Test
    fun builtUnderAPathOpensThere() {
        val script = """<script type="module" crossorigin src="/my-deck/assets/index-B1.js"></script>"""
        assertEquals("/my-deck/", basePath(script))
        assertEquals("/a/b/", basePath("""<link rel="stylesheet" href="/a/b/assets/index.css">"""))
    }

    @Test
    fun otherDocumentsOpenAtTheRoot() {
        assertEquals("/", basePath("""<script src="/assets/index.js"></script>"""))
        assertEquals("/", basePath("""<script src="./assets/index.js"></script>"""))
        // 다른 사이트와 본문의 링크
        assertEquals("/", basePath("""<script src="//cdn.example/x/assets/a.js"></script>"""))
        assertEquals("/", basePath("""<script src="https://cdn.example/x/assets/a.js"></script>"""))
        assertEquals("/", basePath("""<a href="/x/assets/a.pdf">x</a>"""))
    }
}
