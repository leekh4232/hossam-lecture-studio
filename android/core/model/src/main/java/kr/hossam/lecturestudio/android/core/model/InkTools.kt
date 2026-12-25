package kr.hossam.lecturestudio.android.core.model

import kotlinx.serialization.Serializable

/** 도구 막대에서 고르는 도구. 이름은 설정에 남으므로 바꾸지 않음 */
enum class InkTool {
    PEN,
    MARKER,
    ERASER,

    /** 글 고르기(S10) */
    SELECT,
    TEXT,
    NOTE,
    SHAPE,
}

/** 선의 모양. [color]는 0xRRGGBB, [width]는 pt, [opacity]는 0~1. 볼펜이면 기록에 [pen]을 적지 않음 */
@Serializable
data class InkStyle(
    val color: Int,
    val width: Float,
    val opacity: Float,
    val pen: PenKind = PenKind.BALL,
)

/** 펜이나 형광펜에 고른 값. [color]는 [InkTools.presetsOf]의 색 목록 안 자리 */
data class PenChoice(
    val color: Int,
    val width: Float,
    val opacity: Float,
)

/** 도구 막대에서 고른 것. 앱 안에 저장해 다음 문서에서도 씀 */
data class InkTools(
    val tool: InkTool = InkTool.PEN,
    val penKind: PenKind = PenKind.BALL,
    /** 펜 종류마다 고른 값 */
    val pens: Map<PenKind, PenChoice> = PenKind.entries.associateWith { it.first },
    val marker: PenChoice = PenChoice(color = 0, width = 12f, opacity = 0.35f),
    val eraserWidth: Float = 12f,
    /** 형광펜 「자유롭게」. 거짓이면 「글자에 맞춰」 */
    val markerFree: Boolean = false,
    /** 지우개 「지나간 부분」. 거짓이면 「획 전체」 */
    val erasePart: Boolean = false,
    val textSize: Float = 12f,
    val textColor: Int = 1,
    val shape: ShapeKind = ShapeKind.SQUARE,
    val shapeColor: Int = 1,
    /** 설정에서 정한 색 목록과 굵기. 위의 색 자리는 이 목록 안에 있음 */
    val presets: ToolPresets = ToolPresets(),
) {
    /** 쥔 펜 종류에 고른 값 */
    val pen get() = pens.getValue(penKind)

    /** 도구의 프리셋. 펜은 쥔 종류의 것 */
    fun presetsOf(tool: InkTool) = presets.of(tool, penKind)

    /** 펜·형광펜에 고른 값. 다른 도구는 없음 */
    fun choice(tool: InkTool): PenChoice? =
        when (tool) {
            InkTool.PEN -> pen
            InkTool.MARKER -> marker
            else -> null
        }

    /** 고른 색의 [presetsOf] 목록 안 자리. 색이 없는 도구면 null */
    fun color(tool: InkTool): Int? =
        when (tool) {
            InkTool.TEXT -> textColor
            InkTool.SHAPE -> shapeColor
            else -> choice(tool)?.color
        }

    fun withColor(
        tool: InkTool,
        color: Int,
    ) = when (tool) {
        InkTool.TEXT -> copy(textColor = color)
        InkTool.SHAPE -> copy(shapeColor = color)
        else -> choice(tool)?.let { withChoice(tool, it.copy(color = color)) } ?: this
    }

    fun width(tool: InkTool): Float = choice(tool)?.width ?: eraserWidth

    /** 펜·형광펜으로 그릴 선의 모양 */
    fun style(tool: InkTool): InkStyle? =
        choice(tool)?.let {
            InkStyle(presetsOf(tool).colors[it.color], it.width, it.opacity, if (tool == InkTool.PEN) penKind else PenKind.BALL)
        }

    /** 도형의 선 모양 */
    val shapeStyle get() = InkStyle(presets.penColors[shapeColor], InkPresets.SHAPE_WIDTH, opacity = 1f)

    /** 펜·형광펜의 값을 [choice]로 바꿈 */
    fun withChoice(
        tool: InkTool,
        choice: PenChoice,
    ) = if (tool == InkTool.PEN) copy(pens = pens + (penKind to choice)) else copy(marker = choice)

    fun withWidth(
        tool: InkTool,
        width: Float,
    ) = choice(tool)?.let { withChoice(tool, it.copy(width = width)) } ?: copy(eraserWidth = width)

    /** 색 목록과 굵기를 [next]로 바꿈. 고른 색은 새 목록에서 찾고, 없어진 색이나 바뀐 굵기는 같은 자리의 것으로 바꿈 */
    fun withPresets(next: ToolPresets): InkTools {
        val penColor = { at: Int -> moved(at, presets.penColors, next.penColors) }
        return copy(
            pens = pens.mapValues { (kind, choice) -> moved(choice, presets.of(InkTool.PEN, kind), next.of(InkTool.PEN, kind)) },
            marker = moved(marker, presets.of(InkTool.MARKER), next.of(InkTool.MARKER)),
            eraserWidth = moved(eraserWidth, presets.eraserWidths, next.eraserWidths),
            textColor = penColor(textColor),
            shapeColor = penColor(shapeColor),
            presets = next,
        )
    }

    private fun moved(
        choice: PenChoice,
        from: InkPresets,
        to: InkPresets,
    ) = PenChoice(moved(choice.color, from.colors, to.colors), moved(choice.width, from.widths, to.widths), choice.opacity)

    private fun moved(
        at: Int,
        from: List<Int>,
        to: List<Int>,
    ) = to.indexOf(from[at]).takeIf { it >= 0 } ?: at.coerceAtMost(to.lastIndex)

    private fun moved(
        width: Float,
        from: List<Float>,
        to: List<Float>,
    ) = if (width in to) width else to.getOrNull(from.indexOf(width)) ?: width
}

