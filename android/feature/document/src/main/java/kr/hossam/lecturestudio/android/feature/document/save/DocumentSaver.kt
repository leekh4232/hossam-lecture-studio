package kr.hossam.lecturestudio.android.feature.document.save

import android.net.Uri
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kr.hossam.lecturestudio.android.core.data.files.DocumentFiles
import kr.hossam.lecturestudio.android.core.data.files.OpenedFile
import kr.hossam.lecturestudio.android.core.data.files.Written
import kr.hossam.lecturestudio.android.core.data.save.PendingSaves
import kr.hossam.lecturestudio.android.core.data.save.Recovered
import kr.hossam.lecturestudio.android.core.data.save.Replaced
import kr.hossam.lecturestudio.android.core.model.AppError
import kr.hossam.lecturestudio.android.core.model.Outcome
import kr.hossam.lecturestudio.android.engine.api.Access
import kr.hossam.lecturestudio.android.engine.api.DocumentEngine
import kr.hossam.lecturestudio.android.engine.api.EditableDocument
import kr.hossam.lecturestudio.android.engine.api.OpenDocument
import kr.hossam.lecturestudio.android.engine.api.OpenResult
import kr.hossam.lecturestudio.android.engine.api.OpenSource
import kr.hossam.lecturestudio.android.engine.api.Permission
import kr.hossam.lecturestudio.android.engine.api.SecurityChange
import kr.hossam.lecturestudio.android.engine.api.passwordAfter
import java.io.File
import java.io.FileNotFoundException

/** S21의 세 단계 */
enum class SaveStep { Writing, Checking, Replacing }

enum class SaveResult {
    Saved,

    /** 원래 파일의 내용은 저장 전 그대로 */
    Failed,

    /** 원래 파일을 바꾸다 실패함. 저장할 내용은 앱 안에 남아 있고 다음에 열 때 다시 바꿈 */
    ReplaceFailed,
}

/**
 * 저장하는 차례(ARCHITECTURE 「저장 길」). 앱 안 임시 파일에 다 쓴 뒤에만 원래 파일을 건드림.
 * 어느 함수든 부른 뒤에는 문서를 다시 열어야 함([EditableDocument])
 */
