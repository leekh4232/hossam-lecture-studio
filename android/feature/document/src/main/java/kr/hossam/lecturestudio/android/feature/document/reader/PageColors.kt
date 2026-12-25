package kr.hossam.lecturestudio.android.feature.document.reader

import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.toArgb
import kr.hossam.lecturestudio.android.core.model.ReadTheme
import kr.hossam.lecturestudio.android.engine.api.OpenDocument

/** 읽기 테마의 색. 그린 쪽 그림을 화면에 올릴 때 바꾸므로 다시 그리지 않음 */
internal class PageColors(
    theme: ReadTheme,
) {
    private val matrix = theme.colorMatrix()

    /** 그림이 오기 전의 종이 */
    val paper =
        when (theme) {
            ReadTheme.LIGHT -> Color.White
            ReadTheme.SEPIA -> Color(0xFFF4ECD8)
            ReadTheme.DARK -> Color(0xFF1F1F1F)
        }
    val filter = matrix?.let { ColorFilter.colorMatrix(ColorMatrix(it)) }

    val paperPaint = Paint().also { it.color = paper.toArgb() }
    val bitmapPaint =
        Paint(Paint.FILTER_BITMAP_FLAG).also { paint ->
            paint.colorFilter = matrix?.let { ColorMatrixColorFilter(it) }
        }
}

/** 쪽마다의 색을 주는 함수. 앱이 만든 노트와 플래너 쪽은 늘 원래 색 */
@Composable
internal fun rememberPageColors(
    theme: ReadTheme,
    document: OpenDocument,
): (Int) -> PageColors {
    // 뒤쪽이 노트인지는 쪽 크기와 함께 늦게 알게 됨
    val known by document.sizesKnown.collectAsState()
    return remember(theme, document, known) {
        val colors = ReadTheme.entries.associateWith(::PageColors);
        { page -> colors.getValue(theme.on(document, page)) }
    }
}

/** 문서에 고른 테마 가운데 [page]에 쓸 것 */
internal fun ReadTheme.on(
    document: OpenDocument,
    page: Int,
) = if (document.isNote(page)) ReadTheme.LIGHT else this

/** PC판의 색 바꿈과 같은 4×5 행렬. 밝게는 그대로라 null */
internal fun ReadTheme.colorMatrix(): FloatArray? =
    when (this) {
        ReadTheme.LIGHT -> null
        // 검정은 #4A3B28, 흰색은 #F4ECD8
        ReadTheme.SEPIA ->
            floatArrayOf(
                0.6667f,
                0f,
                0f,
                0f,
                74f,
                0f,
                0.6941f,
                0f,
                0f,
                59f,
                0f,
                0f,
                0.6902f,
                0f,
                40f,
                0f,
                0f,
                0f,
                1f,
                0f,
            )
        // CSS의 invert(.88) hue-rotate(180deg)를 한 행렬로 곱한 것. 밝기를 뒤집고 색상은 지킴
        ReadTheme.DARK ->
            floatArrayOf(
                0.43624f,
                -1.0868f,
                -0.10944f,
                0f,
                224.4f,
                -0.32376f,
                -0.3268f,
                -0.10944f,
                0f,
                224.4f,
                -0.32376f,
                -1.0868f,
                0.65056f,
                0f,
                224.4f,
                0f,
                0f,
                0f,
                1f,
                0f,
            )
    }
