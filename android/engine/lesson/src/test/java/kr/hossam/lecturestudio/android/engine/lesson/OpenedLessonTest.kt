package kr.hossam.lecturestudio.android.engine.lesson

import android.system.ErrnoException
import android.system.OsConstants
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kr.hossam.lecturestudio.android.core.model.lesson.LessonFiles
import kr.hossam.lecturestudio.android.core.model.lesson.LessonVideo
import kr.hossam.lecturestudio.android.engine.api.DocumentEngine
import kr.hossam.lecturestudio.android.engine.api.OpenDocument
import kr.hossam.lecturestudio.android.engine.api.OpenResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import java.io.InputStream
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
class OpenedLessonTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val lesson =
        """{"format":"hossam-lecture","version":1,"title":"강의","document":"a.pdf","scenes":[
            {"id":"s1","page":1,"duration_ms":1000},{"id":"s2","page":1,"audio":"a.wav"},{"id":"s3","page":1,"audio":"b.wav"}]}"""

    /** 시험에서 정한 것만 하는 [T] */
    private inline fun <reified T> fake(crossinline answer: (String) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ -> answer(method.name) } as T

    /** 음성을 읽으면 [trouble]을 던지는 강의 */
    private fun opened(
        lesson: String = this.lesson,
        trouble: () -> Throwable,
    ): OpenedLesson {
        val files =
            object : LessonFiles {
                override fun open(
                    path: List<String>,
                    name: String,
                ): InputStream =
                    if (name == LessonFiles.LESSON) {
                        lesson.byteInputStream()
                    } else {
                        object : InputStream() {
                            override fun read(): Int = throw trouble()
                        }
                    }

                override fun close() = Unit
            }
        val opened = OpenedLesson(LessonSource(files, fake { error("not used") }, fake { error("not used") }, folder.root))
        runBlocking { opened.check() }
        return opened
    }

    private fun faults(opened: OpenedLesson) = opened.errors.map { it.toString() }

    @Test
    fun aFullDiskIsToldOnceAndNotAsABrokenSound() {
        val full = opened { IOException("write", ErrnoException("write", OsConstants.ENOSPC)) }
        assertEquals(listOf("저장 공간이 모자라 강의를 열지 못했습니다. 공간을 비운 뒤 다시 여세요"), faults(full))
        // 다른 까닭은 음성마다 알림
        val broken = faults(opened { IOException("gone") }).filter { "음성을 읽지 못했습니다" in it }
        assertEquals(2, broken.size)
    }

    @Test
    fun aLessonTooBigForTheMemoryIsToldInsteadOfClosingTheApp() {
        val opened = opened { OutOfMemoryError() }
        assertEquals(1, opened.errors.size)
        assertTrue("메모리" in opened.errors.single().message)
        assertNull(opened.lesson)
        assertTrue(opened.times.scenes.isEmpty())
    }

    @Test
    fun preparingTheNextSoundDoesNotStopThePlaying() =
        runBlocking {
            var trouble: () -> Throwable = { IOException("gone") }
            val sound = LessonSound(opened { trouble() })
            sound.prepareAfter(0.0)
            trouble = { IllegalStateException("codec") }
            sound.prepareAfter(0.0)
            // 그만두는 것은 삼키지 않음
            trouble = { CancellationException() }
            assertThrows(CancellationException::class.java) { runBlocking { sound.prepareAfter(0.0) } }
            Unit
        }

    @Test
    fun theClockNeverGoesBeforeWhereItStarted() {
        // 48kHz의 샘플 하나보다 작은 자리에서 시작함
        assertEquals(0.01, LessonSound.msAfter(0.01, heard = 0, end = 100.0), 0.0)
        assertEquals(10.0, LessonSound.msAfter(0.0, heard = RATE / 100L, end = 100.0), 0.0)
        assertEquals(100.0, LessonSound.msAfter(0.0, heard = RATE.toLong(), end = 100.0), 0.0)
    }

    @Test
    fun aPdfLeftWhileItsPagesAreReadIsClosed() =
        runBlocking {
            var closed = 0
            val document =
                fake<OpenDocument> {
                    when (it) {
                        "getSizesKnown" -> MutableStateFlow(1)
                        "getPageCount" -> 2
                        "close" -> closed++.let { }
                        else -> error(it)
                    }
                }
            val engine = fake<DocumentEngine> { OpenResult.Opened(document) }
            val copy = folder.newFile("document.pdf")
            val opening = launch(start = CoroutineStart.UNDISPATCHED) { openPages(engine, copy, "a.pdf", LessonVideo(1280, 720, 30, 0)) }
            assertEquals(0, closed)
            opening.cancelAndJoin()
            assertEquals(1, closed)
        }

    @Test
    fun whatIsHeldIsGivenWhileAnotherIsRead() =
        runBlocking {
            val slow = CompletableDeferred<Unit>()
            val kept =
                Kept<Int, String>({}) {
                    if (it == 2) slow.await()
                    "$it"
                }
            assertEquals("1", kept.get(1))
            val next = async(start = CoroutineStart.UNDISPATCHED) { kept.get(2) }
            // 기다리면 여기서 끝나지 않음
            assertEquals("1", kept.get(1))
            slow.complete(Unit)
            assertEquals("2", next.await())
        }
}
