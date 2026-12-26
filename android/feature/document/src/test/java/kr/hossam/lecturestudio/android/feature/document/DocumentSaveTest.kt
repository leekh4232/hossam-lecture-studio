package kr.hossam.lecturestudio.android.feature.document

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.geometry.Offset
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kr.hossam.lecturestudio.android.core.data.AppStores
import kr.hossam.lecturestudio.android.core.data.files.DocumentFiles
import kr.hossam.lecturestudio.android.core.data.files.SharedStorage
import kr.hossam.lecturestudio.android.core.data.recent.Thumbnails
import kr.hossam.lecturestudio.android.core.data.settings.AppSettings
import kr.hossam.lecturestudio.android.core.model.InkTool
import kr.hossam.lecturestudio.android.core.model.PageGeometry
import kr.hossam.lecturestudio.android.core.model.PageSize
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.engine.api.EditableDocument
import kr.hossam.lecturestudio.android.feature.document.output.Captures
import kr.hossam.lecturestudio.android.feature.document.output.WorkFiles
import kr.hossam.lecturestudio.android.feature.document.save.DocumentEvent
import kr.hossam.lecturestudio.android.feature.document.save.DocumentSaver
import kr.hossam.lecturestudio.android.feature.document.save.SaveDialog
import kr.hossam.lecturestudio.android.feature.document.save.SaveStep
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowEnvironment
import java.io.File

