package kr.hossam.lecturestudio.android.core.model.lesson

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** 장면 편집이 lesson.json을 고치는 법. 저장한 글은 PC판과 같아야 함 */
class LessonDraftTest {
    private fun draft(vararg scenes: String) = LessonDraft.of("""{"scenes":[${scenes.joinToString()}]}""")

    private fun LessonDraft.line() = text.replace(Regex("\n *"), "").removePrefix("{\"scenes\": [").removeSuffix("]}")

    @Test
    fun `what was not touched is written as it was`() {
        val text =
            """
            {
              "version": 1.0,
              "mine": {
                "b": [],
                "a": {},
                "수": [
                  1e3,
                  0.10,
                  null
                ]
              },
              "scenes": [
                {
                  "later": "모르는 \"필드\"",
                  "id": "a",
                  "text": "가",
                  "audio": "a.wav"
                }
              ]
            }

            """.trimIndent()
        assertEquals(text, LessonDraft.of(text).text)
        val said = LessonDraft.of(text).setText(0, "나").text
        assertEquals(text.replace("\"가\"", "\"나\"").replace("\"a.wav\"", "\"a.wav\",\n      \"audio_text\": \"가\""), said)
    }

    @Test
    fun `the text the voice was made from is kept once`() {
        val once = draft("""{"text":"가","audio":"a"}""").setText(0, "나")
        assertEquals("""{"text": "다","audio": "a","audio_text": "가"}""", once.setText(0, "다").line())
        assertEquals("""{"text": "나"}""", draft("""{"text":"가"}""").setText(0, "나").line())
        assertEquals("""{"audio": "a","text": "나","audio_text": ""}""", draft("""{"audio":"a"}""").setText(0, "나").line())
        assertEquals("""{"audio": "a"}""", draft("""{"audio":"a"}""").setText(0, "").line())
    }

    @Test
    fun `a mark that goes is no longer erased`() {
        val mark = """{"do":"box","id":"m"}"""
        val both = """{"do":"erase","ids":["m","n"]}"""
        val erase = """{"do":"erase","ids":["m"]}"""
        val kept = { steps: String -> """{"page":1,"keep_marks":true,"steps":[$steps]}""" }
        val all = draft("""{"page":1,"steps":[$mark,$both]}""", kept(erase), kept(both).replace("keep_marks", "no_marks"), kept(erase))
        assertEquals(
            """{"page": 1,"steps": [{"do": "erase","ids": ["n"]}]},{"page": 1,"keep_marks": true,"steps": []},""" +
                """{"page": 1,"no_marks": true,"steps": [{"do": "erase","ids": ["m","n"]}]},""" +
                """{"page": 1,"keep_marks": true,"steps": [{"do": "erase","ids": ["m"]}]}""",
            all.removeStep(0, 0).line(),
        )
        // 같은 이름이 또 있으면 그것을 지우는 말일 수 있음
        val again = draft("""{"steps":[$mark,$mark,$erase]}""").removeStep(0, 0)
        assertEquals("""{"steps": [{"do": "box","id": "m"},{"do": "erase","ids": ["m"]}]}""", again.line())
    }

    @Test
    fun `a scene of a flowing document stays where it was`() {
        val shows = arrayOf("""{"id":"a"}""", """{"id":"b","show":1}""", """{"id":"q","quiz":0}""", """{"id":"c"}""", """{"id":"d"}""")
        val gone = draft(*shows).removeScene(1, flows = true)
        assertEquals("""{"id": "a"},{"id": "q","quiz": 0},{"id": "c","show": 1},{"id": "d"}""", gone.line())
        val moved = draft(*shows).moveScene(4, 0, flows = true)
        assertEquals("""{"id": "d","show": 1},{"id": "a"},{"id": "b","show": 1},{"id": "q","quiz": 0},{"id": "c"}""", moved.line())
        assertEquals("""{"id": "a"},{"id": "q","quiz": 0},{"id": "c"},{"id": "d"}""", draft(*shows).removeScene(1, flows = false).line())
    }

