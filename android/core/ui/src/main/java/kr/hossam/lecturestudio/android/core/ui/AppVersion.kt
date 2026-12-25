package kr.hossam.lecturestudio.android.core.ui

import android.content.Context

val Context.appVersion: String
    get() = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()

/** GitHub에 보내는 앱 이름과 판. 적지 않으면 안드로이드가 기기 이름과 판을 실음 */
val Context.userAgent: String get() = "HossamLectureStudioAndroid/$appVersion"
