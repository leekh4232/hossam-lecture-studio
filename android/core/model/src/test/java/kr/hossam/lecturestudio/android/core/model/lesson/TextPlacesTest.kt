package kr.hossam.lecturestudio.android.core.model.lesson

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.text.Normalizer

class TextPlacesTest {
    /** 글자마다 너비 10인 줄들. 줄의 높이는 20 */
    private fun page(vararg lines: String) =
        lines.mapIndexed { y, line -> line.mapIndexed { x, c -> Glyph("$c", Box(x * 10.0, y * 20.0, x * 10.0 + 10, y * 20.0 + 20)) } }

    @Test
    fun `a text goes on over the end of a line, with a box for each`() {
        val found = textPlaces(page("하나 표본  평균은", "크다"), "평균은 크다")
        assertEquals(listOf(listOf(Box(70.0, 0.0, 100.0, 20.0), Box(0.0, 20.0, 20.0, 40.0))), found.map { it.boxes })
        assertEquals("하나 표본 [평균은 크다] ", found[0].around)
    }

    @Test
    fun `where no text is with its spaces, they do not count`() {
        assertEquals(1, textPlaces(page("바이올", "린 플롯"), "바이올린 플롯").size)
    }

    @Test
    fun `a joined letter is what it stands for`() {
        assertEquals(1, textPlaces(page("ﬁle"), "file").size)
        assertEquals(2, textPlaces(page("aXa"), "a").size)
    }

    @Test
    fun `letters written apart are one letter`() {
        // ㅎ, ㅏ, ㄴ, ㄱ, ㅡ, ㄹ이 따로 놓인 「한글」
        val apart = Normalizer.normalize("한글 표", Normalizer.Form.NFD)
        assertEquals(listOf(listOf(Box(0.0, 0.0, 60.0, 20.0))), textPlaces(page(apart), "한글").map { it.boxes })
        assertEquals(listOf(listOf(Box(30.0, 0.0, 60.0, 20.0))), textPlaces(page(apart), "글").map { it.boxes })
        // 「하」는 「한」이 아님
        assertEquals(0, textPlaces(page(apart), "하").size)
        assertEquals(1, textPlaces(page("cafe\u0301"), "caf\u00e9").size)
    }

    @Test
    fun `a text at more places asks which`() {
        val finder =
            object : PlaceFinder {
                override suspend fun texts(needle: String) = textPlaces(page("표본 표본"), needle)

                override suspend fun pictures() = emptyList<FoundPlace>()

                override val whole = Box(0.0, 0.0, 200.0, 100.0)
            }
        val find = { target: String ->
            val scene = """[{"id":"a","page":1,"duration_ms":1,"steps":[{"do":"box","target":$target}]}]"""
            val read = parseLesson("""{"format":"hossam-lecture","version":1,"title":"a","document":"a.pdf","scenes":$scene}""")
            runCatching {
                runBlocking {
                    finder.find(
                        read.lesson!!
                            .scenes[0]
                            .steps[0]
                            .target!!,
                    )
                }
            }
        }
        assertEquals(
            "글 「표본」: 2곳에 있습니다. nth에 몇 번째인지 1부터 적으세요\n1) [표본] 표본 \n2) 표본 [표본] ",
            find("""{"text":"표본"}""").exceptionOrNull()?.message,
        )
        assertEquals(listOf(Box(30.0, 0.0, 50.0, 20.0)), find("""{"text":"표본","nth":2}""").getOrNull())
        assertEquals(listOf(Box(20.0, 50.0, 120.0, 100.0)), find("""{"area":[0.1,0.5,0.5,0.5]}""").getOrNull())
        assertEquals("그림: 찾지 못했습니다", find("""{"picture":1}""").exceptionOrNull()?.message?.take(12))
        assertEquals("text가 비었습니다", find("""{"text":" "}""").exceptionOrNull()?.message)
    }
}