/** 설정에서 바꾸는 색 목록과 굵기. 글 상자와 도형은 펜의 색을 씀. 굵기는 도구마다 네 개이고 가는 것부터 */
data class ToolPresets(
    val penColors: List<Int> = listOf(0x1D1D1F, 0x0A84FF, 0xFF6B6B, 0x34C759, 0xFFD60A),
    val markerColors: List<Int> = listOf(0x33CCFF, 0xFF5C8A, 0x66EE55, 0xFFF200),
    val penWidths: List<Float> = listOf(1f, 2f, 4f, 6f),
    val markerWidths: List<Float> = listOf(8f, 12f, 16f, 20f),
    val eraserWidths: List<Float> = listOf(8f, 12f, 20f, 32f),
    /** 지워지는 펜(발표 모드). 멀리서도 보이게 펜보다 굵음 */
    val fadingWidths: List<Float> = listOf(2f, 3f, 5f, 8f),
) {
    /** 지워지는 펜은 펜의 색을 씀 */
    val fading get() = InkPresets(penColors, fadingWidths)

    /** [pen]은 도구가 펜일 때만 봄 */
    fun of(
        tool: InkTool,
        pen: PenKind = PenKind.BALL,
    ): InkPresets =
        when (tool) {
            InkTool.PEN -> InkPresets(listOfNotNull(pen.color) + penColors, pen.widths ?: penWidths, pen.opacities)
            InkTool.MARKER -> InkPresets(markerColors, markerWidths, InkPresets.MARKER_OPACITIES)
            InkTool.ERASER -> InkPresets(widths = eraserWidths)
            InkTool.TEXT, InkTool.SHAPE -> InkPresets(penColors)
            InkTool.SELECT, InkTool.NOTE -> InkPresets()
        }

    companion object {
        /** 색 목록 하나에 두는 색의 최대 수. 색을 고르는 숫자 키 1~0의 수와 같음 */
        const val MAX_COLORS = 10
    }
}

/** 도구 하나의 프리셋(ARCHITECTURE 「Document: 메모·펜」 표) */
data class InkPresets(
    val colors: List<Int> = emptyList(),
    val widths: List<Float> = emptyList(),
    val opacities: List<Float> = emptyList(),
) {
    companion object {
        internal val PEN_OPACITIES = listOf(0.25f, 0.5f, 0.75f, 1f)
        internal val MARKER_OPACITIES = listOf(0.2f, 0.35f, 0.5f, 0.75f)

        /** 도형의 선 굵기 */
        const val SHAPE_WIDTH = 2f

        /** 글 상자 글자 크기 15가지(원본과 같음) */
        val TEXT_SIZES = listOf(8f, 9f, 10f, 11f, 12f, 14f, 16f, 18f, 20f, 24f, 28f, 32f, 36f, 48f, 72f)

        /** 강조·밑줄·취소선의 처음 색. 원본처럼 강조는 형광펜 노랑, 줄은 펜 빨강 */
        const val HIGHLIGHT_COLOR = 0xFFF200
        const val LINE_COLOR = 0xFF6B6B
    }
}
