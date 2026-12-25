package kr.hossam.lecturestudio.android.feature.home

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kr.hossam.lecturestudio.android.core.data.bookmark.BookmarkedPage
import kr.hossam.lecturestudio.android.core.data.bookmark.Bookmarks
import kr.hossam.lecturestudio.android.core.data.files.DocumentFiles
import kr.hossam.lecturestudio.android.core.data.recent.RecentDocument
import kr.hossam.lecturestudio.android.core.data.recent.RecentDocuments
import kr.hossam.lecturestudio.android.core.data.recent.Thumbnails
import kr.hossam.lecturestudio.android.core.data.settings.AppSettings
import kr.hossam.lecturestudio.android.core.model.NotePage
import kr.hossam.lecturestudio.android.core.model.NoteStyle

class HomeViewModel(
    private val recent: RecentDocuments,
    bookmarks: Bookmarks,
    private val files: DocumentFiles,
    private val thumbnails: Thumbnails,
    private val settings: AppSettings,
    /** 첫 화면이 사라진 뒤에도 끝내야 하는 일(뺀 문서의 권한 돌려주기) */
    private val closeScope: CoroutineScope,
    /** 노트 한 쪽짜리 새 PDF를 이 이름으로 만들고 주소를 돌려줌. 만들지 못했으면 null */
    private val makeNote: suspend (NotePage, String) -> Uri?,
) : ViewModel() {
    private val mutableNote = MutableStateFlow<NoteStyle?>(null)

    /** 「새 노트」 창의 처음 값. 창이 닫혀 있으면 null */
    val note: StateFlow<NoteStyle?> = mutableNote.asStateFlow()

    private val mutableMade = Channel<Uri?>(Channel.UNLIMITED)

    /** 만든 노트의 주소. 만들지 못했으면 null */
    val made: Flow<Uri?> = mutableMade.receiveAsFlow()

    private val mutableRemoved = MutableStateFlow<List<RecentDocument>>(emptyList())

    /** 방금 목록에서 뺀 문서. 아직 [undoRemove]로 되돌릴 수 있음 */
    val removed: StateFlow<List<RecentDocument>> = mutableRemoved.asStateFlow()

    // 목록이 바뀔 때마다 최근 항목(20개까지)에 파일이 있는지 물어봄(ARCHITECTURE 「Home」의 lost 판정)
    val state: StateFlow<HomeUiState> =
        recent.list
            .map { documents ->
                val items =
                    documents.map { document ->
                        val thumbnail = thumbnails.fileFor(document.uri).takeIf { it.exists() }
                        document.toItem(lost = !files.reachable(Uri.parse(document.uri)), thumbnail = thumbnail)
                    }
                HomeUiState(loaded = true, items = items)
            }.combine(bookmarks.all) { state, pages -> state.copy(bookmarks = pages.byFile()) }
            .flowOn(Dispatchers.IO)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    fun askNote() {
        viewModelScope.launch { mutableNote.value = settings.all.first().note }
    }

    fun closeNote() {
        mutableNote.value = null
    }

    fun make(
        page: NotePage,
        name: String,
    ) {
        closeNote()
        viewModelScope.launch { settings.update { it.copy(note = page.style) } }
        viewModelScope.launch { mutableMade.send(makeNote(page, name)) }
    }

    /** 북마크한 쪽에서 문서를 엶 */
    fun openBookmark(
        bookmark: BookmarkedPage,
        onOpen: (String) -> Unit,
    ) {
        viewModelScope.launch {
            recent.savePage(Uri.parse(bookmark.uri), bookmark.page)
            onOpen(bookmark.uri)
        }
    }

    /** [items] 가운데 지금 읽을 수 있는 것. 목록을 그린 뒤에 사라진 파일도 가려냄 */
    suspend fun reachable(items: List<RecentItem>): List<RecentItem> =
        withContext(Dispatchers.IO) { items.filter { files.reachable(Uri.parse(it.uri)) } }

    /** 「목록에서 빼기」. 파일은 지우지 않음. 권한과 작은 그림은 되돌릴 수 없게 된 뒤에([finishRemove]) 정리함 */
    fun remove(uris: List<String>) {
        finishRemove()
        viewModelScope.launch {
            val documents = recent.take(uris)
            // 기다리는 동안 또 뺐으면 함께 되돌림
            mutableRemoved.update { it + documents }
        }
    }

    fun undoRemove() {
        val documents = mutableRemoved.getAndUpdate { emptyList() }
        closeScope.launch { recent.restore(documents) }
    }

    /** 뺀 것을 더는 되돌릴 수 없음. 그 사이에 다시 연 문서는 그대로 둠 */
    fun finishRemove() {
        val documents = mutableRemoved.getAndUpdate { emptyList() }
        closeScope.launch {
            for (document in documents) {
                if (recent.name(document.uri) == null) thumbnails.delete(document.uri)
                recent.letGo(document.uri)
            }
        }
    }

    override fun onCleared() = finishRemove()
}