    private fun step(text: String) = draft("""{"steps":[$text]}""").step(0, 0)

    private fun JsonObject.line() = toString()

    @Test
    fun `a stroke moves within its page, and its points follow its length`() {
        val ink =
            step("""{"do":"ink","start_ms":10,"duration_ms":100,"end_ms":120,"points":[[0.2,0.5,0],[0.6,0.90001,50],[0.6,0.5,100]]}""")
        assertEquals("[[0.3,0.4,0],[0.7,0.8,50],[0.7,0.4,100]]", movedInk(ink, 0.1, -0.1)["points"].toString())
        assertEquals("[[0.6,0.6,0],[1,1,50],[1,0.6,100]]", movedInk(ink, 3.0, 3.0)["points"].toString())
        val long = timed(ink, 20.4, 201.0)
        assertEquals("[[0.2,0.5,0],[0.6,0.90001,101],[0.6,0.5,201]]", long["points"].toString())
        assertEquals(listOf("20", "201", "221"), listOf("start_ms", "duration_ms", "end_ms").map { long[it].toString() })
        assertEquals("""{"do":"box","start_ms":5}""", timed(step("""{"do":"box"}"""), 5.0, null).line())
    }

    @Test
    fun `places are written to the fourth digit`() {
        val whole = Box(0.0, 0.0, 300.0, 100.0)
        assertEquals("[0.3333,0,0.3333,1]", areaOf(Box(100.0, -5.0, 200.0, 100.0), whole).toString())
        assertEquals("0.0001", decimalOf(0.00012).toString())
        assertEquals("""{"a":2}""", JsonObject(mapOf("a" to JsonPrimitive(1))).with("a", msOf(1.5)).line())
    }

    @Test
    fun `a pack is written anew with all it had`() {
        val old = File.createTempFile("old", ".lecture")
        val new = File.createTempFile("new", ".lecture")
        val again = File.createTempFile("again", ".lecture")
        val voice = ByteArray(700_000) { (it * 31 % 251).toByte() }
        try {
            ZipOutputStream(old.outputStream()).use { zip ->
                zip.putNextEntry(ZipEntry("빈 폴더/"))
                zip.putNextEntry(ZipEntry("lesson.json").apply { comment = "x" })
                zip.write("처음".encodeToByteArray())
                zip.putNextEntry(ZipEntry("모르는 파일.bin"))
                zip.write(voice)
                val stored = ZipEntry("audio/a.wav")
                stored.method = ZipEntry.STORED
                stored.size = voice.size.toLong()
                stored.crc = CRC32().apply { update(voice) }.value
                zip.putNextEntry(stored)
                zip.write(voice)
            }
            repack(old, new, "둘째")
            repack(new, again, "셋째")
            ZipFile(again).use { zip ->
                val names =
                    zip
                        .entries()
                        .asSequence()
                        .map { it.name }
                        .toList()
                assertEquals(listOf("빈 폴더/", "lesson.json", "모르는 파일.bin", "audio/a.wav", "lesson.before-edit.json"), names)
                val read = { name: String -> zip.getInputStream(zip.getEntry(name)).readBytes() }
                assertEquals("셋째", read("lesson.json").decodeToString())
                assertEquals("처음", read("lesson.before-edit.json").decodeToString())
                assertArrayEquals(voice, read("모르는 파일.bin"))
                assertArrayEquals(voice, read("audio/a.wav"))
                assertEquals(ZipEntry.STORED, zip.getEntry("audio/a.wav").method)
            }
            PackedLesson(RandomAccessFile(again, "r").channel).use { pack ->
                assertArrayEquals(voice, pack.open("audio/a.wav").readBytes())
            }
        } finally {
            listOf(old, new, again).forEach { it.delete() }
        }
    }

    private fun repack(
        from: File,
        to: File,
        lesson: String,
    ) = PackedLesson(RandomAccessFile(from, "r").channel).use { pack ->
        to.outputStream().use { pack.repack(lesson.encodeToByteArray(), it) }
    }
}
