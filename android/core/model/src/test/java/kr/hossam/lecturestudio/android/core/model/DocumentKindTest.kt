package kr.hossam.lecturestudio.android.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class DocumentKindTest {
    @Test
    fun extensionWinsOverMime() {
        assertEquals(DocumentKind.MARKDOWN, DocumentKind.of("강의노트.md", "application/octet-stream"))
        assertEquals(DocumentKind.MARKDOWN, DocumentKind.of("README.Markdown", "text/plain"))
        assertEquals(DocumentKind.NOTEBOOK, DocumentKind.of("01.실습.ipynb", "application/octet-stream"))
        assertEquals(DocumentKind.HTML, DocumentKind.of("index.html", "text/plain"))
        assertEquals(DocumentKind.HTML, DocumentKind.of("OLD.HTM", "application/octet-stream"))
        assertEquals(DocumentKind.PDF, DocumentKind.of("a.md.pdf", "text/markdown"))
        assertEquals(DocumentKind.LESSON, DocumentKind.of("강의.v2.lecture", "application/octet-stream"))
        assertEquals(DocumentKind.LESSON, DocumentKind.of("강의/lesson.json", "application/json"))
        assertEquals(DocumentKind.DRAFT, DocumentKind.of("강의/draft.json", "application/json"))
        assertEquals(DocumentKind.NOTEBOOK, DocumentKind.of("my-lesson.json", "application/json"))
    }

    @Test
    fun mimeDecidesWhenNameHasNoKnownExtension() {
        assertEquals(DocumentKind.MARKDOWN, DocumentKind.of("document:1234", "text/markdown"))
        assertEquals(DocumentKind.MARKDOWN, DocumentKind.of("notes", "text/x-markdown"))
        assertEquals(DocumentKind.NOTEBOOK, DocumentKind.of("document:1234", "application/x-ipynb+json"))
        assertEquals(DocumentKind.NOTEBOOK, DocumentKind.of("document:1234", "application/json"))
        assertEquals(DocumentKind.HTML, DocumentKind.of("document:1234", "text/html"))
        assertEquals(DocumentKind.PDF, DocumentKind.of("md", "application/pdf"))
    }

    @Test
    fun opensOnlyKnownExtensions() {
        assertEquals(listOf(true, true, true, true), listOf("a.PDF", "b.md", "c.ipynb", "d.htm").map(DocumentKind::opens))
        assertEquals(listOf(false, false, false), listOf("memo.txt", "pdf", "a.pdf.zip").map(DocumentKind::opens))
    }

    @Test
    fun unknownFileGoesToPdfEngine() {
        assertEquals(DocumentKind.PDF, DocumentKind.of("memo.txt", "text/plain"))
        assertEquals(DocumentKind.PDF, DocumentKind.of(""))
    }

    @Test
    fun mixedKindsShareTheNarrowestMime() {
        assertEquals("application/pdf", DocumentKind.commonMime(listOf(DocumentKind.PDF, DocumentKind.PDF)))
        assertEquals("text/*", DocumentKind.commonMime(listOf(DocumentKind.MARKDOWN, DocumentKind.HTML)))
        assertEquals("application/*", DocumentKind.commonMime(listOf(DocumentKind.PDF, DocumentKind.NOTEBOOK)))
        assertEquals("*/*", DocumentKind.commonMime(listOf(DocumentKind.PDF, DocumentKind.HTML)))
    }
}