/** 저장, 다시 열기, 임시 보관을 문서 화면 모델에서 이어서 봄. 파일은 진짜이고 엔진만 [TextEngine]임 */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [SharedDescriptor::class])
class DocumentSaveTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val engine = TextEngine()
    private lateinit var storage: SharedStorage
    private lateinit var files: DocumentFiles
    private lateinit var stores: AppStores
    private lateinit var settings: AppSettings
    private val said = mutableListOf<DocumentEvent>()
    private var opened = ViewModelStore()

    @Before
    fun setUp() {
        ShadowEnvironment.addExternalDir("volume")
        storage = SharedStorage(context)
        storage.lectures.mkdirs()
        files = DocumentFiles(context.contentResolver, storage)
        stores = AppStores(context, files)
        settings = AppSettings(context)
    }

    @After
    fun tearDown() {
        opened.clear()
        idleUntil("nothing left") { true }
        scope.cancel()
    }

    private fun idleUntil(
        what: String,
        done: () -> Boolean,
    ) {
        val end = System.currentTimeMillis() + 10_000
        do {
            shadowOf(Looper.getMainLooper()).idle()
            if (done()) return
            Thread.sleep(5)
        } while (System.currentTimeMillis() < end)
        throw AssertionError("timed out: $what, said $said")
    }

    private fun file(
        name: String,
        text: String = "page\npage\n",
    ) = File(storage.lectures, name).apply { writeText(text) }

    private fun open(file: File): DocumentViewModel {
        val model =
            DocumentViewModel(
                Uri.fromFile(file),
                files,
                storage,
                stores.recent,
                Thumbnails(temporary.root.resolve("thumbnails")),
                engine,
                DocumentSaver(files, stores.pendingSaves, engine),
                WorkFiles(temporary.root.resolve("work")),
                Captures(temporary.root.resolve("captures")),
                stores.drafts,
                stores.bookmarks,
                settings,
                stores.signatures,
                openUris = { emptyList() },
                scope,
            )
        opened.put(file.path, model)
        scope.launch(Dispatchers.Main) { model.events.collect { said += it } }
        idleUntil("opening") { model.state.value.load !is DocumentLoad.Opening }
        return model
    }

    /** 앱이 꺼졌다 켜진 것처럼 모델을 버림. 저장하지 않은 변경은 임시 보관에만 남음 */
    private fun quit() {
        opened.clear()
        opened = ViewModelStore()
        said.clear()
    }

    private val DocumentViewModel.ink get() = (state.value.load as DocumentLoad.Ready).ink
    private val DocumentViewModel.isIdle get() = state.value.saving == null

    /** 메모 도구로 빈 곳을 눌러 [text]를 씀. 아직 마치지 않음 */
    private fun DocumentViewModel.type(text: String) {
        val load = state.value.load as DocumentLoad.Ready
        val geometry = PageGeometry(List(load.document.pageCount) { PageSize(595f, 842f) }, 595f, 842f, gap = 0f)
        load.canvas.relayout(geometry, actualScale = 1f, sizesKnown = true)
        ink.pickTool(InkTool.NOTE)
        idleUntil("picking the tool") { ink.tools.tool == InkTool.NOTE }
        ink.tap(Offset(300f, 400f), tolerance = 1f)
        idleUntil("opening the note") { ink.editor != null }
        ink.editor!!.state.edit { append(text) }
    }

    private fun DocumentViewModel.write(text: String) {
        val before = state.value.changes
        type(text)
        ink.finishEditing()
        idleUntil("writing") { state.value.changes == before + 1 }
    }

    private fun DocumentViewModel.addPage() {
        val before = state.value.changes
        addBlankPage(0)
        idleUntil("adding a page") { state.value.changes == before + 1 && isIdle }
    }

    private fun DocumentViewModel.saveAndWait() {
        val heard = said.size
        save()
        idleUntil("saving") { isIdle && (said.size > heard || state.value.dialog != null) }
    }

    @Test
    fun savedFileHasTheMarks() {
        val file = file("a.pdf")
        val model = open(file)
        model.write("one")
        model.saveAndWait()
        assertEquals("page\npage\nmark one\n", file.readText())
        assertEquals(0, model.state.value.changes)
    }

    @Test
    fun fileWithoutTheMarksIsNotCalledSaved() {
        val file = file("a.pdf")
        val model = open(file)
        engine.losesMarks = true
        model.write("one")
        model.saveAndWait()
        assertEquals(listOf<DocumentEvent>(DocumentEvent.Say(R.string.save_failed)), said)
        assertEquals("page\npage\n", file.readText())
        assertEquals(1, model.state.value.changes)
        // 되돌린 파일은 고친 때가 바뀌었어도 되살릴 수 있음
        file.setLastModified(file.lastModified() + 5000)
        model.saveAndWait()
        quit()
        val draft = open(file).state.value.load as DocumentLoad.DraftFound
        assertTrue(draft.restorable)
        // 전체를 새로 쓰는 저장도 원래 파일을 바꾸기 전에 견줌
        file("b.pdf").let { other ->
            val whole = open(other)
            whole.write("one")
            whole.addPage()
            whole.saveAndWait()
            assertEquals("page\npage\n", other.readText())
            assertEquals(2, whole.state.value.changes)
        }
    }

    @Test
    fun changesOfADeletedFileAreSavedElsewhere() {
        val file = file("a.pdf")
        val model = open(file)
        model.write("one")
        file.delete()
        model.saveAndWait()
        assertEquals(SaveDialog.Gone(null), model.state.value.dialog)
        assertEquals(1, model.state.value.changes)
        // 다시 저장해도 다른 이름을 권함
        model.closeDialog()
        model.saveAndWait()
        assertEquals(SaveDialog.Gone(null), model.state.value.dialog)

        model.askSaveAs()
        val copy = file("copy.pdf", text = "")
        model.saveAs(Uri.fromFile(copy), flatten = false, security = null, leave = null)
        idleUntil("saving the copy") { model.isIdle && model.state.value.changes == 0 }
        assertEquals("page\npage\nmark one\n", copy.readText())
        model.write("two")
        model.saveAndWait()
        assertEquals("page\npage\nmark one\nmark two\n", copy.readText())
    }

    @Test
    fun refusedWholeSaveKeepsTheChanges() {
        val file = file("a.pdf")
        val model = open(file)
        model.write("one")
        model.addPage()
        file.setWritable(false)
        model.saveAndWait()
        assertEquals(DocumentEvent.Say(R.string.save_failed), said.last())
        assertEquals("page\npage\n", file.readText())
        assertEquals(2, model.state.value.changes)
        quit()
        val again = open(file)
        assertEquals(2, (again.state.value.load as DocumentLoad.DraftFound).changes)
        file.setWritable(true)
    }

    @Test
    fun copyOfTheSameContentIsAnotherDocument() {
        val first = file("c1.pdf")
        val second = file("c2.pdf")
        open(first).write("one")
        quit()
        val copy = open(second)
        assertTrue(copy.state.value.load is DocumentLoad.Ready)
        copy.write("two")
        quit()
        val model = open(first)
        assertEquals(1, (model.state.value.load as DocumentLoad.DraftFound).changes)
        model.dropDraft()
        idleUntil("dropping") { model.state.value.load is DocumentLoad.Ready }
        quit()
        assertTrue(open(second).state.value.load is DocumentLoad.DraftFound)
        quit()
        // 옮긴 파일은 보관본을 찾음
        val moved = File(storage.lectures, "moved.pdf")
        second.renameTo(moved)
        assertTrue(open(moved).state.value.load is DocumentLoad.DraftFound)
    }

    private val database get() = context.getDatabasePath("lecture-studio.db").path

    @Test
    fun unreadableDraftIsLeftForTheNextTime() {
        val file = file("a.pdf")
        open(file).write("one")
        quit()
        SQLiteDatabase.openDatabase(database, null, 0).use { it.execSQL("ALTER TABLE drafts RENAME TO away") }
        stores = AppStores(context, files)
        val model = open(file)
        idleUntil("telling") { said.isNotEmpty() }
        assertEquals(DocumentEvent.Say(R.string.save_draft_unread), said.single())
        model.write("two")
        quit()
        SQLiteDatabase.openDatabase(database, null, 0).use { it.execSQL("ALTER TABLE away RENAME TO drafts") }
        stores = AppStores(context, files)
        assertEquals(1, (open(file).state.value.load as DocumentLoad.DraftFound).changes)
    }

    /** 「저장」을 눌렀지만 첫 바이트를 쓰기 전에 앱이 꺼짐 */
    private fun stopWhileSaving(
        file: File,
        text: String,
    ) {
        runBlocking { stores.pendingSaves.clean() }
        val content = stores.pendingSaves.newFile().apply { writeText(text) }
        val origin = files.fingerprint(Uri.fromFile(file))
        SQLiteDatabase.openDatabase(database, null, 0).use {
            it.execSQL("INSERT INTO pending_saves VALUES (?, 0, ?, ?)", arrayOf(Uri.fromFile(file).toString(), content.path, origin))
        }
        quit()
        stores = AppStores(context, files)
    }

    @Test
    fun laterChangesAreNotLostToTheUnfinishedSave() {
        val file = file("a.pdf")
        open(file).write("one")
        stopWhileSaving(file, "page\npage\nmark one\n")
        file.setWritable(false)
        val model = open(file)
        model.restoreDraft()
        idleUntil("restoring") { model.state.value.load is DocumentLoad.Ready }
        Thread.sleep(5)
        model.write("two")
        quit()
        file.setWritable(true)
        assertEquals(2, (open(file).state.value.load as DocumentLoad.DraftFound).changes)
        assertEquals("page\npage\n", file.readText())
    }

    @Test
    fun droppedChangesDoNotComeBackWithTheUnfinishedSave() {
        for (restores in listOf(false, true)) {
            val file = file("$restores.pdf", text = "page $restores\n")
            open(file).write("one")
            stopWhileSaving(file, "page $restores\nmark one\n")
            file.setWritable(false)
            val model = open(file)
            if (restores) model.restoreDraft() else model.dropDraft()
            idleUntil("answering") { model.state.value.load is DocumentLoad.Ready }
            if (restores) model.discard(DocumentEvent.Leave(null))
            quit()
            file.setWritable(true)
            // 지우는 일이 앱 수명에서 이어짐
            idleUntil("forgetting") { !File(context.noBackupFilesDir, "saving").listFiles().orEmpty().any() }
            assertTrue(open(file).state.value.load is DocumentLoad.Ready)
            assertEquals("page $restores\n", file.readText())
        }
    }

    @Test
    fun draftOfAnUnseenPlaceIsAskedByNameAndKept() {
        val file = file("a.pdf")
        open(file).write("one")
        quit()
        // 뽑아 둔 USB의 파일
        val away = "content://usb/document/1234-ABCD%3Aa.pdf"
        SQLiteDatabase.openDatabase(database, null, 0).use { it.execSQL("UPDATE drafts SET uri = ?", arrayOf(away)) }
        stores = AppStores(context, files)
        val draft = { model: DocumentViewModel -> model.state.value.load as? DocumentLoad.DraftFound }

        val dropping = open(file)
        assertEquals("a.pdf", draft(dropping)!!.from)
        dropping.dropDraft()
        idleUntil("dropping") { dropping.state.value.load is DocumentLoad.Ready }
        quit()
        assertEquals(null, draft(open(file)))
        quit()

        val copy = file("copy.pdf").apply { setLastModified(file.lastModified()) }
        val restoring = open(copy)
        assertEquals("a.pdf", draft(restoring)!!.from)
        restoring.restoreDraft()
        idleUntil("restoring") { restoring.state.value.changes == 1 }
        restoring.saveAndWait()
        assertEquals("page\npage\nmark one\n", copy.readText())
        // 원래 자리의 것은 그대로 남음
        assertEquals(1, runBlocking { stores.drafts.kept() }.count)
    }

    @Test
    fun fileChangedByAnotherAppIsNotMixedWithTheChanges() {
        val file = file("a.pdf")
        val model = open(file)
        model.write("one")
        // 새 파일을 써서 바꿔 끼움
        file("new", text = "page other\n").renameTo(file)
        val flat = file("flat.pdf", text = "")
        model.saveAs(Uri.fromFile(flat), flatten = true, security = null, leave = null)
        idleUntil("flattening") { model.isIdle && said.isNotEmpty() }
        assertEquals("page\npage\nink one\n", flat.readText())
        assertEquals(SaveDialog.ChangedOutside, model.state.value.dialog)
        assertEquals(1, model.state.value.changes)
        assertEquals(2, (model.state.value.load as DocumentLoad.Ready).document.pageCount)
        model.closeDialog()
        model.saveAndWait()
        assertEquals(SaveDialog.ChangedOutside, model.state.value.dialog)
        assertEquals("page other\n", file.readText())
    }

    @Test
    fun undoingAPageKeepsTheNoteBeingWritten() {
        val model = open(file("a.pdf"))
        model.addPage()
        model.type("one")
        model.ink.undo()
        // 쓰던 메모가 먼저 들어가고 그 메모가 되돌려짐. 다시 실행하면 나옴
        idleUntil("undoing") { model.ink.editor == null && (model.state.value.load as DocumentLoad.Ready).document.pageCount == 3 }
        assertEquals(1, model.state.value.changes)
    }

    @Test
    fun answerOfThePickerAfterARestartLeavesNoEmptyFile() {
        val model = open(file("a.pdf"))
        val picked = file("picked.pdf", text = "")
        model.dropPicked(Uri.fromFile(picked))
        idleUntil("dropping") { said.isNotEmpty() }
        assertFalse(picked.exists())
        assertEquals(DocumentEvent.Say(R.string.save_picked_late), said.single())

        val extracted = file("extracted.pdf", text = "")
        model.extractPages(Uri.fromFile(extracted))
        idleUntil("extracting") { said.size == 2 }
        assertFalse(extracted.exists())
        model.insertPages(Uri.fromFile(file("inserted.pdf")))
        idleUntil("inserting") { said.size == 3 }
        assertEquals(DocumentEvent.Say(R.string.pages_insert_late), said.last())
    }

    @Test
    fun finishedCopyStaysWhenTheScreenIsClosedMeanwhile() {
        val model = open(file("a.pdf"))
        val document = (model.state.value.load as DocumentLoad.Ready).document as EditableDocument
        val copy = file("copy.pdf", text = "")
        val saver = DocumentSaver(files, stores.pendingSaves, engine)
        val saving =
            scope.launch(Dispatchers.Main) {
                val job = coroutineContext.job
                saver.saveAs(document, Uri.fromFile(copy), password = null, security = null, flatten = false, onStep = { step, _ ->
                    if (step == SaveStep.Replacing) job.cancel()
                })
            }
        idleUntil("copying") { saving.isCompleted }
        assertTrue(saving.isCancelled)
        assertEquals("page\npage\n", copy.readText())
    }
}
