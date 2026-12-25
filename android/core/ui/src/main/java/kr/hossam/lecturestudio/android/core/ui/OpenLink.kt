package kr.hossam.lecturestudio.android.core.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri

/** 웹이나 메일 링크를 다른 앱으로 엶. 웹 주소를 받겠다고 밝힌 화면에만 보냄. 열 앱이 없으면 거짓 */
fun Context.openLink(uri: String): Boolean =
    try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addCategory(Intent.CATEGORY_BROWSABLE))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
