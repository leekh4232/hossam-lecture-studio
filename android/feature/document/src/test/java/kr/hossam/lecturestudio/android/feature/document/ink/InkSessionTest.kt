package kr.hossam.lecturestudio.android.feature.document.ink

import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kr.hossam.lecturestudio.android.core.data.Kept
import kr.hossam.lecturestudio.android.core.data.settings.AppSettings
import kr.hossam.lecturestudio.android.core.data.settings.Settings
import kr.hossam.lecturestudio.android.core.data.signature.SignatureDao
import kr.hossam.lecturestudio.android.core.data.signature.SignatureRow
import kr.hossam.lecturestudio.android.core.data.signature.Signatures
import kr.hossam.lecturestudio.android.core.model.FloatRect
import kr.hossam.lecturestudio.android.core.model.InkStyle
import kr.hossam.lecturestudio.android.core.model.InkTool
import kr.hossam.lecturestudio.android.core.model.Outcome
import kr.hossam.lecturestudio.android.core.model.PageGeometry
import kr.hossam.lecturestudio.android.core.model.PageSize
import kr.hossam.lecturestudio.android.core.model.Pt
import kr.hossam.lecturestudio.android.engine.api.AnnotCommand
import kr.hossam.lecturestudio.android.engine.api.AnnotKind
import kr.hossam.lecturestudio.android.engine.api.Annotator
import kr.hossam.lecturestudio.android.engine.api.EditHistory
import kr.hossam.lecturestudio.android.engine.api.Edited
import kr.hossam.lecturestudio.android.engine.api.FormField
import kr.hossam.lecturestudio.android.engine.api.PageAnnot
import kr.hossam.lecturestudio.android.engine.api.SelectedText
import kr.hossam.lecturestudio.android.engine.api.TextSelector
import kr.hossam.lecturestudio.android.feature.document.reader.PageCanvasState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** 400×600pt 쪽 하나를 1pt가 1px이게 놓은 문서 */
@RunWith(RobolectricTestRunner::class)
class InkSessionTest {
    private val sent = mutableListOf<AnnotCommand>()
    private val picture = PageAnnot(ref = 7, AnnotKind.PICTURE, PICTURE, listOf(PICTURE), InkStyle(0, 1f, 1f))

    private val annotator =
        object : Annotator {
            override val canAnnotate = true
            override val canFill = true
            override val history = MutableStateFlow(EditHistory())

            override suspend fun annots(page: Int) = listOf(picture)

            override suspend fun fields(page: Int) = emptyList<FormField>()

            override suspend fun run(command: AnnotCommand): Outcome<Edited> {
                sent += command
                return Outcome.Ok(Edited(command.page))
            }
        }

    /** 어디를 눌러도 그 자리에 낱말이 있는 글 */
    private val selector =
        object : TextSelector {
            override val canCopy = true

            override suspend fun select(
                page: Int,
                from: Pt,
                to: Pt,
                words: Boolean,
            ) = SelectedText(page, listOf(FloatRect(to.x - 5, to.y - 5, to.x + 5, to.y + 5)), "낱말")

            override suspend fun find(
                page: Int,
                query: String,
            ) = emptyList<List<FloatRect>>()
        }

    private val noSignatures =
        object : SignatureDao {
            override fun observe() = emptyFlow<Nothing>()

            override suspend fun add(signature: SignatureRow) = 1L

            override fun put(signatures: List<SignatureRow>) = Unit

            override suspend fun delete(id: Long) = Unit

            override suspend fun deleteAll() = Unit

            override suspend fun kept() =
                kr.hossam.lecturestudio.android.core.data
                    .Kept(0, 0)
        }

    private lateinit var session: InkSession
    private lateinit var target: PageInkTarget

    @Before
    fun open() {
        val settings = AppSettings(RuntimeEnvironment.getApplication())
        runBlocking { settings.tools.first() }
        val canvas = PageCanvasState()
        canvas.relayout(PageGeometry(listOf(PageSize(400f, 600f)), 400f, 600f, gap = 0f), actualScale = 1f, sizesKnown = true)
        session =
            InkSession(
                annotator,
                selector,
                canvas,
                settings,
                Settings(),
                Signatures(noSignatures),
                CoroutineScope(Dispatchers.Unconfined),
                onDocumentChanged = {},
                onRepaged = {},
                onDenied = {},
                onBlank = { _, _ -> },
            )
        target = PageInkTarget(session, swipeDistance = 100f)
    }

    private fun press(at: Offset) = target.begin(target.held, at, PenPress(), jitter = 0f)!!

    /** 펜을 끌지 않고 댔다 뗌 */
    private fun penTap(at: Offset) {
        press(at)
        target.tap(at, tolerance = 0f)
    }

    @Test
    fun aStrokeEndsWithTheColorItBeganWith() {
        session.pickTool(InkTool.PEN)
        val style = session.styleOf(InkTool.PEN)!!
        val stroke = press(Offset(10f, 10f))
        assertTrue(session.pickColor((session.tools.color(InkTool.PEN)!! + 1) % 2))
        target.extend(stroke, Offset(90f, 90f), PenPress())
        target.end(stroke)
        assertEquals(style, (sent.single() as AnnotCommand.Ink).style)
    }

    @Test
    fun aFadingStrokeStaysOneWhenThePenIsPickedMidway() {
        session.startPresenting()
        val stroke = press(Offset(10f, 10f))
        session.pickTool(InkTool.PEN)
        target.end(stroke)
        assertEquals(1, session.fadingInk.size)
        assertEquals(emptyList<AnnotCommand>(), sent)
    }

    @Test
    fun aFadingStrokeIsGoneWhenThePresentationEndsMidway() {
        session.startPresenting()
        val stroke = press(Offset(10f, 10f))
        session.stopPresenting()
        // 판서 층은 자기 선을 지워야 함
        var isReleased = false
        target.end(stroke)!!.invoke { isReleased = true }
        assertTrue(isReleased)
        assertEquals(0, session.fadingInk.size + session.pending.size + sent.size)
    }

    @Test
    fun longPressOpensNothingWhilePresenting() {
        assertTrue(target.hasPanel)
        session.startPresenting()
        assertFalse(target.hasPanel)
    }

    @Test
    fun aPenTapOnBlankPageOnlyLetsGoOfWhatWasPicked() {
        session.pickTool(InkTool.SELECT)
        penTap(Offset(150f, 150f))
        assertEquals(picture, session.picked?.annot)
        penTap(Offset(300f, 400f))
        assertNull(session.picked)
        assertNull(session.selection.found)
        // 놓은 뒤에 누르면 낱말을 고름
        penTap(Offset(300f, 400f))
        assertEquals("낱말", session.selection.found?.text)
    }

    @Test
    fun aPenTapBesideAnOpenTextBoxOnlyFinishesIt() {
        session.pickTool(InkTool.TEXT)
        session.tap(Offset(50f, 300f), tolerance = 0f)
        session.editor!!
            .state
            .edit { append("글") }
        session.setTools(session.tools.copy(tool = InkTool.SELECT))
        penTap(Offset(300f, 400f))
        assertFalse(session.isWriting)
        assertNull(session.selection.found)
        assertTrue(sent.single() is AnnotCommand.Write)
    }

    @Test
    fun aSignatureLeavesNothingForTheNext() {
        session.openSigning()
        session.signature += listOf(Pt(0f, 0f), Pt(10f, 10f))
        session.saveSignature()
        assertEquals(emptyList<List<Pt>>(), session.signature.toList())
        assertFalse(session.signing)
    }

    private companion object {
        val PICTURE = FloatRect(100f, 100f, 200f, 200f)
    }
}
