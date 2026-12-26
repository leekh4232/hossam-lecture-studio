package kr.hossam.lecturestudio.android

import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import kr.hossam.lecturestudio.android.core.model.DocumentKind
import kr.hossam.lecturestudio.android.feature.document.TabDocument
import java.util.UUID

/** 탭 하나. 문서 ViewModel을 여기에 두므로 탭을 닫을 때까지 판서와 보던 자리가 남음(ARCHITECTURE 「탭」) */
class DocumentTab(
    uri: String,
    name: String = "",
    /** 앱이 꺼지면서 되살리지 못한 판서가 있음 */
    var lost: Boolean = false,
    /** 화면 상태를 묶는 이름. 주소가 바뀌거나 앱이 되살아나도 그대로 */
    val key: String = UUID.randomUUID().toString(),
) : ViewModelStoreOwner {
    override val viewModelStore = ViewModelStore()

    /** 문서가 실제 파일을 따르게 되면 바뀜([OpenTabs.move]) */
    var uri by mutableStateOf(uri)

    var name by mutableStateOf(name)

    /** 어느 화면으로 열지. 아직 모르면 null */
    var kind by mutableStateOf<DocumentKind?>(null)

    /** 아직 화면에 보인 적이 없으면 null */
    var document: TabDocument? = null
    var onScreen = false

    /** 마지막으로 보인 차례. 클수록 요즘 봄 */
    var turn = 0

    fun clear() {
        document = null
        viewModelStore.clear()
    }
}

/** 함께 열 문서 하나. [same]은 이미 이 문서를 연 탭 */
class WantedTab(
    val uri: String,
    val name: String,
    val same: DocumentTab?,
)

