package kr.hossam.lecturestudio.android.core.data.files

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kr.hossam.lecturestudio.android.core.model.classroom.ClassHead
import kr.hossam.lecturestudio.android.core.model.classroom.ClassNote
import kr.hossam.lecturestudio.android.core.model.lesson.parseLesson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(RobolectricTestRunner::class)
class ClassFoldersTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private lateinit var folders: ClassFolders

    @Before
    fun setUp() {
        folders = again()
    }

    /** 앱을 다시 켬 */
    private fun again(): ClassFolders {
        val storage = SharedStorage(ApplicationProvider.getApplicationContext<Context>(), { false }, { emptyList() })
        return ClassFolders(storage, File(temporary.root, "class"))
    }

    private fun record(
        folder: File,
        ms: Int,
    ) = folders.open(folder, ClassHead("수업", "수업.pdf")).use { parts ->
        parts.note(ClassNote.Place(0.0, page = 1, click = 0))
        parts.note(ClassNote.Place(600.0, page = 2, click = 0))
        // 표본의 값은 몇 ms인지
        parts.sound(ShortArray(ms * 48) { (it / 48).toShort() }, 0, ms * 48)
    }

    @Test
    fun `a class cut off is made into its lecture at the next start`() {
        val folder = folders.create("수업")
        record(folder, ms = 1500)
        val notes = File(folder, "recording/notes.jsonl")
        // 음성을 자르다 꺼진 것과 적다 끊긴 줄
        File(folder, "audio").mkdir()
        File(folder, "audio/s001.wav.tmp").writeText("반")
        notes.appendText("""{"t":900,"pa""")
        val lesson = again().run { finish(left.single())!! }
        assertEquals(File(folder, "lesson.json"), lesson)
        assertEquals(listOf(1, 2), parseLesson(lesson.readText()).lesson!!.scenes.map { it.page })
        val second = File(folder, "audio/s002.wav").readBytes()
        assertEquals(44 + 900 * 48 * 2, second.size)
        assertEquals(
            600,
            ByteBuffer
                .wrap(second)
                .order(ByteOrder.LITTLE_ENDIAN)
                .getShort(44)
                .toInt(),
        )
        assertFalse(File(folder, "recording").exists())
        assertEquals(emptyList<File>(), again().left)
    }

    @Test
    fun `lectures of the same name are kept apart`() {
        val names = List(3) { folders.create("같은 이름").apply { record(this, 1000) }.name }
        assertEquals(listOf("같은 이름", "같은 이름 (2)", "같은 이름 (3)"), names)
    }

    @Test
    fun `a class without a sound leaves nothing, and one with a sound is never thrown away`() {
        val empty = folders.create("빈 수업")
        record(empty, ms = 0)
        assertNull(folders.finish(empty))
        assertFalse(empty.exists())
        val heard = folders.create("들은 수업")
        record(heard, ms = 1000)
        folders.drop(heard)
        File(heard, "recording/notes.jsonl").writeText("깨짐")
        val refused = runCatching { folders.finish(heard) }.exceptionOrNull()
        assertTrue(refused is IOException)
        assertTrue(File(heard, "recording/sound.pcm").exists())
    }

    @Test
    fun `a class that could not be finished is not forgotten when another one is held`() {
        val stuck = folders.create("막힌 수업")
        record(stuck, ms = 1000)
        val notes = File(stuck, "recording/notes.jsonl")
        val told = notes.readText()
        notes.writeText("깨짐")
        assertTrue(runCatching { folders.finish(stuck) }.isFailure)
        // 앱을 켤 때마다 되풀이하지 않게 표시가 남음
        assertTrue(again().hasTried(stuck))
        val next = folders.create("다음 수업")
        assertFalse(folders.hasTried(next))
        record(next, ms = 1000)
        assertEquals(File(next, "lesson.json"), folders.finish(next))
        assertEquals(listOf(stuck), again().left)
        notes.writeText(told)
        assertEquals(File(stuck, "lesson.json"), again().finish(stuck))
    }
}
