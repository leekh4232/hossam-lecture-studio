package kr.hossam.lecturestudio.android.feature.document

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kr.hossam.lecturestudio.android.core.model.Look
import kr.hossam.lecturestudio.android.core.model.ReadTheme
import kr.hossam.lecturestudio.android.core.ui.BarIconsOver
import kr.hossam.lecturestudio.android.core.ui.LocalLook
import kr.hossam.lecturestudio.android.core.ui.Note
import kr.hossam.lecturestudio.android.core.ui.Pill
import kr.hossam.lecturestudio.android.core.ui.dots
import kr.hossam.lecturestudio.android.core.ui.label
import kr.hossam.lecturestudio.android.feature.document.look.CaseFloats
import kr.hossam.lecturestudio.android.feature.document.look.CaseTop
import kr.hossam.lecturestudio.android.feature.document.look.DocumentBars
import kr.hossam.lecturestudio.android.feature.document.look.Floats
import kr.hossam.lecturestudio.android.feature.document.look.LineBars
import kr.hossam.lecturestudio.android.feature.document.look.LineFloats
import kr.hossam.lecturestudio.android.feature.document.look.StageFloats
import kr.hossam.lecturestudio.android.feature.document.look.lingering

// 문서 종류와 상관없이 같은 화면 틀

/**
 * 문서 화면의 틀: 화면 모양의 위 막대, 알림 띠 [banners], 문서 [content]. 문서 위에 겹치는 도구는 문서가 [LookFloats]로 그림.
 * [bare]면 모양의 막대를 두지 않고 [topBar]만 둠(발표, 녹화, 쪽 정리). [behind]는 문서 뒤의 색이고 null이면 모양의 바탕.
 * 전체 페이지 모드([full])면 위 막대도 없이 시스템 상태 표시줄의 자리만 남김. 무대는 그 자리까지 문서가 씀
 */
@Composable
internal fun DocumentFrame(
    bars: DocumentBars,
    floats: Floats,
    full: Boolean,
    bare: Boolean,
    topBar: @Composable () -> Unit = {},
    hasBanner: Boolean,
    banners: @Composable () -> Unit,
    behind: Color? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    BackHandler(full, bars.onEndFull)
    val look = LocalLook.current
    val chrome = MaterialTheme.colorScheme.surface
    // 위 막대가 없는 무대에서는 띠나 문서가 상태 표시줄까지 올라감
    val stage = look == Look.STAGE && !bare
    SideEffect { floats.underStatusBar = stage && !hasBanner }
    val back =
        when {
            behind != null -> Modifier.background(behind)
            look == Look.CASE -> Modifier.dots()
            else -> Modifier.background(MaterialTheme.colorScheme.surfaceDim)
        }
    Column(Modifier.fillMaxSize().background(behind ?: chrome)) {
        when {
            bare -> topBar()
            look == Look.LINE -> LineBars(bars, floats, full)
            look == Look.STAGE -> Unit
            full -> Box(Modifier.fillMaxWidth().belowStatusBar())
            else -> CaseTop(bars)
        }
        if (hasBanner) Column(if (stage) Modifier.belowStatusBar() else Modifier) { banners() }
        Box(Modifier.weight(1f).fillMaxWidth().then(back)) {
            content()
            // 문서가 열리기 전에도 첫 화면으로 갈 수 있음
            if (bars.kit == null && !bare) LookFloats(bars, floats, full = false, finding = false)
            if (floats.underStatusBar) StatusBarBack(floats)
        }
    }
}

/** 상태 표시줄 아이콘의 색을 뒤의 밝기에 맞춤. 색은 하나뿐이라, 밝은 곳과 어두운 곳이 섞이면 뒤에 막대 색의 띠를 깖 */
@Composable
private fun StatusBarBack(floats: Floats) {
    val behind = floats.behindStatusBar ?: setOf(MaterialTheme.colorScheme.surfaceDim.isLight)
    val chrome = MaterialTheme.colorScheme.surface
    BarIconsOver(onLight = behind.singleOrNull() ?: chrome.isLight)
    if (behind.size > 1) Box(Modifier.fillMaxWidth().height(floats.topInset()).background(chrome))
}

/** [lights]는 상태 표시줄 밑에 보이는 문서의 밝기. 옆 칸이 열려 있으면([sideOpen]) 그 밝기도 더함 */
@Composable
internal fun BehindStatusBar(
    floats: Floats,
    lights: Set<Boolean>,
    sideOpen: Boolean,
) {
    val side = MaterialTheme.colorScheme.surfaceContainerLow.isLight
    SideEffect { floats.behindStatusBar = if (sideOpen) lights + side else lights }
    DisposableEffect(floats) { onDispose { floats.behindStatusBar = null } }
}

internal val Color.isLight get() = luminance() > 0.5f

/** 상태 표시줄과 화면 옆의 카메라 구멍을 비킴 */
@Composable
internal fun Modifier.belowStatusBar() =
    windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))

/** 문서 위에 겹치는 도구. 문서와 같은 자리를 덮게 [modifier]를 맞춤 */
@Composable
internal fun BoxScope.LookFloats(
    bars: DocumentBars,
    floats: Floats,
    full: Boolean,
    finding: Boolean,
    modifier: Modifier = Modifier,
) {
    val drawing = lingering(bars.kit?.drawing?.invoke() == true)
    // 위로 물러나는 필통이 위 막대를 덮지 않게 자름
    Box(
        Modifier
            .matchParentSize()
            .then(modifier)
            .then(floats.board())
            .clipToBounds(),
    ) {
        when (LocalLook.current) {
            Look.LINE -> LineFloats(bars, floats, full, drawing)
            Look.STAGE -> StageFloats(bars, floats, full, finding, drawing)
            Look.CASE -> CaseFloats(bars, floats, full, drawing)
        }
    }
}

/** 「더 보기」 맨 앞의 문서 이름과 [note] */
@Composable
internal fun MenuTitle(
    name: String,
    note: String? = null,
) = Column(Modifier.widthIn(max = 280.dp).padding(horizontal = 16.dp, vertical = 8.dp)) {
    Text(name, fontWeight = FontWeight.SemiBold)
    if (note != null) Note(note)
}

/** 「더 보기」의 읽기 테마 줄 */
@Composable
internal fun ThemeRow(
    selected: ReadTheme,
    onPick: (ReadTheme) -> Unit,
) {
    Row(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(6.dp)) {
        for (theme in ReadTheme.entries) {
            Pill(theme.label, selected == theme) { onPick(theme) }
        }
    }
}