/** 열린 문서들. 탭을 쓰지 않으면 많아야 하나임. [onOpened]와 [onClosed]는 문서 주소를 받음 */
class OpenTabs(
    private val onOpened: (String) -> Unit = {},
    private val onClosed: (String) -> Unit = {},
) : ViewModel() {
    private val tabs = mutableStateListOf<DocumentTab>()
    val list: List<DocumentTab> get() = tabs

    /** 문서 화면에 보일 탭. 마지막 탭을 닫아도 화면이 사라지는 동안 그대로 둠 */
    var shown: DocumentTab?
        get() = current
        private set(tab) {
            tab?.turn = ++turns
            tab?.document?.wake()
            current = tab
        }
    private var current by mutableStateOf<DocumentTab?>(null)
    private var turns = 0

    /** 방금 만든 노트의 주소. 처음 열 때 한 번만 「메모·펜」으로 엶 */
    var fresh: String? = null

    /** [uri]가 방금 만든 노트인지. 물은 뒤에는 잊음 */
    fun takeFresh(uri: String): Boolean {
        if (uri != fresh) return false
        fresh = null
        return true
    }

    /** 앱이 꺼지면 잃을 변경이나 판서가 있는 문서가 있는지 */
    val hasUnsaved get() = tabs.any { it.document?.run { asksOnLeave || losesMarks } == true }

    fun find(uri: String): DocumentTab? = tabs.find { it.uri == uri }

    fun show(tab: DocumentTab) {
        if (tab in tabs) shown = tab
    }

    /** [name]은 문서를 읽기 전에 탭 줄에 보일 이름 */
    fun open(
        uri: String,
        name: String = "",
    ) = put(tabs.size, DocumentTab(uri, name))

    /**
     * 차례로 열고 맨 앞 문서를 보임. 이미 열린 문서는 그 탭을 씀.
     * 보이지 않는 탭의 문서는 처음 볼 때 읽음
     */
    fun openAll(wanted: List<WantedTab>) {
        val opened =
            wanted.map { document ->
                val same = document.same
                when {
                    // 내려놓은 탭을 모두 깨우지 않게 여기서 보이지 않음
                    same != null && same.document?.failed != true -> return@map same
                    // 열지 못한 문서는 그 자리에서 다시 엶
                    same != null -> replace(same, document.uri)
                    else -> open(document.uri, document.name)
                }
                shown
            }
        opened.firstOrNull()?.let(::show)
    }

    /** [old]의 자리에 [uri]를 엶 */
    fun replace(
        old: DocumentTab,
        uri: String,
    ) {
        val at = tabs.indexOf(old)
        if (at < 0) return open(uri)
        put(at, DocumentTab(uri))
        close(old)
    }

    /** [tab]의 문서를 닫지 않고 주소만 바꿈 */
    fun move(
        tab: DocumentTab,
        uri: String,
    ) {
        if (tab !in tabs || tab.uri == uri) return
        val old = tab.uri
        onOpened(uri)
        tab.uri = uri
        onClosed(old)
    }

    /** [tab]을 바로 닫아도 되는지. 저장하지 않은 것이 있으면 문서가 묻게 하고 거짓. 답하면 문서가 스스로 떠남 */
    fun mayClose(tab: DocumentTab): Boolean {
        val document = tab.document?.takeIf { it.asksOnLeave } ?: return true
        document.leave(null)
        return false
    }

    /** 보이던 탭을 닫으면 그 자리에 온 탭을 보임 */
    fun close(tab: DocumentTab) {
        val at = tabs.indexOf(tab)
        if (at < 0) return
        tabs.removeAt(at)
        if (shown === tab) (tabs.getOrNull(at) ?: tabs.lastOrNull())?.let { shown = it }
        // 화면에 있으면 화면이 놓을 때([leaveScreen]) 버림
        if (!tab.onScreen) tab.clear()
        onClosed(tab.uri)
    }

    fun leaveScreen(tab: DocumentTab) {
        tab.onScreen = false
        if (tab !in tabs) tab.clear()
        restOld()
    }

    /** 요즘 본 [AWAKE]개를 뺀 나머지의 메모리를 비움. 탭의 수를 막지 않으므로 메모리는 여기서 지킴 */
    private fun restOld() =
        tabs
            .filter { it !== shown && !it.onScreen && it.document?.canRest == true }
            .sortedByDescending { it.turn }
            .drop(AWAKE)
            .forEach { it.document?.rest() }

    private fun put(
        at: Int,
        tab: DocumentTab,
    ) {
        onOpened(tab.uri)
        tabs.add(at, tab)
        shown = tab
    }

    override fun onCleared() {
        for (tab in tabs) {
            tab.clear()
            onClosed(tab.uri)
        }
    }

    /** 앱이 죽었다 다시 켜질 때 탭 목록을 되살림. 문서는 그 탭을 처음 볼 때 엶 */
    fun keepIn(saved: SavedStateHandle) {
        saved.get<Bundle>(KEY)?.let(::restore)
        saved.setSavedStateProvider(KEY) {
            Bundle().apply {
                putStringArray(URIS, tabs.map { it.uri }.toTypedArray())
                putStringArray(KEYS, tabs.map { it.key }.toTypedArray())
                putStringArray(NAMES, tabs.map { it.name }.toTypedArray())
                putBooleanArray(LOST, tabs.map { it.lost || it.document?.losesMarks == true }.toBooleanArray())
                putInt(SHOWN, tabs.indexOf(shown))
            }
        }
    }

    private fun restore(saved: Bundle) {
        val uris = saved.getStringArray(URIS).orEmpty()
        val keys = saved.getStringArray(KEYS).orEmpty()
        val names = saved.getStringArray(NAMES).orEmpty()
        val lost = saved.getBooleanArray(LOST) ?: BooleanArray(0)
        uris.forEachIndexed { i, uri ->
            val key = keys.getOrElse(i) { UUID.randomUUID().toString() }
            put(i, DocumentTab(uri, names.getOrElse(i) { "" }, lost.getOrElse(i) { false }, key))
        }
        tabs.getOrNull(saved.getInt(SHOWN))?.let { shown = it }
    }

    private companion object {
        /** 보는 탭 말고 웹뷰를 그대로 둘 탭의 수. 오가며 보는 문서가 바로 보일 만큼만 둠 */
        const val AWAKE = 3

        const val KEY = "tabs"
        const val URIS = "uris"
        const val KEYS = "keys"
        const val NAMES = "names"
        const val LOST = "lost"
        const val SHOWN = "shown"
    }
}
