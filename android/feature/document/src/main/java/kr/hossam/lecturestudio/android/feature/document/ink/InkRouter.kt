package kr.hossam.lecturestudio.android.feature.document.ink

import android.view.MotionEvent
import kr.hossam.lecturestudio.android.core.model.InkTool

/**
 * 「메모·펜」 모드에서 화면에 닿은 것이 쓸 도구(ARCHITECTURE 「S펜과 손가락 나누기」 표). null이면 그리지 않고 쪽 판으로 흘려보냄.
 * [toolType]과 [buttons]는 [MotionEvent]의 값
 */
internal fun inkToolFor(
    toolType: Int,
    buttons: Int,
    picked: InkTool,
    fingerDraws: Boolean,
    sideButton: Boolean,
): InkTool? =
    when (toolType) {
        // S펜을 뒤집거나, [sideButton]이면 옆 단추를 누르고 있는 동안도 지우개
        MotionEvent.TOOL_TYPE_ERASER -> InkTool.ERASER
        MotionEvent.TOOL_TYPE_STYLUS ->
            if (sideButton && buttons and MotionEvent.BUTTON_STYLUS_PRIMARY != 0) InkTool.ERASER else picked.takeIf { it.drags }
        MotionEvent.TOOL_TYPE_FINGER -> picked.takeIf { fingerDraws && it.drags }
        else -> null
    }

/** 글 상자와 메모는 끌지 않고 누르기만 하므로 쪽 판이 받아 [InkSession.tap]으로 넘김 */
private val InkTool.drags get() = this != InkTool.TEXT && this != InkTool.NOTE
