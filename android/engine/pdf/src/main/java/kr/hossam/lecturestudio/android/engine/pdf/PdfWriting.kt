package kr.hossam.lecturestudio.android.engine.pdf

import com.artifex.mupdf.fitz.Document
import com.artifex.mupdf.fitz.PDFDocument
import kr.hossam.lecturestudio.android.core.model.copyTo
import kr.hossam.lecturestudio.android.engine.api.SecurityChange
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

// 이 파일의 함수는 모두 엔진 스레드에서만 부름

/** 암호로 연 [source]로 [block]을 함 */
internal fun withPdf(
    source: File,
    password: String?,
    block: (PDFDocument) -> Unit,
) {
    val document = Document.openDocument(source.path) as PDFDocument
    try {
        if (!document.unlock(password)) throw IOException("wrong password")
        block(document)
    } finally {
        document.destroy()
    }
}

/**
 * 깨진 곳이 있으면 지금 고치게 함. MuPDF는 객체를 처음 쓸 때 읽고, 적힌 자리에 없으면 파일을 훑어 문서를 다시 만들면서
 * 그때까지의 변경을 말없이 버림. 문서마다 많아야 한 번이므로 고치기 전에 모두 읽어 둠
 */
internal fun PDFDocument.repairNow() {
    val count = countObjects()
    var number = 1
    while (number < count && !wasRepaired()) {
        val read = newIndirect(number++, 0)
        read.isDictionary
        read.destroy()
    }
}

/** 쪽마다 붙은 주석과 양식 칸을 모두 더한 수. 저장한 파일에 빠진 것이 없는지 견줌 */
internal fun PDFDocument.countMarks(): Int = (0 until countPages()).sumOf { page -> findPage(page).get("Annots").count { it.isDictionary } }

/** [base] 뒤에 덧붙일 바이트만 [tail]에 씀 */
internal fun PDFDocument.saveTail(
    base: FdSeekableStream,
    tail: File,
) = RandomAccessFile(tail, "rw").use { file ->
    file.setLength(0)
    save(SaveStream(base.channel, base.size, file.channel, backStart = 0), "incremental")
    file.channel.force(true)
}

/**
 * 바뀐 것만 덧붙여 저장할 수 있는지. 쪽을 바꿨거나 글이나 판서를 지웠으면 그 내용이 파일에 남지 않게 전체를 새로 씀.
 * 저장한 적이 없는 것을 지웠어도 그럼. MuPDF는 쪽에서 뺀 주석의 객체도 덧붙임
 */
internal fun PDFDocument.canAppend() = canBeSavedIncrementally() && !hasPageSteps() && !hasCutSteps()

/** 증분 저장할 수 있고 암호를 바꾸거나 줄이지([smaller]) 않으면 [base] 사본 뒤에 바뀐 것을 덧붙이고, 아니면 전체를 새로 씀. [beforeWrite]는 쓸 때마다 지금까지 쓴 바이트 수로 부르고, 던지면 멈춤 */
internal fun PDFDocument.saveCopy(
    base: FdSeekableStream,
    target: File,
    security: SecurityChange?,
    smaller: Boolean,
    beforeWrite: (Long) -> Unit,
) = RandomAccessFile(target, "rw").use { file ->
    file.setLength(0)
    val onWrite = { beforeWrite(file.channel.size()) }
    if (security == null && !smaller && canAppend()) {
        base.channel.copyTo(file.channel, base.size, onWrite)
        save(SaveStream(base.channel, base.size, file.channel, base.size, onWrite), "incremental")
    } else {
        if (hasPageSteps()) dropDeadDests()
        val options = (if (smaller) SMALLER else "garbage") + saveOption(security)
        save(SaveStream(base.channel, keep = 0, file.channel, backStart = 0, onWrite), options)
    }
    file.channel.force(true)
}

/** [source]의 주석을 쪽 내용에 그려 넣어 [target]에 씀. 양식은 그대로 둠 */
internal fun flattenPdf(
    source: File,
    password: String?,
    target: File,
) = withPdf(source, password) {
    it.bake(true, false)
    it.save(target.path, "garbage")
}

/** [source]에서 [pages]만 남겨 [target]에 씀. 주석도 쪽과 함께 남고, 빠진 쪽으로 가는 목차와 링크는 MuPDF가 지움 */
internal fun extractPdf(
    source: File,
    password: String?,
    pages: List<Int>,
    target: File,
) = withPdf(source, password) {
    it.rearrangePages(pages.toIntArray())
    it.save(target.path, "garbage")
}

/** 화질을 바꾸지 않고 가장 작게 쓰는 옵션(원본 `SMALLER`) */
private const val SMALLER = "garbage=4,compress,compression-effort=100,objstms"
