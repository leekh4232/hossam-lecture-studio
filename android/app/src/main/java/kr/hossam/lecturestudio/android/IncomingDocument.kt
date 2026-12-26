package kr.hossam.lecturestudio.android

import android.content.Intent

/**
 * 다른 앱의 「열기」(`ACTION_VIEW`의 data)와 「공유」(`ACTION_SEND`의 `EXTRA_STREAM`)에서 받은 문서 URI.
 * `content://`만 받음(ARCHITECTURE 「열기」). 그 밖의 인텐트와, 최근 앱에서 다시 켤 때 시스템이 되풀이해 주는 옛 인텐트는 null
 */
fun incomingDocument(
    action: String?,
    data: String?,
    stream: String?,
    flags: Int,
): String? {
    if (flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
    val uri =
        when (action) {
            Intent.ACTION_VIEW -> data
            Intent.ACTION_SEND -> stream
            else -> null
        }
    return uri?.takeIf { it.startsWith("content://") }
}
