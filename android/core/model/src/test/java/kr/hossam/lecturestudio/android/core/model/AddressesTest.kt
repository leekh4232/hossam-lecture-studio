package kr.hossam.lecturestudio.android.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
        assertEquals(1, mapOf(apart to 1).named("그림.png"))
        assertEquals(1, mapOf("그림.png" to 1).named(apart))
        // 둘 다 있으면 적힌 것
        assertEquals(2, mapOf("그림.png" to 1, apart to 2).named(apart))
        assertNull(mapOf(apart to 1).named("그림"))
    }
}
