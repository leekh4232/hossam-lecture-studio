package kr.hossam.lecturestudio.android.core.data

/** 앱 안에 보관한 것의 수와 차지하는 크기(설정 「북마크와 보관 자료」) */
data class Kept(
    val count: Int,
    val bytes: Long,
)
