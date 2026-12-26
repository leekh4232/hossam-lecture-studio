package kr.hossam.lecturestudio.android.core.model

import org.junit.Assert.assertEquals
import org.junit.Test
import java.text.Normalizer

class AddressesTest {
    @Test
    fun percentsThatEscapeNothingStay() {
        assertEquals("100%.png", unescaped("100%.png"))
        assertEquals("100%.png", unescaped("100%25.png"))
        assertEquals("한글 100%.png", unescaped("%ED%95%9C%EA%B8%80%20100%.png"))
        assertEquals("50%ab.png", unescaped("50%ab.png"))
        assertEquals("한%AB😀", unescaped("%ED%95%9C%AB%F0%9F%98%80"))
        // 끝이 잘린 글자
        assertEquals("%ED%95", unescaped("%ED%95"))
        assertEquals("a+b", unescaped("a+b"))
    }

    @Test
    fun namesFromAMacAreFound() {
        val apart = Normalizer.normalize("그림.png", Normalizer.Form.NFD)
        assertEquals(listOf("그림.png", apart), spellings("그림.png"))
        assertEquals(listOf(apart, "그림.png"), spellings(apart))
        assertEquals(listOf("a.png"), spellings("a.png"))
    }
}
