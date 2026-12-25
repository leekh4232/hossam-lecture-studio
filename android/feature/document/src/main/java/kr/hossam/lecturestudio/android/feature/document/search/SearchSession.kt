package kr.hossam.lecturestudio.android.feature.document.search

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kr.hossam.lecturestudio.android.core.model.FloatRect
import kr.hossam.lecturestudio.android.engine.api.TextSelector
import kr.hossam.lecturestudio.android.feature.document.reader.PageCanvasState

/** 찾은 곳 하나. [page]에서 [index]번째(0부터) */
internal data class Place(
    val page: Int,
    val index: Int,
)

/**
 * 문서 안 찾기(S11). 지금 쪽부터 끝까지, 이어서 처음부터 지금 쪽 앞까지 한 쪽씩 찾음. 쪽 사이마다 엔진의 다른 일이 끼어들고,
 * 찾을 글이 바뀌거나 막대를 닫으면 거기서 멈춤. 메인 스레드에서만 씀
 */
@Stable
class SearchSession internal constructor(
    private val selector: TextSelector,
    private val canvas: PageCanvasState,
    private val pageCount: Int,
    private val scope: CoroutineScope,
) {
    /** 찾을 글. 찾기 막대가 닫혀 있으면 null */
    internal var query by mutableStateOf<String?>(null)
        private set

    /** 쪽마다의 찾은 곳. 찾은 곳이 없는 쪽은 없음 */
    internal val found = mutableStateMapOf<Int, List<List<FloatRect>>>()

    /** 지금 보는 찾은 곳 */
    internal var current by mutableStateOf<Place?>(null)
        private set

    /** 찾고 있는 쪽. 찾고 있지 않으면 null */
    internal var scanning by mutableStateOf<Int?>(null)
        private set
    private var job: Job? = null

    internal fun open() {
        if (query == null) query = ""
    }

    internal fun close() {
        stop()
        query = null
    }

    internal fun search(text: String) {
        query = text
        stop()
        val needle = text.trim()
        if (needle.isEmpty()) return
        val start = canvas.page
        scanning = start
        job =
            scope.launch {
                delay(TYPING_PAUSE_MS)
                for (step in 0 until pageCount) {
                    val page = (start + step) % pageCount
                    scanning = page
                    val hits = selector.find(page, needle)
                    if (hits.isEmpty()) continue
                    found[page] = hits
                    if (current == null) show(Place(page, 0))
                }
                scanning = null
            }
    }

    /** 다음([by]가 1)이나 앞(-1)의 찾은 곳으로 감. 끝에서는 반대쪽 끝으로 */
    internal fun move(by: Int) {
        current?.let { show(found.neighbor(it, by)) }
    }

    private fun show(place: Place) {
        current = place
        val areas = found[place.page]?.get(place.index) ?: return
        areas.firstOrNull()?.let { canvas.showArea(place.page, it) }
    }

    private fun stop() {
        job?.cancel()
        scanning = null
        current = null
        found.clear()
    }

    private companion object {
        /** 글을 치다가 이만큼 멈추면 찾기 시작함 */
        const val TYPING_PAUSE_MS = 300L
    }
}

/** [from]의 다음([by]가 1)이나 앞(-1) 자리. 쪽 차례로 세고 끝에서는 반대쪽 끝으로 돌아감 */
internal fun Map<Int, List<*>>.neighbor(
    from: Place,
    by: Int,
): Place {
    val index = from.index + by
    if (index in getValue(from.page).indices) return Place(from.page, index)
    val pages = keys.sorted()
    val page = pages[(pages.indexOf(from.page) + by).mod(pages.size)]
    return Place(page, if (by > 0) 0 else getValue(page).lastIndex)
}

/** 문서 앞에서부터 센 [place]의 차례(1부터) */
internal fun Map<Int, List<*>>.numberOf(place: Place): Int =
    entries.sumOf { if (it.key < place.page) it.value.size else 0 } + place.index + 1