class DocumentSaver(
    private val files: DocumentFiles,
    private val pending: PendingSaves,
    private val engine: DocumentEngine,
) {
    /** 끝나지 않은 저장이 있으면 이어서 끝냄. 파일을 열기 전에 부름. [lastKept]는 [PendingSaves.recover] */
    suspend fun recover(
        uri: Uri,
        lastKept: suspend (String?) -> Long?,
    ): Recovered = pending.recover(uri, lastKept)

    /** 끝나지 않은 저장에 든 변경을 사용자가 버림 */
    suspend fun forget(uri: Uri) = pending.forget(uri)

    /**
     * 같은 파일에 저장. 바뀐 것만 덧붙일 수 있으면 [onStep]을 부르지 않음. [onStep]은 단계와 그 단계에서 쓴 바이트 수를 받음.
     * 전체를 바꿀 때는 원래 파일을 건드리기 직전에 [beforeReplace]를 부르고, 부르는 쪽은 여기서 문서를 닫음.
     * [security]대로 암호를 바꾸면 늘 전체를 바꾸고, 그 전에 새 암호로 열리는지 확인함
     */
    suspend fun save(
        document: EditableDocument,
        opened: OpenedFile,
        password: String?,
        security: SecurityChange?,
        onStep: (SaveStep, Long) -> Unit,
        beforeReplace: suspend () -> Unit,
    ): SaveResult {
        pending.clean()
        val content = pending.newFile()
        val whole = Whole.of(document) ?: return SaveResult.Failed
        if (security == null && document.canAppend()) {
            val keep = opened.descriptor.statSize
            if (document.writeTail(content) != null) return SaveResult.Failed
            return commit(opened.uri, keep, content) { opensWhole(opened.uri, password, whole) }
        }
        if (writeCopy(document, content, security, onStep) != null) return SaveResult.Failed
        onStep(SaveStep.Checking, 0)
        if (!opensWhole(content, password, whole, security)) return SaveResult.Failed
        onStep(SaveStep.Replacing, 0)
        beforeReplace()
        return commit(opened.uri, keep = 0, content) { true }
    }

    private suspend fun writeCopy(
        document: EditableDocument,
        target: File,
        security: SecurityChange?,
        onStep: (SaveStep, Long) -> Unit,
        smaller: Boolean = false,
    ): AppError? {
        onStep(SaveStep.Writing, 0)
        return document.writeCopy(target, security, smaller) { onStep(SaveStep.Writing, it) }
    }

    private suspend fun commit(
        uri: Uri,
        keep: Long,
        content: File,
        verify: suspend () -> Boolean,
    ): SaveResult =
        when (pending.commit(uri, keep, content, verify)) {
            Replaced.Done -> SaveResult.Saved
            Replaced.Kept -> SaveResult.Failed
            Replaced.Broken -> SaveResult.ReplaceFailed
        }

    /** 새 파일 [target]에 저장하고 [security]대로 암호를 바꿈. [flatten]이면 메모와 판서를 쪽에 굳힘. 실패하거나 취소하면 새로 만든 [target]을 지움 */
    suspend fun saveAs(
        document: EditableDocument,
        target: Uri,
        password: String?,
        security: SecurityChange?,
        flatten: Boolean,
        onStep: (SaveStep, Long) -> Unit,
    ): Boolean {
        val bake: Finish = { copy, made -> engine.flatten(copy, security.passwordAfter(password), made) }
        return saveNew(document, target, password, document.pageCount, onStep, security, bake.takeIf { flatten })
    }

    /** [pages]만 새 파일 [target]에 저장. 실패하거나 취소하면 새로 만든 [target]을 지움 */
    suspend fun extract(
        document: EditableDocument,
        pages: List<Int>,
        target: Uri,
        password: String?,
        onStep: (SaveStep, Long) -> Unit,
    ): Boolean =
        saveNew(document, target, password, pages.size, onStep, security = null) { copy, made ->
            engine.extract(copy, password, pages, made)
        }

    /** [pages]를 인쇄할 PDF를 앱 안 파일 [target]에 씀. 실패하거나 취소하면 [target]을 지움 */
    suspend fun print(
        document: EditableDocument,
        pages: List<Int>,
        marks: Boolean,
        target: File,
        password: String?,
        onStep: (SaveStep, Long) -> Unit,
    ): Boolean =
        makeFile(target) {
            pending.clean()
            val copy = pending.newFile()
            try {
                writeCopy(document, copy, security = null, onStep) == null &&
                    engine.print(copy, password, pages, marks, target) == null
            } finally {
                toTheEnd { copy.delete() }
            }
        }

    /** 화질을 지키며 줄인 PDF를 앱 안 파일 [target]에 쓰고 제대로 열리는지 확인함. 실패하거나 취소하면 [target]을 지움 */
    suspend fun compress(
        document: EditableDocument,
        target: File,
        password: String?,
        onStep: (SaveStep, Long) -> Unit,
    ): Boolean =
        makeFile(target) {
            val whole = Whole.of(document) ?: return@makeFile false
            if (writeCopy(document, target, security = null, onStep, smaller = true) != null) return@makeFile false
            onStep(SaveStep.Checking, 0)
            opensWhole(target, password, whole, security = null)
        }

    private suspend fun makeFile(
        target: File,
        make: suspend () -> Boolean,
    ): Boolean {
        var made = false
        try {
            made = make()
            return made
        } finally {
            if (!made) toTheEnd { target.delete() }
        }
    }

    /** [compress]로 만든 파일을 새 파일 [target]에 씀. 실패하면 새로 만든 [target]을 지움 */
    suspend fun saveMade(
        made: File,
        target: Uri,
    ): Boolean =
        makeNew(target) {
            toTheEnd { files.write(target, keep = 0, made) == Written.Done }
        }

    /** 저장 창에서 만들었지만 쓰지 않을 [target]을 지움. 이미 있던 파일을 골랐으면 그대로 둠 */
    suspend fun discard(target: Uri) {
        makeNew(target) { false }
    }

    /** 저장 창에서 고른 [target]에 [make]로 씀. 실패하거나 취소하면 쓰기 전에 비어 있던 [target]만 지움. 저장 창은 이미 있는 파일도 고를 수 있음 */
    private suspend fun makeNew(
        target: Uri,
        make: suspend () -> Boolean,
    ): Boolean {
        val isNew = toTheEnd { files.isEmpty(target) }
        var made = false
        try {
            made = make()
            return made
        } finally {
            if (!made && isNew) toTheEnd { files.delete(target) }
        }
    }

    /** 문서 사본을 [finish]로 고쳐 [target]에 씀. [finish]가 없으면 사본 그대로 씀. [pages]는 다 쓴 파일의 쪽 수 */
    private suspend fun saveNew(
        document: EditableDocument,
        target: Uri,
        password: String?,
        pages: Int,
        onStep: (SaveStep, Long) -> Unit,
        security: SecurityChange?,
        finish: Finish?,
    ): Boolean =
        makeNew(target) {
            pending.clean()
            val copy = pending.newFile()
            val made = pending.newFile()
            val content = if (finish == null) copy else made
            val whole = Whole.of(document) ?: return@makeNew false
            try {
                if (writeCopy(document, copy, security, onStep) != null) return@makeNew false
                onStep(SaveStep.Checking, 0)
                if (!opensWhole(copy, password, whole, security)) return@makeNew false
                if (finish != null) {
                    // 굳히거나 쪽을 골라내면 판서 수가 달라지므로 쪽 수만 봄
                    if (finish(copy, made) != null || !opensWhole(made, password, Whole(pages), security)) return@makeNew false
                }
                onStep(SaveStep.Replacing, 0)
                toTheEnd { files.write(target, keep = 0, content) == Written.Done }
            } finally {
                toTheEnd {
                    copy.delete()
                    made.delete()
                }
            }
        }

    /** [SaveResult.ReplaceFailed] 뒤에 앱 안에 남은 내용을 새 파일에 씀. [origin]은 원래 파일을 열어 둔 설명자. 실패하면 새로 만든 [target]을 지움 */
    suspend fun rescue(
        uri: Uri,
        origin: ParcelFileDescriptor,
        target: Uri,
    ): Boolean = makeNew(target) { pending.rescue(uri, origin, target) }

    private suspend fun opensWhole(
        uri: Uri,
        password: String?,
        whole: Whole,
    ): Boolean =
        when (val outcome = files.open(uri)) {
            is Outcome.Ok -> outcome.value.use { opensWhole(it.descriptor, password, whole) }
            is Outcome.Failed -> false
        }

    private suspend fun opensWhole(
        file: File,
        password: String?,
        whole: Whole,
        security: SecurityChange?,
    ): Boolean =
        try {
            withContext(Dispatchers.IO) { ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY) }
                .use { opensWhole(it, security.passwordAfter(password), whole) && isLockedAs(it, security) }
        } catch (_: FileNotFoundException) {
            false
        }

    /** 고치지 않고 열리고 [whole]이 다 들어 있는지 */
    private suspend fun opensWhole(
        descriptor: ParcelFileDescriptor,
        password: String?,
        whole: Whole,
    ): Boolean {
        val result = engine.open(OpenSource(descriptor), password) {}
        return result is OpenResult.Opened && result.document.use { !it.repaired && whole.isIn(it) }
    }

    /** 새 암호가 정한 대로 걸렸거나 풀렸는지. 잘못 걸린 파일로 원래 파일을 바꾸면 다시 열 수 없음 */
    private suspend fun isLockedAs(
        descriptor: ParcelFileDescriptor,
        security: SecurityChange?,
    ): Boolean {
        suspend fun accessWith(password: String?): Access? {
            val result = engine.open(OpenSource(descriptor), password) {}
            return (result as? OpenResult.Opened)?.document?.use { it.access }
        }
        return when (security) {
            null -> true
            SecurityChange.Remove -> accessWith(null)?.encrypted == false
            is SecurityChange.Lock -> {
                val reader = accessWith(security.user.ifEmpty { null })
                accessWith(security.owner)?.owner == true &&
                    reader == Access(encrypted = true, owner = false, Permission.entries.toSet() - security.allow) &&
                    (security.user.isEmpty() || accessWith(null) == null)
            }
        }
    }
}

/**
 * 취소되어도 [block]을 끝내고 결과를 돌려줌. `withContext(NonCancellable + Dispatchers.IO)`는 디스패처가 바뀌므로,
 * 그 사이에 취소되면 다 한 일의 결과 대신 취소 예외를 던져 다 쓴 파일을 지우게 됨
 */
private suspend fun <T> toTheEnd(block: suspend () -> T): T = withContext(NonCancellable) { withContext(Dispatchers.IO) { block() } }

/** 저장한 파일에 들어 있어야 할 것. [marks]가 null이면 쪽 수만 봄 */
private class Whole(
    val pages: Int,
    val marks: Int? = null,
) {
    suspend fun isIn(document: OpenDocument) =
        document.pageCount == pages && (marks == null || (document as EditableDocument).countMarks() == marks)

    companion object {
        /** 지금 문서에 있는 것. 셀 수 없으면 null */
        suspend fun of(document: EditableDocument): Whole? = document.countMarks()?.let { Whole(document.pageCount, it) }
    }
}

/** 앞 파일을 고쳐 뒤 파일에 씀 */
private typealias Finish = suspend (File, File) -> AppError?
