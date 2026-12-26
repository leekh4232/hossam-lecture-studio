package kr.hossam.lecturestudio.android.core.model.classroom

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import kotlin.math.abs

/** PC판 desktop/src-tauri/src/class.rs의 시험을 옮김 */
class ClassTapeTest {
    private val sound = mutableListOf<Short>()
    private val piece = ShortArray(480) { 16_000 }

    private fun tape() = ClassTape { samples, from, count -> sound += samples.slice(from until from + count) }

    /** [from]ms부터 [to]ms까지 10ms씩 들음. 말한 때보다 [late]만큼 늦게 옴 */
    private fun ClassTape.say(
        from: Long,
        to: Long,
        late: (Long) -> Long = { 0 },
    ) {
        for (ms in from until to step 10) hear(piece, piece.size, ms + 10 + late(ms))
    }

    @Test
    fun `keeps the sound to the clock`() {
        val tape = tape()
        tape.go(0)
        // 가끔 늦는 것은 빈 것이 아님
        tape.say(0, 1000) { if (it % 100 == 0L) 30 else 0 }
        assertEquals(1000, tape.pause(1000))
        // 멈춘 동안의 말은 담지 않음
        tape.say(1000, 3000)
        assertEquals(1000, tape.pause(3000))
        // 첫 토막의 반은 이어 가기 전의 소리
        tape.go(5000)
        tape.hear(piece, piece.size, 5005)
        tape.say(5005, 5505)
        assertEquals(1505, tape.pause(5505))
        assertEquals(1505 * 48, sound.size)
        assertTrue(sound.all { it > 0 })
    }

    @Test
    fun `puts right a sound that drifts`() {
        for (off in listOf(100L, -100L)) {
            val tape = tape()
            tape.go(0)
            tape.say(0, 25_000) { if (it < 1000) 0 else off }
            val kept = tape.pause(0)
            assertTrue("$off: $kept", abs(kept - 25_000 - off) <= 1)
        }
    }

    @Test
    fun `a tape that cannot be written is paused all the same`() {
        var full = false
        val tape = ClassTape { _, _, _ -> if (full) throw IOException("no space") }
        tape.go(0)
        tape.say(0, 1000)
        full = true
        assertThrows(IOException::class.java) { tape.pause(1500) }
        // 끝내는 길에서 다시 멈춰도 던지지 않음
        assertEquals(tape.ms, tape.pause(1600))
    }

    @Test
    fun `waits for the user once the microphone is gone`() {
        val tape = tape()
        tape.go(0)
        tape.say(0, 1000)
        val woken = 3_600_000L
        // 한 시간 잠든 것이 한 시간의 침묵이 되지 않음
        tape.hear(piece, piece.size, woken)
        assertTrue(tape.isLost(woken))
        assertEquals(1000, tape.pause(woken))
    }

    @Test
    fun `a deck calls the files of its folder`() {
        val files = setOf("assets/index.js", "그림 (1).png", ".git/config.js", "a+b.css")
        val calls = { page: String, base: String -> callsFiles(page, base) { it.joinToString("/") in files } }
        assertTrue(calls("""<script src="/assets/index.js?v=1#a"></script>""", "/"))
        assertTrue(calls("""<img src="./%EA%B7%B8%EB%A6%BC%20(1).png">""", "/"))
        assertTrue(calls("url(a+b.css)", "/"))
        assertTrue(calls("""<script src="/수업/assets/index.js"></script>""", "/수업/"))
        assertFalse(calls("""<script src="/수업/assets/index.js"></script>""", "/"))
        assertFalse(calls("""import ".git/config.js"; "../assets/index.js"; 100%.x""", "/"))
    }
}
