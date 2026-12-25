package kr.hossam.lecturestudio.android.feature.document.look

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kr.hossam.lecturestudio.android.core.ui.KEY_SIZE

// 무대: 문서가 화면 전체를 쓰고, 도구는 위아래에 떠 있다가 그리는 동안 흐려짐

/** 문서 위에 겹치는 것. [finding]이면 위 칩 자리를 찾기 막대에 내줌 */
@Composable
internal fun BoxScope.StageFloats(
    bars: DocumentBars,
    floats: Floats,
    full: Boolean,
    finding: Boolean,
    drawing: Boolean,
) {
    val kit = bars.kit
    if (!finding) {
        val top = EDGE + floats.topInset()
        if (!full) {
            val left = Modifier.align(Alignment.TopStart).then(floats.takes(Spot.TOP_LEFT))
            FloatingKeys(left.padding(start = 10.dp, top = top).yields(drawing)) {
                HomeKey(bars)
                DocumentName(bars, Modifier.widthIn(max = NAME_MAX).padding(end = 12.dp), listsTabs = true)
            }
        }
        if (kit != null) {
            val right = Modifier.align(Alignment.TopEnd).then(floats.takes(Spot.TOP_RIGHT))
            FloatingKeys(right.padding(top = top, end = 10.dp).yields(drawing)) { if (full) FullKeys(bars) else ChipKeys(bars) }
        }
    }
    if (kit == null) return
    val film = bars.film
    ToolBoard(
        kit,
        floats,
        margin = EDGE,
        // 위 칩 아래에 붙음. 찾기 막대도 같은 자리에 옴
        top = floats.topInset() + EDGE + KEY_SIZE,
        bottom = bottomInset() + EDGE,
        // 작은 쪽 줄은 도구에 붙어 펴지고, 방식 띠는 조금 떨어져 뜸
        gap = if (film == null) 8.dp else 0.dp,
        modifier = Modifier.yields(drawing),
        strip = film ?: kit.strip,
    ) { ToolBar(kit, floats, lead = bars.filmKey ?: bars.pages) }
}

@Composable
private fun ChipKeys(bars: DocumentBars) {
    bars.host.record()
    FindKey(bars)
    bars.save?.invoke()
    bars.more?.invoke()
}

private val EDGE = 6.dp
private val NAME_MAX = 260.dp
