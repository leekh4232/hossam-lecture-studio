package kr.hossam.lecturestudio.android.feature.document.ink

import kr.hossam.lecturestudio.android.core.model.InkStyle
import kr.hossam.lecturestudio.android.core.model.PenChoice
import kr.hossam.lecturestudio.android.core.model.ToolPresets

/**
 * 발표 모드(S30)의 판서. [markupBefore]는 끝낸 뒤 돌아갈 모드, [fading]은 지워지는 펜을 쥐고 있는지, [pen]은 그 펜에 고른 값.
 * [forRecord]면 녹화가 켠 것이라 녹화와 함께 끝남
 */
internal data class Presenting(
    val markupBefore: Boolean,
    val pen: PenChoice,
    val fading: Boolean = true,
    val forRecord: Boolean = false,
)

/** 처음 쥐는 지워지는 펜 */
internal fun firstFadingPen(presets: ToolPresets) =
    PenChoice(FADING_COLOR.coerceAtMost(presets.penColors.lastIndex), presets.fadingWidths[FADING_WIDTH], opacity = 1f)

/** 지워지는 펜은 펜의 색 목록을 씀 */
internal fun PenChoice.fadingStyle(presets: ToolPresets) = InkStyle(presets.penColors[color], width, opacity)

// 목록 안 자리. 처음 목록에서는 빨강과 3pt
private const val FADING_COLOR = 2
private const val FADING_WIDTH = 1
