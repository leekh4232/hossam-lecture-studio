package kr.hossam.lecturestudio.android.core.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import kr.hossam.lecturestudio.android.core.model.Look

/** 지금 화면 모양 */
val LocalLook = staticCompositionLocalOf { Look.LINE }

/** 필통 모양에만 있는 색. 다른 모양에서는 쓰지 않음 */
class CaseColors(
    /** 바탕의 물방울무늬 */
    val dot: Color,
    val tray: Color,
    val onTray: Color,
    /** 펜을 꽂는 주머니 */
    val pocket: Color,
    val stitch: Color,
    val tape: Color,
    val tape2: Color,
)

val LocalCaseColors = staticCompositionLocalOf { CaseLight }

/**
 * 시안(android.html)의 색 이름. Material 역할로는 [chrome]이 surface, [hover]가 surfaceContainerHighest, [canvas](문서 뒤 바탕)가 surfaceDim,
 * [on]이 고른 단추(secondaryContainer)임. [accent]는 글자로도 쓰는 강조색(primary)이라 [chrome]과 4.5:1을 넘게 고름.
 * [raised]는 메뉴와 창의 바탕
 */
private class Palette(
    val chrome: Long,
    val fg: Long,
    val dim: Long,
    val line: Long,
    val hover: Long,
    val on: Long,
    val onFg: Long,
    val canvas: Long,
    val rec: Long,
    val raised: Long,
    val accent: Long = on,
    val onAccent: Long = onFg,
)

private fun Palette.scheme(dark: Boolean): ColorScheme =
    (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = Color(accent),
        onPrimary = Color(onAccent),
        primaryContainer = Color(on),
        onPrimaryContainer = Color(onFg),
        secondary = Color(accent),
        onSecondary = Color(onAccent),
        secondaryContainer = Color(on),
        onSecondaryContainer = Color(onFg),
        tertiaryContainer = Color(hover),
        onTertiaryContainer = Color(fg),
        background = Color(chrome),
        onBackground = Color(fg),
        surface = Color(chrome),
        onSurface = Color(fg),
        onSurfaceVariant = Color(dim),
        surfaceContainerLowest = Color(chrome),
        surfaceContainerLow = Color(chrome),
        surfaceContainer = Color(raised),
        surfaceContainerHigh = Color(raised),
        surfaceContainerHighest = Color(hover),
        surfaceDim = Color(canvas),
        surfaceTint = Color(chrome),
        outline = Color(dim),
        outlineVariant = Color(line),
        error = Color(rec),
        scrim = Color(if (dark) 0x80000000 else 0x52000000),
    )

private val LineLight =
    Palette(
        chrome = 0xFFF4F6F9,
        fg = 0xFF1A1E26,
        dim = 0xFF596273,
        line = 0xFFCDD3DD,
        hover = 0xFFE3E8F0,
        on = 0xFF0B5CC7,
        onFg = 0xFFFFFFFF,
        canvas = 0xFFDCE1E9,
        rec = 0xFFC3161C,
        raised = 0xFFFFFFFF,
    ).scheme(dark = false)

private val LineDark =
    Palette(
        chrome = 0xFF20242C,
        fg = 0xFFEDF0F5,
        dim = 0xFFA5AEBD,
        line = 0xFF3B424F,
        hover = 0xFF303744,
        on = 0xFF3B86EC,
        onFg = 0xFFFFFFFF,
        canvas = 0xFF12151A,
        rec = 0xFFFF6B6B,
        raised = 0xFF2A2F39,
        accent = 0xFF8AB8F7,
        onAccent = 0xFF0B2A52,
    ).scheme(dark = true)

// 무대의 도구와 메뉴는 밝은 모드에서도 어둡고, 문서 뒤 바탕만 밝기를 따름
private fun stage(canvas: Long) =
    Palette(
        chrome = 0xFF26282C,
        fg = 0xFFF3F3F1,
        dim = 0xFFB2B4B8,
        line = 0xFF4A4D54,
        hover = 0xFF3B3E45,
        on = 0xFFF3F3F1,
        onFg = 0xFF1D1F23,
        canvas = canvas,
        rec = 0xFFFF7468,
        raised = 0xFF303338,
    ).scheme(dark = true)

private val StageLight = stage(0xFFD4D6D9)
private val StageDark = stage(0xFF101113)

