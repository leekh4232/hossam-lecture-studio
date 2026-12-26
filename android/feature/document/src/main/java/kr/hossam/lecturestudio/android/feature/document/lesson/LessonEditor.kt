package kr.hossam.lecturestudio.android.feature.document.lesson

import androidx.annotation.StringRes
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kr.hossam.lecturestudio.android.core.model.lesson.Box
import kr.hossam.lecturestudio.android.core.model.lesson.LessonDraft
import kr.hossam.lecturestudio.android.core.model.lesson.LessonMark
import kr.hossam.lecturestudio.android.core.model.lesson.PlaceFinder
import kr.hossam.lecturestudio.android.core.model.lesson.Shape
import kr.hossam.lecturestudio.android.core.model.lesson.Spot
import kr.hossam.lecturestudio.android.core.model.lesson.TimedScene
import kr.hossam.lecturestudio.android.core.model.lesson.decimalOf
import kr.hossam.lecturestudio.android.core.model.lesson.movedInk
import kr.hossam.lecturestudio.android.core.model.lesson.msOf
import kr.hossam.lecturestudio.android.core.model.lesson.said
import kr.hossam.lecturestudio.android.core.model.lesson.targetAt
import kr.hossam.lecturestudio.android.core.model.lesson.textTargetAt
import kr.hossam.lecturestudio.android.core.model.lesson.timed
import kr.hossam.lecturestudio.android.core.model.lesson.with
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.engine.lesson.Held
import kr.hossam.lecturestudio.android.engine.lesson.Spread
import java.util.UUID

/** 고르거나 끄는 판서의 어디를 쥐었는지. [right], [bottom]은 모서리가 어느 쪽인지 */
internal enum class Grab(
    val right: Boolean = false,
    val bottom: Boolean = false,
) {
    BODY,

    /** 화살표의 시작점 */
    START,
    TOP_LEFT,
    TOP_RIGHT(right = true),
    BOTTOM_LEFT(bottom = true),
    BOTTOM_RIGHT(right = true, bottom = true),
}

/** 끌어 옮긴 자리 */
private class Moved(
    val boxes: List<Box>,
    val from: Box?,
    val dx: Double = 0.0,
    val dy: Double = 0.0,
)

/** 고칠 강의를 보이는 화면 */
internal interface EditedScreen {
    val ready: LessonLoad.Ready?

    /** 보고 있는 장면의 차례 */
    val scene: Int
    val now: Double

    /** [draft]를 검사해, 다 검사한 뒤의 [place]번째 장면을 보임. 그 장면을 보고 있었으면 보던 때를 지킴 */
    suspend fun revise(
        draft: LessonDraft,
        place: () -> Int,
    )

    /** 재생하고 있었으면 멈춤 */
    fun pause()

    fun say(
        @StringRes text: Int,
    )
}

