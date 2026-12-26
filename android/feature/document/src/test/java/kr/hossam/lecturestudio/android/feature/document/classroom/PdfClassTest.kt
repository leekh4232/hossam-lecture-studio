package kr.hossam.lecturestudio.android.feature.document.classroom

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kr.hossam.lecturestudio.android.core.model.FloatRect
import kr.hossam.lecturestudio.android.core.model.InkStyle
import kr.hossam.lecturestudio.android.core.model.PageSize
import kr.hossam.lecturestudio.android.core.model.Pt
import kr.hossam.lecturestudio.android.core.model.classroom.ClassTelling
import kr.hossam.lecturestudio.android.core.model.classroom.TimedLine
import kr.hossam.lecturestudio.android.core.model.lesson.Spot
import kr.hossam.lecturestudio.android.engine.api.AnnotKind
import kr.hossam.lecturestudio.android.engine.api.Annotator
import kr.hossam.lecturestudio.android.engine.api.OpenDocument
import kr.hossam.lecturestudio.android.engine.api.PageAnnot
import kr.hossam.lecturestudio.android.feature.document.reader.PageCanvasState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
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

    private class Paper(
        /** 연 파일에서의 쪽 번호 */
        var ids: List<Int>,
        var turned: List<Int>,
        known: Int = ids.size,
        base: OpenDocument = unused(),
    ) : OpenDocument by base {
        /** 있으면 판서를 읽는 것이 이것을 기다림 */
        var gate: CompletableDeferred<Unit>? = null
        override val pageCount get() = ids.size
        override val sizesKnown = MutableStateFlow(known)

        private fun isKnown(index: Int) = index < sizesKnown.value

        override fun pageSize(index: Int) = if (isKnown(index) && turned[index] % 2 == 1) PageSize(800f, 600f) else PageSize(600f, 800f)

        override fun turns(index: Int) = if (isKnown(index)) turned[index] else 0

        override fun pageId(index: Int) = ids[index]

        val marks = mutableMapOf<Int, List<PageAnnot>>()
        override val annotator =
            object : Annotator by unused() {
                override suspend fun annots(page: Int): List<PageAnnot> {
                    val id = ids[page]
                    gate?.await()
                    return marks[id].orEmpty()
                }
            }
    }

    private class Told : ClassTelling {
        val lines = mutableListOf<Pair<Int, Spot>>()

        override fun place(
            page: Int,
            click: Int,
            at: Double,
        ) = Unit

        override fun line(
            line: TimedLine,
            points: List<Spot>,
            width: Double,
        ) = true.also { lines += line.page to line.line.points[0] }

        override fun gone(
            inks: List<Int>,
            at: Double,
        ) = Unit

        override fun closed() = error("not closed")
    }

    private fun ink(at: Pt): PageAnnot {
        val around = FloatRect(at.x, at.y, at.x + 1, at.y + 1)
        return PageAnnot(1, AnnotKind.INK, around, listOf(around), InkStyle(0, 2f, 1f), lines = listOf(listOf(at, Pt(at.x + 1, at.y + 1))))
    }

    /** 읽기를 기다리는 동안 앞의 쪽을 지우면 뒤의 쪽이 옮겨 옴 */
    @Test
    fun aPageThatMovesWhileItIsReadKeepsItsNumberAndTurn() =
        runBlocking {
            val told = Told()
            val paper = Paper(ids = listOf(0, 1, 2), turned = listOf(0, 0, 1))
            val pdf = PdfClass(this, { "수업.pdf" }) { FiledInk.of(paper) }
            val canvas = PageCanvasState()
            pdf.follow(paper, canvas)
            pdf.begin(File("."), "수업", told)
            paper.marks[2] = listOf(ink(Pt(750f, 100f)))
            val gate = CompletableDeferred<Unit>().also { paper.gate = it }
            pdf.edited(page = 2)
            paper.ids = listOf(2)
            paper.turned = listOf(1)
            pdf.follow(paper, canvas)
            gate.complete(Unit)
            pdf.settle()
            assertEquals(listOf(3 to Spot(750.0, 100.0)), told.lines)
            pdf.end()
        }

    /** 저장한 뒤 다시 연 문서는 뒤쪽이 얼마나 돌아가 있는지 나중에 앎 */
    @Test
    fun aPageOfAReopenedDocumentIsReadOnceItsTurnIsKnown() =
        runBlocking {
            val told = Told()
            val paper = Paper(ids = listOf(0, 1), turned = listOf(0, 0))
            val pdf = PdfClass(this, { "수업.pdf" }) { FiledInk.of(paper) }
            val canvas = PageCanvasState()
            pdf.follow(paper, canvas)
            pdf.begin(File("."), "수업", told)
            val saved = Paper(ids = listOf(0, 1), turned = listOf(0, 1), known = 1)
            saved.marks[1] = listOf(ink(Pt(750f, 100f)))
            pdf.follow(saved, canvas)
            pdf.edited(page = 1)
            yield()
            assertEquals(emptyList<Any>(), told.lines)
            saved.sizesKnown.value = 2
            pdf.settle()
            assertEquals(listOf(2 to Spot(100.0, 50.0)), told.lines)
            pdf.end()
        }
}

/** 부르지 않을 것 */
private inline fun <reified T : Any> unused(): T =
    T::class.java.cast(Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ -> error(method.name) })!!