private val CaseLightScheme =
    Palette(
        chrome = 0xFFFFFFFF,
        fg = 0xFF43375C,
        dim = 0xFF75698F,
        line = 0xFFE2DCF0,
        hover = 0xFFF3EEFB,
        on = 0xFFFFB3C9,
        onFg = 0xFF43253A,
        canvas = 0xFFE6E0F7,
        rec = 0xFFD6336C,
        raised = 0xFFFFFFFF,
        accent = 0xFFB03A68,
        onAccent = 0xFFFFFFFF,
    ).scheme(dark = false)

private val CaseDarkScheme =
    Palette(
        chrome = 0xFF2B2542,
        fg = 0xFFF4EFFC,
        dim = 0xFFBBB0D6,
        line = 0xFF463C66,
        hover = 0xFF3A3257,
        on = 0xFFFF9DBA,
        onFg = 0xFF3A1A2B,
        canvas = 0xFF1B172B,
        rec = 0xFFFF8FB0,
        raised = 0xFF352D50,
    ).scheme(dark = true)

private val CaseLight =
    CaseColors(
        dot = Color(0xFFD3C9EE),
        tray = Color(0xFFFFD873),
        onTray = Color(0xFF533C12),
        pocket = Color(0xFFF9C24A),
        stitch = Color(0xFFFFF6D8),
        tape = Color(0xB8FFB3C9),
        tape2 = Color(0xC78ED6C8),
    )

private val CaseDark =
    CaseColors(
        dot = Color(0xFF2E2747),
        tray = Color(0xFF6A4F9E),
        onTray = Color.White,
        pocket = Color(0xFF593F8C),
        stitch = Color(0xFFC9B3F2),
        tape = Color(0x80FF9DBA),
        tape2 = Color(0x8078C8BA),
    )

private val SquareShapes =
    Shapes(
        extraSmall = RoundedCornerShape(0.dp),
        small = RoundedCornerShape(0.dp),
        medium = RoundedCornerShape(0.dp),
        large = RoundedCornerShape(0.dp),
        extraLarge = RoundedCornerShape(10.dp),
    )

private val RoundShapes =
    Shapes(
        extraSmall = RoundedCornerShape(12.dp),
        small = RoundedCornerShape(12.dp),
        medium = RoundedCornerShape(14.dp),
        large = RoundedCornerShape(20.dp),
        extraLarge = RoundedCornerShape(26.dp),
    )

@Composable
fun HossamTheme(
    look: Look,
    content: @Composable () -> Unit,
) {
    val dark = isSystemInDarkTheme()
    val bars = remember { BarIcons() }
    BarIconColor(bars.onLight ?: (look != Look.STAGE && !dark))
    CompositionLocalProvider(
        LocalLook provides look,
        LocalCaseColors provides if (dark) CaseDark else CaseLight,
        LocalBarIcons provides bars,
    ) {
        MaterialTheme(
            colorScheme =
                when (look) {
                    Look.LINE -> if (dark) LineDark else LineLight
                    Look.STAGE -> if (dark) StageDark else StageLight
                    Look.CASE -> if (dark) CaseDarkScheme else CaseLightScheme
                },
            shapes = if (look == Look.CASE) RoundShapes else SquareShapes,
        ) {
            // 바탕색만 칠한 막대와 칸의 글과 아이콘도 모양의 글자색을 따름
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface, content)
        }
    }
}

/** 문서가 시스템 막대 밑까지 올라온 화면이 막대 아이콘의 색을 따로 정함 */
private class BarIcons {
    /** 화면이 바뀌는 동안에는 둘이 함께 있어, 나중에 온 것을 따름 */
    val wishes = mutableStateListOf<Wish>()

    /** 아이콘 뒤가 밝은지. 따로 정하지 않았으면 null */
    val onLight get() = wishes.lastOrNull()?.onLight

    class Wish(
        val onLight: Boolean,
    )
}

private val LocalBarIcons = staticCompositionLocalOf { BarIcons() }

/** 이것이 있는 동안 상태 표시줄 아이콘을 밝은([onLight]) 바탕이나 어두운 바탕에 맞춤 */
@Composable
fun BarIconsOver(onLight: Boolean) {
    val bars = LocalBarIcons.current
    DisposableEffect(bars, onLight) {
        val wish = BarIcons.Wish(onLight)
        bars.wishes += wish
        onDispose { bars.wishes -= wish }
    }
}

@Composable
private fun BarIconColor(onLight: Boolean) {
    val window = LocalActivity.current?.window ?: return
    val view = LocalView.current
    SideEffect {
        WindowCompat.getInsetsController(window, view).run {
            isAppearanceLightStatusBars = onLight
            isAppearanceLightNavigationBars = onLight
        }
    }
}
