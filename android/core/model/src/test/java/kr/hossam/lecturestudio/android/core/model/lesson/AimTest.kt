package kr.hossam.lecturestudio.android.core.model.lesson

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AimTest {
    /** 글자 하나가 10×10인 쪽 */
    private class Page(
        lines: List<String>,
        override val flows: Boolean = false,
        private val picture: Box? = null,
    ) : PlaceFinder {
        private val glyphs = lines.mapIndexed { y, line -> line.mapIndexed { x, c -> Glyph(c.toString(), square(x, y)) } }
        override val whole = Box(0.0, 0.0, 200.0, 100.0)

        private fun square(
            x: Int,
            y: Int,
        ) = Box(x * 10.0, y * 10.0, x * 10.0 + 10, y * 10.0 + 10)

        override suspend fun words() = wordsOf(glyphs)

        override suspend fun texts(needle: String): List<FoundPlace> {
            val all = glyphs.flatten().filter { it.text.isNotBlank() }
            val text = all.joinToString("") { it.text }
            val asked = needle.filterNot { it.isWhitespace() }
            return Regex(Regex.escape(asked)).findAll(text).map { found -> FoundPlace("", all.slice(found.range).map { it.box }) }.toList()
        }

        override suspend fun pictures() = listOfNotNull(picture?.let { FoundPlace("", listOf(it)) })
    }

    private fun aim(
        page: Page,
        vararg boxes: Box,
        free: Boolean = false,
        before: String? = null,
    ) = runBlocking { page.targetAt(boxes.toList(), before?.let { Json.parseToJsonElement(it) as JsonObject }, free)?.toString() }

    @Test
    fun wordsWhoseMiddleIsInsideBecomeText() {
        val page = Page(listOf("ab cd ef", "gh cd"))
        assertEquals("""{"text":"ef"}""", aim(page, Box(55.0, 0.0, 90.0, 10.0)))
        assertEquals("""{"text":"cd ef gh"}""", aim(page, Box(28.0, 0.0, 48.0, 10.0), Box(0.0, 10.0, 20.0, 20.0)))
        assertEquals("여러 곳이면 몇 번째인지 적음", """{"text":"cd","nth":2}""", aim(page, Box(25.0, 10.0, 55.0, 20.0)))
        assertEquals("크기가 없으면 그 자리의 낱말", """{"text":"gh"}""", aim(page, Box(3.0, 14.0, 3.0, 14.0)))
    }

    @Test
    fun anEmptyPlaceBecomesAnArea() {
        val page = Page(listOf("ab"))
        assertEquals("""{"area":[0.5,0.5,0.25,0.1]}""", aim(page, Box(100.0, 50.0, 150.0, 60.0)))
        assertEquals("밖으로 나간 만큼 안으로 옮김", """{"area":[0.9,0,0.1,0.1]}""", aim(page, Box(190.0, -30.0, 210.0, -20.0)))
        assertEquals("글을 찾지 않으면 글 위에서도", """{"area":[0,0,0.1,0.1]}""", aim(page, Box(0.0, 0.0, 20.0, 10.0), free = true))
        val before = """{"text":"ab","nth":1,"mine":1}"""
        assertEquals(
            "모르는 필드는 남김",
            """{"mine":1,"area":[0,0,0.1,0.1]}""",
            aim(page, Box(0.0, 0.0, 20.0, 10.0), free = true, before = before),
        )
    }

    @Test
    fun aFlowingDocumentTakesOnlyTextAndPictures() {
        val page = Page(listOf("ab"), flows = true, picture = Box(100.0, 0.0, 200.0, 100.0))
        assertNull(aim(page, Box(40.0, 40.0, 60.0, 60.0)))
        val inside = Box(110.0, 20.0, 140.0, 60.0)
        assertEquals("""{"picture":1,"area":[0.1,0.2,0.3,0.4]}""", aim(page, inside))
        val before = """{"picture":2}"""
        assertEquals("그림 전체를 가리키던 것은 옮겨도 그림 전체", """{"picture":1}""", aim(page, inside, before = before))
        assertEquals("크기를 바꾸면 그 안의 자리", """{"picture":1,"area":[0.1,0.2,0.3,0.4]}""", aim(page, inside, before = before, free = true))
    }
}
