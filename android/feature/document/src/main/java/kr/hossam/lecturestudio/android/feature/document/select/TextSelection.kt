package kr.hossam.lecturestudio.android.feature.document.select

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kr.hossam.lecturestudio.android.core.model.FloatRect
import kr.hossam.lecturestudio.android.core.model.Pt
import kr.hossam.lecturestudio.android.core.model.contains
import kr.hossam.lecturestudio.android.core.model.grow
import kr.hossam.lecturestudio.android.engine.api.SelectedText
import kr.hossam.lecturestudio.android.engine.api.TextSelector

/** 고른 글(S10). 끄는 동안 엔진에 묻는 일이 밀리면 가운데 것은 건너뛰고 마지막 자리만 물음. 메인 스레드에서만 씀 */
@Stable
internal class TextSelection(
    private val selector: TextSelector,
    private val scope: CoroutineScope,
) {
    var found by mutableStateOf<SelectedText?>(null)
        private set

    /** 끄는 동안 참. 메뉴는 손을 뗀 뒤에 보임 */
    var dragging by mutableStateOf(false)
        private set

    val canCopy get() = selector.canCopy

    private class Request(
        val page: Int,
        val from: Pt,
        val to: Pt,
        val words: Boolean,
    )

    private var page = 0
    private var anchor = Pt(0f, 0f)
    private var next: Request? = null
    private var asking: Job? = null

    /** 누른 자리의 낱말을 고름. 글이 없는 곳이면 고르지 않음 */
    fun pickWord(
        page: Int,
        at: Pt,
    ) {
        clear()
        ask(Request(page, at, at, words = true))
    }

    /** [at]부터 끌어 고르기 시작함 */
    fun begin(
        page: Int,
        at: Pt,
    ) {
        clear()
        this.page = page
        anchor = at
    }

    /** 고른 글의 한쪽 끝을 잡음. [start]면 앞쪽 */
    fun grab(start: Boolean) {
        val now = found ?: return
        page = now.page
        anchor = if (start) now.areas.last().end else now.areas.first().start
    }

    fun drag(to: Pt) {
        dragging = true
        ask(Request(page, anchor, to, words = false))
    }

    fun drop() {
        dragging = false
    }

    fun clear() {
        asking?.cancel()
        next = null
        found = null
        dragging = false
    }

    private fun ask(request: Request) {
        next = request
        if (asking?.isActive == true) return
        asking =
            scope.launch {
                while (true) {
                    val now = next ?: break
                    next = null
                    val text = selector.select(now.page, now.from, now.to, now.words)
                    // 엔진은 가장 가까운 글자를 고르므로 빈 곳을 눌렀는지는 여기서 봄
                    val missed = now.words && text?.areas?.none { it.grow(NEAR).contains(now.to) } == true
                    // 끌다가 글이 없는 자리를 지나도 고른 것을 놓지 않음
                    found = if (text == null || missed) found else text
                }
            }
    }

    private companion object {
        /** 누를 때 글자 둘레의 여유(pt) */
        const val NEAR = 4f
    }
}

/** 줄의 왼쪽 끝과 오른쪽 끝 가운데 */
internal val FloatRect.start get() = Pt(left, (top + bottom) / 2)
internal val FloatRect.end get() = Pt(right, (top + bottom) / 2)
