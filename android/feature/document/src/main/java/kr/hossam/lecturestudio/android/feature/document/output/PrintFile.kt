package kr.hossam.lecturestudio.android.feature.document.output

import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.concurrent.thread

/** 다 만들어 둔 PDF [file]을 안드로이드 인쇄 화면에 넘김. 인쇄 화면이 닫히면 [file]을 지움. 용지에 맞추는 일은 인쇄 서비스가 함 */
internal class PrintFile(
    private val file: File,
    private val name: String,
    private val pages: Int,
) : PrintDocumentAdapter() {
    override fun onLayout(
        oldAttributes: PrintAttributes?,
        newAttributes: PrintAttributes,
        cancellationSignal: CancellationSignal,
        callback: LayoutResultCallback,
        extras: Bundle?,
    ) {
        if (cancellationSignal.isCanceled) return callback.onLayoutCancelled()
        val info =
            PrintDocumentInfo
                .Builder(name)
                .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                .setPageCount(pages)
                .build()
        callback.onLayoutFinished(info, oldAttributes != newAttributes)
    }

    override fun onWrite(
        pages: Array<out PageRange>,
        destination: ParcelFileDescriptor,
        cancellationSignal: CancellationSignal,
        callback: WriteResultCallback,
    ) {
        thread {
            try {
                file.inputStream().use { from ->
                    // 받은 설명자는 인쇄 틀이 닫음
                    val to = FileOutputStream(destination.fileDescriptor)
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (!cancellationSignal.isCanceled) {
                        val read = from.read(buffer)
                        if (read < 0) break
                        to.write(buffer, 0, read)
                    }
                }
                if (cancellationSignal.isCanceled) callback.onWriteCancelled() else callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
            } catch (_: IOException) {
                callback.onWriteFailed(null)
            }
        }
    }

    override fun onFinish() {
        file.delete()
    }
}
