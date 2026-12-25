package kr.hossam.lecturestudio.android.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily

/** 앱에 넣은 나눔고딕의 assets 안 자리. 글 상자에 쓰고 엔진도 같은 파일을 씀 */
const val KOREAN_FONT = "fonts/NanumGothic-Regular.ttf"

@Composable
fun koreanFontFamily(): FontFamily {
    val assets = LocalContext.current.assets
    return remember(assets) { FontFamily(Font(KOREAN_FONT, assets)) }
}
