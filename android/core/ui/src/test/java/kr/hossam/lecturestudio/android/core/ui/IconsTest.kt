package kr.hossam.lecturestudio.android.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class IconsTest {
    /** 안드로이드 10은 `z` 뒤의 상대 이동(`m`)을 다른 자리에서 셈해 아이콘이 깨짐. 하위 경로는 `M`으로 시작함 */
    @Test
    fun subpathsStartAtAbsolutePlaces() {
        val icons = checkNotNull(File("src/main/res/drawable").listFiles())
        assertTrue(icons.size > 50)
        val broken = icons.filter { Regex("""[zZ]\s*m""").containsMatchIn(it.readText()) }
        assertEquals(emptyList<String>(), broken.map { it.name })
    }
}
