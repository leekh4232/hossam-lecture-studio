package kr.hossam.lecturestudio.android.feature.document.classroom

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kr.hossam.lecturestudio.android.core.model.PageSize
import kr.hossam.lecturestudio.android.core.model.classroom.ClassTelling
import kr.hossam.lecturestudio.android.core.model.classroom.TimedLine
import kr.hossam.lecturestudio.android.core.model.lesson.Spot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PdfClassTest {
    /** 폭 600, 높이 800인 쪽의 (100, 50)이 시계 방향으로 돌린 쪽에서 있는 자리 */
    @Test
    fun aLineOnATurnedPageIsPutWhereItWas() {
        val start = Spot(100.0, 50.0)
        val upright = PageSize(600f, 800f)
        val sideways = PageSize(800f, 600f)
        assertEquals(start, Unturned(upright, 0).spot(start))
        assertEquals(start, Unturned(sideways, 1).spot(Spot(750.0, 100.0)))
        assertEquals(start, Unturned(upright, 2).spot(Spot(500.0, 750.0)))
        assertEquals(start, Unturned(sideways, 3).spot(Spot(50.0, 500.0)))
    }

    /** 녹음을 시작하지 않게 함 */
    @Test
    fun aDocumentClosedWhileItIsCopiedIsTold() =
        runBlocking {
            var isClosed = false
            val tell =
                object : ClassTelling {
                    override fun place(
                        page: Int,
                        click: Int,
                        at: Double,
                    ) = Unit

                    override fun line(
                        line: TimedLine,
                        points: List<Spot>,
                        width: Double,
                    ) = true

                    override fun gone(
                        inks: List<Int>,
                        at: Double,
                    ) = Unit

                    override fun closed() {
                        isClosed = true
                    }
                }
            val pdf = PdfClass(this, { "수업.pdf" }) { CompletableDeferred<FiledInk>().await() }
            val beginning = launch(start = CoroutineStart.UNDISPATCHED) { pdf.begin(File("."), "수업", tell) }
            pdf.close()
            assertTrue(isClosed)
            beginning.cancelAndJoin()
        }
}
