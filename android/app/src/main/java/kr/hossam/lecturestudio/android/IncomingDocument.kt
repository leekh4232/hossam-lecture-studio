package kr.hossam.lecturestudio.android

import android.content.Intent

/**
 * 다른 앱의 「열기」(`ACTION_VIEW`의 data)와 「공유」(`ACTION_SEND`의 `EXTRA_STREAM`)에서 받은 문서 URI.
 * `content://`만 받음(ARCHITECTURE 「열기」). 그 밖의 인텐트는 null
 */
fun incomingDocument(
    action: String?,
    data: String?,
    stream: String?,
): String? {
    val uri =
        when (action) {
            Intent.ACTION_VIEW -> data
            Intent.ACTION_SEND -> stream
            else -> null
        }
    return uri?.takeIf { it.startsWith("content://") }
}
