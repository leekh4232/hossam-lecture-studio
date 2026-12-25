package kr.hossam.lecturestudio.android.core.data.files

import android.net.Uri
import android.os.ParcelFileDescriptor

/** [DocumentFiles.open]이 연 파일. 엔진은 [descriptor]를 받아 씀. 다 쓰면 닫음 */
class OpenedFile(
    val uri: Uri,
    val descriptor: ParcelFileDescriptor,
    /** `rw`로 열렸고 문서 제공자가 쓰기를 받는다고 알린 파일 */
    val writable: Boolean,
    val displayName: String,
    val size: Long,
    /** 문서 제공자가 알려 주지 않으면 null */
    val lastModified: Long?,
) : AutoCloseable {
    override fun close() = descriptor.close()
}
