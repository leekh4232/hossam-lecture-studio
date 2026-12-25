package kr.hossam.lecturestudio.android.feature.document.lesson

import androidx.annotation.StringRes
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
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

    /** [draft]를 검사해 [scene]번째 장면을 보임. 그 장면을 보고 있었으면 보던 때를 지킴 */
    suspend fun revise(
        draft: LessonDraft,
        scene: Int,
    )

    fun say(
        @StringRes text: Int,
    )
}

/** 강의 파일을 고치는 동안의 상태(docs/LESSON.md 「장면 편집」). 고칠 때마다 강의 전체를 다시 검사해 보임 */
@Stable
internal class LessonEditor(
    text: String,
    private val screen: EditedScreen,
    private val scope: CoroutineScope,
) {
    /** 되돌릴 내용과 그때 보던 장면 */
    private class Past(
        val draft: LessonDraft,
        val scene: Int,
    )

    /** 보이는 강의와 늘 같음 */
    var draft by mutableStateOf(LessonDraft.of(text))
        private set
    var saved by mutableStateOf(draft)
        private set
    private var before by mutableStateOf<List<Past>>(emptyList())
    private var after by mutableStateOf<List<Past>>(emptyList())

    /** 고친 것을 검사하거나 저장하는 중. 그동안 다른 것을 고치지 못함 */
    var busy by mutableStateOf(false)
        private set
    val canUndo get() = before.isNotEmpty() && !busy
    val canRedo get() = after.isNotEmpty() && !busy
    val isDirty get() = draft != saved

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

    /** 한 번에 하나씩만 함. 끝나면 끌던 자리는 고친 강의의 자리로 바뀜 */
    fun work(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 화면 밖의 웹뷰와 해독기가 던지는 예외가 저마다 다름
                screen.say(R.string.edit_failed)
            } finally {
                busy = false
                moved = null
            }
        }
    }

    private fun change(
        scene: Int = screen.scene,
        pick: Int? = step,
        next: (LessonDraft) -> LessonDraft,
    ) = work { apply(next(draft), scene, pick) }

    private suspend fun apply(
        next: LessonDraft,
        scene: Int,
        pick: Int?,
    ) {
        if (next == draft) return
        val past = Past(draft, screen.scene)
        show(next, scene)
        before += past
        after = emptyList()
        picked = pick?.let { scene to it }
    }

    private suspend fun show(
        next: LessonDraft,
        scene: Int,
    ) {
        screen.revise(next, scene)
        draft = next
    }

    fun undo() {
        val past = before.lastOrNull() ?: return
        work {
            val now = goTo(past)
            before = before.dropLast(1)
            after += now
        }
    }

    fun redo() {
        val next = after.lastOrNull() ?: return
        work {
            val now = goTo(next)
            after = after.dropLast(1)
            before += now
        }
    }

    /** [past]로 바꾸고 바꾸기 전의 것을 돌려줌 */
    private suspend fun goTo(past: Past): Past {
        val now = Past(draft, screen.scene)
        show(past.draft, past.scene)
        picked = null
        return now
    }

    /** 마지막으로 저장한 내용으로 돌아감 */
    suspend fun discard() = show(saved, screen.scene)

    fun saved(draft: LessonDraft) {
        saved = draft
    }

    // ---------- 판서 ----------

    private fun setStep(change: (JsonObject) -> JsonObject) {
        val step = step ?: return
        val scene = screen.scene
        change { it.setStep(scene, step, change(it.step(scene, step))) }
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

    fun removeStep() {
        val step = step ?: return
        val scene = screen.scene
        change(pick = null) { it.removeStep(scene, step) }
    }

    private suspend fun <T> look(work: suspend (PlaceFinder) -> T): T = screen.ready!!.opened.look(timed!!.scene.view, work)

    /** 문서 위에 끈 네모 [box]에 고른 종류의 판서를 더함 */
    fun add(box: Box) {
        val shape = adding ?: return
        val scene = screen.scene
        val start = sinceVoice()
        work {
            val target = look { it.targetAt(listOf(box)) } ?: return@work screen.say(R.string.edit_no_place)
            val fields = JsonObject(mapOf("do" to JsonPrimitive(shape.said), "target" to target, "start_ms" to msOf(start)))
            adding = null
            apply(draft.addStep(scene, fields), scene, timed!!.scene.steps.size)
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
        val step = step ?: return
        val scene = screen.scene
        work {
            val fields = draft.step(scene, step)
            val target = look { it.find(fields[field] as? JsonObject) } ?: return@work screen.say(none)
            apply(draft.setStep(scene, step, fields.with(field, target)), scene, step)
        }
    }

    // ---------- 장면 ----------

    fun setText(text: String) = change { it.setText(screen.scene, text) }

    /** [value]가 null이면 필드를 지움 */
    fun setField(
        name: String,
        value: JsonElement?,
    ) = change { it.setField(screen.scene, name, value) }

    fun moveScene(by: Int) {
        val ready = screen.ready ?: return
        val from = screen.scene
        change(scene = from + by, pick = null) { it.moveScene(from, from + by, ready.opened.flows) }
    }

    fun removeScene() {
        val ready = screen.ready ?: return
        val at = screen.scene
        // 마지막 장면을 지우면 그 앞의 장면을 보임
        change(scene = at.coerceAtMost(ready.opened.times.scenes.size - 2), pick = null) { it.removeScene(at, ready.opened.flows) }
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