/** 강의 파일을 고치는 동안의 상태(docs/LESSON.md 「장면 편집」). 고칠 때마다 강의 전체를 다시 검사해 보임 */
@Stable
internal class LessonEditor(
    text: String,
    private val screen: EditedScreen,
    scope: CoroutineScope,
) : SceneEdits(text, scope) {
    override val scene get() = screen.scene

    /** 이 편집에서 연 창을 가리는 이름. 앱이 꺼졌다 켜진 뒤의 편집은 다른 이름임 */
    val session = UUID.randomUUID().toString()

    /** 값을 적는 창을 엶. 적는 동안 장면이 넘어가지 않게 재생을 멈춤 */
    fun startTyping() = screen.pause()

    /** 고른 판서의 장면과 동작 차례 */
    private var picked by mutableStateOf<Pair<Int, Int>?>(null)
    private var moved by mutableStateOf<Moved?>(null)

    /** 더하려고 고른 종류. 문서 위에 네모를 끌면 더함 */
    var adding by mutableStateOf<Shape?>(null)
        private set

    private val timed: TimedScene? get() = screen.ready?.run { opened.times.scenes[screen.scene] }

    /** 지금 장면에서 고른 동작의 차례 */
    val step: Int? get() = picked?.takeIf { it.first == screen.scene }?.second

    /** 고른 판서. 지우기를 골랐거나 고른 것이 없으면 null */
    val mark: LessonMark? get() = step?.let { at -> timed?.ownMarks?.find { it.at == at } }

    /** 고른 판서를 지금 놓을 자리 */
    val held: Held?
        get() =
            mark?.takeIf { it.boxes.isNotEmpty() }?.let {
                Held(
                    it,
                    moved?.boxes ?: it.boxes,
                    if (moved !=
                        null
                    ) {
                        moved?.from
                    } else {
                        it.from
                    },
                )
            }

    fun pick(step: Int?) {
        picked = step?.let { screen.scene to it }
        moved = null
        adding = null
    }

    fun startAdding(shape: Shape?) {
        pick(null)
        adding = shape
    }

    // ---------- 고치기 ----------

    override suspend fun revise(
        draft: LessonDraft,
        place: () -> Int,
    ) = screen.revise(draft, place)

    override fun failed() = screen.say(R.string.edit_failed)

    /** 끌던 자리는 고친 강의의 자리로 바뀌었음 */
    override fun settled() {
        moved = null
    }

    override fun undone() {
        picked = null
    }

    /** 지금 보는 장면에 할 [block]을 앞의 고침 뒤에 줄 세움. 그 사이 그 장면이 없어졌으면 하지 않음 */
    private fun inScene(block: suspend (scene: Int) -> Unit) {
        val seen = screen.scene
        val id = draft.idOf(seen)
        work {
            val now = draft.placeOf(id, seen)
            if (now == null) failed() else block(now)
        }
    }

    /** 고른 판서에 할 [inScene]. 그 사이 판서를 더하거나 지워 차례가 바뀌었으면 하지 않음 */
    private fun inStep(block: suspend (scene: Int, step: Int) -> Unit) {
        val step = step ?: return
        val count = draft.stepCount(screen.scene)
        inScene { scene -> if (draft.stepCount(scene) == count) block(scene, step) else failed() }
    }

    private suspend fun apply(
        next: LessonDraft,
        scene: Int,
        pick: Int?,
        from: Int = scene,
    ) {
        // 검사하는 동안 다른 장면으로 가서 고른 판서는 그대로 둠
        if (apply(next, scene, from) && (pick == null || screen.scene == scene)) picked = pick?.let { scene to it }
    }

    // ---------- 판서 ----------

    private fun setStep(change: (JsonObject) -> JsonObject) {
        inStep { scene, step -> apply(draft.setStep(scene, step, change(draft.step(scene, step))), scene, step) }
    }

    fun setShape(shape: Shape) =
        setStep { step ->
            // 시작하는 곳은 화살표에만 있음
            step.with("do", JsonPrimitive(shape.said)).let { if (shape == Shape.ARROW) it else it.with("from", null) }
        }

    /** [color]는 0xRRGGBB */
    fun setColor(color: Int) = setStep { it.with("color", JsonPrimitive("#%06x".format(color))) }

    /** 시작은 음성이 시작한 뒤로 */
    fun setTimes(
        startMs: Double? = null,
        durationMs: Double? = null,
    ) = setStep { timed(it, startMs, durationMs) }

    /** 지금 보고 있는 때에 그리기 시작하게 함 */
    fun startNow() = setTimes(startMs = sinceVoice())

    private fun sinceVoice() = (screen.now - (timed?.voice ?: 0.0)).coerceAtLeast(0.0)

    fun setInkWidth(width: Double) = setStep { it.with("width", decimalOf(width)) }

    fun removeStep() = inStep { scene, step -> apply(draft.removeStep(scene, step), scene, pick = null) }

    /** 사용자가 다른 장면을 보고 있어도 고치는 [scene]번째 장면의 문서에서 찾음 */
    private suspend fun <T> look(
        scene: Int,
        work: suspend (PlaceFinder) -> T,
    ): T = screen.ready!!.opened.run { look(times.scenes[scene].scene.view, work) }

    /** 문서 위에 끈 네모 [box]에 고른 종류의 판서를 더함 */
    fun add(box: Box) {
        val shape = adding ?: return
        val start = sinceVoice()
        inScene { scene ->
            val target = look(scene) { it.targetAt(listOf(box)) } ?: return@inScene screen.say(R.string.edit_no_place)
            val fields = JsonObject(mapOf("do" to JsonPrimitive(shape.said), "target" to target, "start_ms" to msOf(start)))
            adding = null
            apply(draft.addStep(scene, fields), scene, draft.stepCount(scene))
        }
    }

    /** `area`나 그림을 가리키는 판서가 그 안의 글을 가리키게 함 */
    fun fitToText() {
        val mark = mark ?: return
        aim("target", R.string.edit_no_text) { textTargetAt(mark.boxes, it!!) }
    }

    /** 고른 판서의 [grab]을 문서의 크기로 [dx], [dy]만큼 끎. 판서는 문서 안에 남음 */
    fun drag(
        grab: Grab,
        dx: Double,
        dy: Double,
        spread: Spread,
    ) {
        val mark = mark ?: return
        val frame = mark.frame ?: return
        val whole = spread.whole
        if (busy) return
        moved =
            when (grab) {
                Grab.START -> {
                    val start = startOf(Held(mark, mark.boxes, mark.from), spread.unit) ?: return
                    val x = (start.x + dx).coerceIn(whole.left, whole.right)
                    val y = (start.y + dy).coerceIn(whole.top, whole.bottom)
                    Moved(mark.boxes, Box(x, y, x, y))
                }
                Grab.BODY -> {
                    // 이미 밖에 나가 있으면 더 나가지만 않게 함
                    val x = dx.coerceIn(minOf(0.0, whole.left - frame.left), maxOf(0.0, whole.right - frame.right))
                    val y = dy.coerceIn(minOf(0.0, whole.top - frame.top), maxOf(0.0, whole.bottom - frame.bottom))
                    Moved(
                        mark.boxes.map { Box(it.left + x, it.top + y, it.right + x, it.bottom + y) },
                        mark.from,
                        x / whole.width,
                        y / whole.height,
                    )
                }
                else -> Moved(listOf(resized(frame, grab, dx, dy, whole)), mark.from)
            }
    }

    private fun resized(
        frame: Box,
        grab: Grab,
        dx: Double,
        dy: Double,
        whole: Box,
    ): Box {
        val x = if (grab.right) frame.right + dx else frame.left + dx
        val y = if (grab.bottom) frame.bottom + dy else frame.top + dy
        return Box(
            if (grab.right) frame.left else x.coerceIn(minOf(whole.left, frame.left, frame.right - LEAST), frame.right - LEAST),
            if (grab.bottom) frame.top else y.coerceIn(minOf(whole.top, frame.top, frame.bottom - LEAST), frame.bottom - LEAST),
            if (grab.right) x.coerceIn(frame.left + LEAST, maxOf(whole.right, frame.right, frame.left + LEAST)) else frame.right,
            if (grab.bottom) y.coerceIn(frame.top + LEAST, maxOf(whole.bottom, frame.bottom, frame.top + LEAST)) else frame.bottom,
        )
    }

    /** 끌던 판서를 놓음. 글을 가리키던 판서는 놓은 자리의 글을 가리키고, 크기를 바꾸면 그 자리를 가리킴 */
    fun drop(grab: Grab) {
        val moved = moved ?: return
        if (mark?.step?.ink != null) return setStep { movedInk(it, moved.dx, moved.dy) }
        if (grab == Grab.START) return aim("from") { targetAt(listOf(moved.from!!)) }
        aim("target") { targetAt(moved.boxes, it, free = grab != Grab.BODY) }
    }

    fun cancelDrag() {
        moved = null
    }

    /** 가리키는 것이 글인지. 아니면 글에 맞출 수 있음 */
    val aimsAtText get() = step?.let { draft.step(screen.scene, it)["target"] as? JsonObject }.orEmpty().containsKey("text")

    /** 고른 판서의 [field]를 [find]가 앞의 대상으로 찾은 것으로 바꿈. 찾지 못하면 [none]을 알림 */
    private fun aim(
        field: String,
        @StringRes none: Int = R.string.edit_no_place,
        find: suspend PlaceFinder.(JsonObject?) -> JsonObject?,
    ) {
        inStep { scene, step ->
            val fields = draft.step(scene, step)
            val target = look(scene) { it.find(fields[field] as? JsonObject) } ?: return@inStep screen.say(none)
            apply(draft.setStep(scene, step, fields.with(field, target)), scene, step)
        }
    }

    // ---------- 장면 ----------

    fun setText(text: String) = inScene { apply(draft.setText(it, text), it, step) }

    /** [value]가 null이면 필드를 지움 */
    fun setField(
        name: String,
        value: JsonElement?,
    ) = inScene { apply(draft.setField(it, name, value), it, step) }

    fun moveScene(by: Int) =
        inScene { from ->
            val flows = (screen.ready ?: return@inScene).opened.flows
            if (from + by in 0 until draft.size) apply(draft.moveScene(from, from + by, flows), from + by, pick = null, from)
        }

    fun removeScene() =
        inScene { at ->
            val flows = (screen.ready ?: return@inScene).opened.flows
            // 마지막 장면을 지우면 그 앞의 장면을 보임
            apply(draft.removeScene(at, flows), at.coerceAtMost(draft.size - 2), pick = null, from = at)
        }

    private companion object {
        /** 줄일 수 있는 가장 작은 폭과 높이(문서의 단위) */
        const val LEAST = 4.0
    }
}

/** 화살표가 시작하는 점. 화살표가 아니면 null */
internal fun startOf(
    held: Held,
    unit: Double,
): Spot? =
    held
        .takeIf { it.mark.shape == Shape.ARROW }
        ?.run { mark.linesIn(boxes, from, unit)[0].points[0] }
