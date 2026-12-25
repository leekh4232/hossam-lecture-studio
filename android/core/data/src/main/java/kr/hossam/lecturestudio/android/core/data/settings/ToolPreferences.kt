package kr.hossam.lecturestudio.android.core.data.settings

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kr.hossam.lecturestudio.android.core.model.InkTool
import kr.hossam.lecturestudio.android.core.model.InkTools
import kr.hossam.lecturestudio.android.core.model.PenChoice
import kr.hossam.lecturestudio.android.core.model.PenKind
import kr.hossam.lecturestudio.android.core.model.ShapeKind

// 도구 막대에서 고른 것. 이름이 모두 TOOLS로 시작해 한꺼번에 지울 수 있음
private const val TOOLS = "tools."
private val TOOL = stringPreferencesKey("${TOOLS}current")
private val PEN_KIND = stringPreferencesKey("${TOOLS}pen.kind")
private val ERASER_WIDTH = floatPreferencesKey("${TOOLS}eraser.width")
private val MARKER_FREE = booleanPreferencesKey("${TOOLS}marker.free")
private val ERASE_PART = booleanPreferencesKey("${TOOLS}eraser.part")
private val TEXT_SIZE = floatPreferencesKey("${TOOLS}text.size")
private val TEXT_COLOR = intPreferencesKey("${TOOLS}text.color")
private val SHAPE = stringPreferencesKey("${TOOLS}shape.kind")
private val SHAPE_COLOR = intPreferencesKey("${TOOLS}shape.color")

private class ChoiceKeys(
    tool: String,
) {
    val color = intPreferencesKey("$TOOLS$tool.color")
    val width = floatPreferencesKey("$TOOLS$tool.width")
    val opacity = floatPreferencesKey("$TOOLS$tool.opacity")
}

// 볼펜의 이름이 pen이라 종류가 없던 때의 값을 그대로 이어 씀
private val PENS = PenKind.entries.associateWith { ChoiceKeys(it.key) }
private val MARKER = ChoiceKeys("marker")

internal fun Preferences.toTools(): InkTools {
    val presets = toPresets()
    // 처음 값도 사용자가 바꾼 색 목록과 굵기에 맞춤
    val first = InkTools().withPresets(presets)
    val pens = presets.penColors.indices
    return InkTools(
        tool = InkTool.entries.firstOrNull { it.name == this[TOOL] } ?: first.tool,
        penKind = PenKind.of(this[PEN_KIND]),
        pens = first.pens.mapValues { (kind, choice) -> choice(PENS.getValue(kind), presets.of(InkTool.PEN, kind).colors.indices, choice) },
        marker = choice(MARKER, presets.markerColors.indices, first.marker),
        eraserWidth = this[ERASER_WIDTH] ?: first.eraserWidth,
        markerFree = this[MARKER_FREE] ?: first.markerFree,
        erasePart = this[ERASE_PART] ?: first.erasePart,
        textSize = this[TEXT_SIZE] ?: first.textSize,
        textColor = this[TEXT_COLOR]?.takeIf { it in pens } ?: first.textColor,
        shape = ShapeKind.entries.firstOrNull { it.name == this[SHAPE] } ?: first.shape,
        shapeColor = this[SHAPE_COLOR]?.takeIf { it in pens } ?: first.shapeColor,
        presets = presets,
    )
}

private fun Preferences.choice(
    keys: ChoiceKeys,
    colors: IntRange,
    first: PenChoice,
) = PenChoice(
    color = this[keys.color]?.takeIf { it in colors } ?: first.color,
    width = this[keys.width] ?: first.width,
    opacity = this[keys.opacity] ?: first.opacity,
)

internal fun MutablePreferences.put(tools: InkTools) {
    this[TOOL] = tools.tool.name
    this[PEN_KIND] = tools.penKind.key
    for ((kind, choice) in tools.pens) put(PENS.getValue(kind), choice)
    put(MARKER, tools.marker)
    this[ERASER_WIDTH] = tools.eraserWidth
    this[MARKER_FREE] = tools.markerFree
    this[ERASE_PART] = tools.erasePart
    this[TEXT_SIZE] = tools.textSize
    this[TEXT_COLOR] = tools.textColor
    this[SHAPE] = tools.shape.name
    this[SHAPE_COLOR] = tools.shapeColor
}

private fun MutablePreferences.put(
    keys: ChoiceKeys,
    choice: PenChoice,
) {
    this[keys.color] = choice.color
    this[keys.width] = choice.width
    this[keys.opacity] = choice.opacity
}

internal fun MutablePreferences.forgetTools() {
    for (key in asMap().keys.filter { it.name.startsWith(TOOLS) }) remove(key)
}
