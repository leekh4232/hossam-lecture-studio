package kr.hossam.lecturestudio.android.feature.document

import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.flow.MutableStateFlow
import kr.hossam.lecturestudio.android.core.model.AppError
import kr.hossam.lecturestudio.android.core.model.IntRect
import kr.hossam.lecturestudio.android.core.model.NotePage
import kr.hossam.lecturestudio.android.core.model.Outcome
import kr.hossam.lecturestudio.android.core.model.PageSize
import kr.hossam.lecturestudio.android.core.model.Pt
import kr.hossam.lecturestudio.android.engine.api.Access
import kr.hossam.lecturestudio.android.engine.api.AnnotCommand
import kr.hossam.lecturestudio.android.engine.api.Annotator
import kr.hossam.lecturestudio.android.engine.api.DocumentCommand
import kr.hossam.lecturestudio.android.engine.api.DocumentEngine
import kr.hossam.lecturestudio.android.engine.api.EditHistory
import kr.hossam.lecturestudio.android.engine.api.EditableDocument
import kr.hossam.lecturestudio.android.engine.api.Edited
import kr.hossam.lecturestudio.android.engine.api.FormField
import kr.hossam.lecturestudio.android.engine.api.InsertCheck
import kr.hossam.lecturestudio.android.engine.api.OpenProgress
import kr.hossam.lecturestudio.android.engine.api.OpenResult
import kr.hossam.lecturestudio.android.engine.api.OpenSource
import kr.hossam.lecturestudio.android.engine.api.OutlineItem
import kr.hossam.lecturestudio.android.engine.api.PageAnnot
import kr.hossam.lecturestudio.android.engine.api.PageCommand
import kr.hossam.lecturestudio.android.engine.api.PageLink
import kr.hossam.lecturestudio.android.engine.api.PageRenderer
import kr.hossam.lecturestudio.android.engine.api.SecurityChange
import kr.hossam.lecturestudio.android.engine.api.TextSelector
import java.io.File
import java.io.FileInputStream

/**
 * 글 파일을 여는 엔진 흉내. `page`로 시작하는 줄이 쪽, `mark`로 시작하는 줄이 판서임.
 * MuPDF는 기기에서만 돌므로 저장 차례와 임시 보관은 이것으로 시험함
 */
internal class TextEngine : DocumentEngine {
    /** 저장할 때 판서를 말없이 빠뜨림(깨진 PDF에서 MuPDF가 하던 일) */
    var losesMarks = false

    override suspend fun open(
        source: OpenSource,
        password: String?,
        progress: (OpenProgress) -> Unit,
    ): OpenResult {
        // 부르는 쪽이 원래 설명자를 닫아도 읽음
        val descriptor = source.descriptor.dup()
        return OpenResult.Opened(TextDocument(this, descriptor, descriptor.read()))
    }

    override suspend fun flatten(
        source: File,
        password: String?,
        target: File,
    ): AppError? = null.also { target.writeText(source.readText().replace("mark", "ink")) }

    override suspend fun extract(
        source: File,
        password: String?,
        pages: List<Int>,
        target: File,
    ) = error("not used")

    override suspend fun print(
        source: File,
        password: String?,
        pages: List<Int>,
        marks: Boolean,
        target: File,
    ) = error("not used")

    override suspend fun checkInsert(
        source: File,
        password: String?,
    ) = InsertCheck.Broken

    override suspend fun writeNote(
        page: NotePage,
        target: File,
    ) = error("not used")
}

private fun ParcelFileDescriptor.read(): String {
    val channel = FileInputStream(fileDescriptor).channel
    val bytes = java.nio.ByteBuffer.allocate(channel.size().toInt())
    channel.read(bytes, 0)
    return String(bytes.array())
}

internal class TextDocument(
    private val engine: TextEngine,
    private val descriptor: ParcelFileDescriptor,
    private val base: String,
) : EditableDocument,
    Annotator,
    PageRenderer {
    private var text = base
    private val undone = ArrayDeque<String>()
    private val pages get() = text.lines().count { it.startsWith("page") }

    override val pageCount get() = pages
    override val sizesKnown = MutableStateFlow(pages)
    override val repaired = false
    override val access = Access()
    override val annotator: Annotator get() = this
    override val canAnnotate = true
    override val canFill = true
    override val history = MutableStateFlow(EditHistory())
    override val textSelector =
        object : TextSelector {
            override val canCopy = true

            override suspend fun select(
                page: Int,
                from: Pt,
                to: Pt,
                words: Boolean,
            ) = null

            override suspend fun find(
                page: Int,
                query: String,
            ) = emptyList<Nothing>()
        }

    private fun add(line: String) {
        undone += text
        text += line + "\n"
    }

    override suspend fun execute(command: DocumentCommand): AppError? {
        when (command) {
            is AnnotCommand -> run(command)
            is PageCommand -> add("page")
        }
        return null
    }

    override suspend fun run(command: AnnotCommand): Outcome<Edited> {
        val before = pages
        when (command) {
            AnnotCommand.Undo -> text = undone.removeLastOrNull() ?: return Outcome.Ok(Edited(page = null, changed = false))
            is AnnotCommand.AddNote -> add("mark ${command.text}")
            else -> error("not used")
        }
        return Outcome.Ok(Edited(page = 0, repaged = pages != before))
    }

    override suspend fun annots(page: Int) = emptyList<PageAnnot>()

    override suspend fun fields(page: Int) = emptyList<FormField>()

    override suspend fun unlock(password: String) = true

    override suspend fun canAppend() = text.lines().count { it.startsWith("page") } == base.lines().count { it.startsWith("page") }

    override suspend fun isSigned() = false

    override suspend fun extractLeavesOut(pages: List<Int>) = false

    override suspend fun countMarks() = text.lines().count { it.startsWith("mark") }

    private fun written(text: String) = if (engine.losesMarks) text.replace("mark", "lost") else text

    override suspend fun writeTail(tail: File): AppError? = null.also { tail.writeText(written(text.removePrefix(base))) }

    override suspend fun writeCopy(
        target: File,
        security: SecurityChange?,
        smaller: Boolean,
        onWritten: (Long) -> Unit,
    ): AppError? = null.also { target.writeText(written(text)) }

    override fun pageSize(index: Int) = PageSize(595f, 842f)

    override fun finder(page: Int) = error("not used")

    override suspend fun outline() = emptyList<OutlineItem>()

    override suspend fun links(page: Int) = emptyList<PageLink>()

    override fun renderer() = this

    override suspend fun render(
        page: Int,
        scale: Float,
        clip: IntRect,
        target: Bitmap,
        annots: Boolean,
        keep: Boolean,
    ): AppError? = null

    override fun trim(keep: IntRange) = Unit

    override fun close() = descriptor.close()
}
