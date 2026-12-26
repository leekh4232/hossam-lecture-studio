package kr.hossam.lecturestudio.android.feature.document.lesson

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kr.hossam.lecturestudio.android.core.model.lesson.LessonDraft

/** 강의 파일이나 초안을 고치는 화면이 함께 쓰는 것: 고친 차례, 되돌리기, 한 번에 하나씩만 하는 일 */
@Stable
internal abstract class SceneEdits(
    text: String,
    private val scope: CoroutineScope,
) {
    /** 되돌릴 내용과 그때 보던 장면 */
    private class Past(
        val draft: LessonDraft,
        val scene: Int,
    )

    /** 보이는 것과 늘 같음 */
    var draft by mutableStateOf(LessonDraft.of(text))
        private set
    var saved by mutableStateOf(draft)
        private set
    private var before by mutableStateOf<List<Past>>(emptyList())
    private var after by mutableStateOf<List<Past>>(emptyList())

    // 앞의 일을 검사하는 동안 온 일은 차례를 기다림. 버리면 창에 적은 글이 사라짐
    private val turn = Mutex()
    private var left = 0

    /** 고친 것을 검사하거나 저장하는 중 */
    var busy by mutableStateOf(false)
        private set
    val canUndo get() = before.isNotEmpty() && !busy
    val canRedo get() = after.isNotEmpty() && !busy
    val isDirty get() = draft != saved

    /** 보고 있는 장면의 차례 */
    protected abstract val scene: Int

    /** [draft]를 검사해 [place]번째 장면을 보임. 검사하는 동안 다른 장면으로 갈 수 있으므로 [place]는 다 검사한 뒤에 부름 */
    protected abstract suspend fun revise(
        draft: LessonDraft,
        place: () -> Int,
    )

    /** 하던 일이 막혔음. 내용은 그대로임 */
    protected abstract fun failed()

    /** 하던 일이 끝났음 */
    protected open fun settled() = Unit

    /** 되돌리거나 다시 했음 */
    protected open fun undone() = Unit

    /** 부른 차례대로 한 번에 하나씩만 함. [block]은 앞의 일이 끝난 뒤의 [draft]를 봄 */
    fun work(block: suspend () -> Unit) {
        left++
        busy = true
        scope.launch {
            try {
                turn.withLock { block() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 화면 밖의 웹뷰와 해독기가 던지는 예외가 저마다 다름
                failed()
            } finally {
                busy = --left > 0
                settled()
            }
        }
    }

    /** [from]번째 장면을 고쳐 [next]로 바꾸고, 그 장면을 보고 있었으면 [at]번째 장면을 보임. 달라진 것이 없으면 거짓 */
    protected suspend fun apply(
        next: LessonDraft,
        at: Int,
        from: Int = at,
    ): Boolean {
        if (next == draft) return false
        val past = Past(draft, from)
        show(next, at, from)
        before += past
        after = emptyList()
        return true
    }

    private suspend fun show(
        next: LessonDraft,
        at: Int,
        from: Int = scene,
    ) {
        val before = draft
        revise(next) {
            val seen = scene
            (if (seen == from) null else next.placeOf(before.idOf(seen), seen)) ?: at
        }
        draft = next
    }

    fun undo() {
        if (!canUndo) return
        val past = before.last()
        work {
            val now = goTo(past)
            before = before.dropLast(1)
            after += now
        }
    }

    fun redo() {
        if (!canRedo) return
        val next = after.last()
        work {
            val now = goTo(next)
            after = after.dropLast(1)
            before += now
        }
    }

    /** [past]로 바꾸고 바꾸기 전의 것을 돌려줌 */
    private suspend fun goTo(past: Past): Past {
        val now = Past(draft, scene)
        show(past.draft, past.scene)
        undone()
        return now
    }

    /** 마지막으로 저장한 내용으로 돌아감 */
    suspend fun discard() = show(saved, scene)

    fun saved(draft: LessonDraft) {
        saved = draft
    }

    suspend fun awaitIdle() {
        snapshotFlow { busy }.first { !it }
    }

    /** 하던 일이 끝난 뒤, [kept]에 남긴 내용과 같으면 [then]을 하고 그 뒤에 고친 것이 있으면 [ask]를 함 */
    fun leave(
        kept: () -> LessonDraft = ::saved,
        ask: () -> Unit,
        then: () -> Unit,
    ) {
        if (!busy) return if (draft == kept()) then() else ask()
        scope.launch {
            awaitIdle()
            leave(kept, ask, then)
        }
    }
}
