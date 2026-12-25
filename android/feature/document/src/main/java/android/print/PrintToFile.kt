package android.print

import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * 인쇄 화면을 띄우지 않고 [target]에 PDF로 씀. 다 썼으면 참. 메인 스레드에서 부름.
 * 결과를 받는 두 클래스의 생성자가 이 패키지 안에서만 보여 파일을 여기에 둠
 */
internal suspend fun PrintDocumentAdapter.printTo(
    target: ParcelFileDescriptor,
    attributes: PrintAttributes,
): Boolean =
    suspendCancellableCoroutine { waiting ->
        val cancel = CancellationSignal()
        waiting.invokeOnCancellation { cancel.cancel() }
        val done = { written: Boolean -> if (waiting.isActive) waiting.resume(written) }
        val written =
            object : PrintDocumentAdapter.WriteResultCallback() {
                override fun onWriteFinished(pages: Array<out PageRange>?) = done(true)

                override fun onWriteFailed(error: CharSequence?) = done(false)

                override fun onWriteCancelled() = done(false)
            }
        val laidOut =
            object : PrintDocumentAdapter.LayoutResultCallback() {
                override fun onLayoutFinished(
                    info: PrintDocumentInfo?,
                    changed: Boolean,
                ) = onWrite(arrayOf(PageRange.ALL_PAGES), target, cancel, written)

                override fun onLayoutFailed(error: CharSequence?) = done(false)

                override fun onLayoutCancelled() = done(false)
            }
        onLayout(attributes, attributes, cancel, laidOut, Bundle())
    }
