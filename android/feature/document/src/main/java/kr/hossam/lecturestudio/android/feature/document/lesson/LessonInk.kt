package kr.hossam.lecturestudio.android.feature.document.lesson

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import kotlinx.coroutines.CoroutineScope
import kr.hossam.lecturestudio.android.core.data.settings.AppSettings
import kr.hossam.lecturestudio.android.core.model.InkMath
import kr.hossam.lecturestudio.android.core.model.InkStyle
import kr.hossam.lecturestudio.android.core.model.InkTool
import kr.hossam.lecturestudio.android.core.model.Pt
import kr.hossam.lecturestudio.android.engine.lesson.LessonPicture
import kr.hossam.lecturestudio.android.feature.document.ink.Handover
import kr.hossam.lecturestudio.android.feature.document.ink.LiveStroke
import kr.hossam.lecturestudio.android.feature.document.ink.LooseInk
import kr.hossam.lecturestudio.android.feature.document.ink.PenPress

/** 사람이 그은 선. 자리와 굵기는 영상의 px */
internal class LessonLine(
    val points: List<Pt>,
    val style: InkStyle,
)

/** 영상의 그림을 화면에 놓은 자리. [scale]은 영상 1px의 화면 px */
internal data class Placed(
    val scale: Float,
    val left: Float,
    val top: Float,
)

/** [room] 안에 [width]×[height]의 영상을 가장 크게 가운데에 놓은 자리 */
internal fun placeOf(
    room: Size,
    width: Int,
    height: Int,
): Placed {
    val scale = minOf(room.width / width, room.height / height)
    return Placed(scale, (room.width - width * scale) / 2, (room.height - height * scale) / 2)
}

/** 강의 화면에 사람이 긋는 판서. 그은 화면에 남고, 강의 파일과 영상에는 들어가지 않으며 닫으면 사라짐 */
@Stable
internal class LessonInk(
    settings: AppSettings,
    scope: CoroutineScope,
) : LooseInk(settings, scope) {
    /** 강의를 다 검사하면 넣음 */
    var picture: LessonPicture? = null

    /** 화면이 놓일 때 정함 */
    var placed = Placed(1f, 0f, 0f)
        private set

    private var lines by mutableStateOf<Map<Int, List<LessonLine>>>(emptyMap())
    private var before by mutableStateOf<List<Map<Int, List<LessonLine>>>>(emptyList())
    private var after by mutableStateOf<List<Map<Int, List<LessonLine>>>>(emptyList())

    // 지우개를 대기 전의 선
    private var erasedFrom: Map<Int, List<LessonLine>>? = null

    override val canUndo get() = before.isNotEmpty()
    override val canRedo get() = after.isNotEmpty()

    // 지워지는 펜의 자취는 강의의 시각과 얽혀 두지 않음
    override val hasFading get() = false
    override val pxPerPt get() = placed.scale * (picture?.pxPerPt ?: 1.0).toFloat()

    /** 강의의 [screen]번째 화면([LessonPicture.screen])에 그은 선 */
    fun linesOn(screen: Int): List<LessonLine> = lines[screen].orEmpty()

    /** 영상을 [room]에 놓고 그 자리를 기억함 */
    fun place(
        room: Size,
        width: Int,
        height: Int,
    ): Placed {
        placed = placeOf(room, width, height)
        return placed
    }

    private fun Offset.inVideo() = Pt((x - placed.left) / placed.scale, (y - placed.top) / placed.scale)

    override fun begin(
        tool: InkTool,
        at: Offset,
        press: PenPress,
        jitter: Float,
    ): LiveStroke? {
        val screen = picture?.screen ?: return null
        val stroke = LiveStroke(screen, tool, mutableListOf(at.inVideo()), jitter / placed.scale, tools, styleOf(tool))
        if (tool == InkTool.ERASER) {
            erasedFrom = lines
            erase(stroke)
        }
        return stroke
    }

    override fun extend(
        stroke: LiveStroke,
        at: Offset,
        press: PenPress,
    ) {
        stroke.points += at.inVideo()
        if (stroke.tool == InkTool.ERASER) erase(stroke)
    }

    /** 마지막으로 움직인 만큼 지움 */
    private fun erase(stroke: LiveStroke) {
        val reach = stroke.tools.eraserWidth / 2 * pxPerPt / placed.scale
        val path = stroke.points.takeLast(2)
        val left =
            linesOn(stroke.page).flatMap { line ->
                val half = line.style.width / 2
                val rest = InkMath.erase(listOf(line.points), path, reach, stroke.tools.erasePart) { half } ?: return@flatMap listOf(line)
                rest.map { LessonLine(it, line.style) }
            }
        lines += stroke.page to left
    }

    override fun end(stroke: LiveStroke): Handover? {
        val style = stroke.style
        if (style == null) {
            cancel()
            return null
        }
        val line = LessonLine(InkMath.smooth(stroke.points, stroke.gap), style.copy(width = style.width * pxPerPt / placed.scale))
        change(lines + (stroke.page to linesOn(stroke.page) + line))
        return { release -> release() }
    }

    override fun cancel() {
        val from = erasedFrom ?: return
        erasedFrom = null
        val now = lines
        if (from.values.sumOf { it.size } == now.values.sumOf { it.size } && from.all { (page, all) -> now[page] == all }) return
        lines = from
        change(now)
    }

    private fun change(next: Map<Int, List<LessonLine>>) {
        before += lines
        after = emptyList()
        lines = next
    }

    override fun undo() {
        val last = before.lastOrNull() ?: return
        before = before.dropLast(1)
        after += lines
        lines = last
    }

    override fun redo() {
        val next = after.lastOrNull() ?: return
        after = after.dropLast(1)
        before += lines
        lines = next
    }

    override fun clear() {
        if (lines.values.any { it.isNotEmpty() }) change(emptyMap())
    }

    /** 두 손가락으로 확대하지 않음. 영상의 크기 그대로 봄 */
    override fun transform(
        pan: Offset,
        zoom: Float,
        centroid: Offset,
    ) = Unit
}
