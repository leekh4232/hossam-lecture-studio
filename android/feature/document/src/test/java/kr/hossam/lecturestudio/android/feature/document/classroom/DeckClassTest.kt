package kr.hossam.lecturestudio.android.feature.document.classroom

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kr.hossam.lecturestudio.android.core.model.classroom.ClassClock
import kr.hossam.lecturestudio.android.core.model.classroom.ClassScribe
import kr.hossam.lecturestudio.android.core.model.lesson.lessonPath
import kr.hossam.lecturestudio.android.feature.document.web.HtmlSite
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class DeckClassTest {
    @get:Rule
    val folder = TemporaryFolder()

    private var watch: DeckWatch? = null
    private var isClosed = false
    private val tell = ClassScribe(ClassClock(), { isClosed = true }) {}

    private fun deck(name: String): DeckClass {
        val site = HtmlSite(ApplicationProvider.getApplicationContext<Context>().assets)
        site.open(name, "<p>덱".toByteArray())
        return DeckClass({ watch = it }, site)
    }

    @Test
    fun aNameNoLessonCanCallIsChangedInTheCopy() =
        runBlocking {
            val beginning = async(start = CoroutineStart.UNDISPATCHED) { deck("1강: 소개\\끝.html").begin(folder.root, "수업", tell) }
            watch!!.at(DeckPlace(page = 1, click = 0, left = 0.0, top = 0.0, width = 980.0, height = 552.0, ownWidth = 980.0))
            val document = beginning.await()
            // 쓸 수 없는 이름이면 던짐
            lessonPath(document)
            assertEquals("<p>덱", File(folder.root, document).readText())
        }

    /** 확장자가 잘리면 강의가 부르는 문서의 종류를 알 수 없음 */
    @Test
    fun aLongNameKeepsItsEnding() =
        runBlocking {
            val beginning = async(start = CoroutineStart.UNDISPATCHED) { deck("가".repeat(80) + ".html").begin(folder.root, "수업", tell) }
            watch!!.at(DeckPlace(page = 1, click = 0, left = 0.0, top = 0.0, width = 980.0, height = 552.0, ownWidth = 980.0))
            val document = beginning.await()
            assertTrue(document, document.endsWith("가.html"))
            assertEquals("<p>덱", File(folder.root, document).readText())
        }

    /** 녹음을 시작하지 않게 함 */
    @Test
    fun aDeckClosedWhileItGetsReadyIsTold() =
        runBlocking {
            val deck = deck("덱.html")
            val beginning = launch(start = CoroutineStart.UNDISPATCHED) { deck.begin(folder.root, "수업", tell) }
            deck.close()
            assertTrue(isClosed)
            beginning.cancelAndJoin()
            assertNull(watch)
        }
}
