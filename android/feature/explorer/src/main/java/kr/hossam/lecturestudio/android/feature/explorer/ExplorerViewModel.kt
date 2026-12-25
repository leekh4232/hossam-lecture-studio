package kr.hossam.lecturestudio.android.feature.explorer

import android.icu.text.Collator
import android.icu.text.RuleBasedCollator
import android.os.Environment
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kr.hossam.lecturestudio.android.core.data.files.SharedStorage
import kr.hossam.lecturestudio.android.core.data.files.StorageEntry
import kr.hossam.lecturestudio.android.core.data.settings.AppSettings
import java.io.File
import java.util.Locale

internal sealed interface FolderContent {
    data object Loading : FolderContent

    /** 폴더가 없어졌거나 안드로이드가 읽지 못하게 함 */
    data object Unreadable : FolderContent

    data class Entries(
        val list: List<StorageEntry>,
    ) : FolderContent
}

/** 폴더 트리로 파일 열기. 폴더는 보일 때마다 새로 읽음 */
class ExplorerViewModel(
    private val storage: SharedStorage,
    private val settings: AppSettings,
) : ViewModel() {
    internal var granted by mutableStateOf(storage.granted)
        private set
    private var places by mutableStateOf(emptyList<Place>())

    /** 오른쪽에 보이는 폴더. 처음 읽기 전이면 null */
    internal var here by mutableStateOf<Node?>(null)
        private set
    internal var content by mutableStateOf<FolderContent>(FolderContent.Loading)
        private set
    internal var byDate by mutableStateOf(false)
        private set
    private var expanded by mutableStateOf(emptySet<Node>())
    private val children = mutableStateMapOf<File, List<File>>()
    private var reading: Job? = null

    // 「2장」이 「10장」보다 먼저 오게 숫자는 크기로 견줌. 여러 스레드에서 쓰려고 굳힘
    private val names: Comparator<Any> =
        Collator.getInstance(Locale.KOREAN).apply { (this as? RuleBasedCollator)?.numericCollation = true }.freeze()

    internal val rows by derivedStateOf { treeRows(places, expanded, children) }
    internal val settingsIntent get() = storage.settingsIntent()

    /** 지금 폴더가 든 볼륨 */
    internal val volume: Place?
        get() = here?.let { node -> places.firstOrNull { it.kind == PlaceKind.VOLUME && node.folder.startsWith(it.folder) } }

    // 앞서 [refresh]가 받은 폴더. 돌아올 때마다 그 폴더로 되돌아가지 않게 함
    private var asked: String? = null

    /** 화면이 앞에 올 때 부름. 그 사이 권한을 켰거나, SD 카드를 꽂았거나, 파일이 바뀌었을 수 있음. [target]이 새로 오면 그 폴더를 보임 */
    internal fun refresh(target: String?) {
        val wantedFirst = target.takeIf { it != asked }
        asked = target
        granted = storage.granted
        if (!granted) return
        viewModelScope.launch {
            val last = settings.all.first()
            byDate = last.filesByDate
            val (found, start) =
                withContext(Dispatchers.IO) {
                    val found = findPlaces()
                    val wanted = listOfNotNull(wantedFirst, here?.folder?.path, last.lastFolder.ifEmpty { null })
                    found to wanted.mapNotNull(storage::resolve).firstOrNull { it.isDirectory }
                }
            places = found
            (start ?: found.firstOrNull()?.folder)?.let { show(it, again = true) }
        }
    }

    private fun findPlaces(): List<Place> {
        val volumes = storage.volumes()
        val top = volumes.firstOrNull()?.folder
        val often =
            listOf(PlaceKind.DOWNLOADS to Environment.DIRECTORY_DOWNLOADS, PlaceKind.DOCUMENTS to Environment.DIRECTORY_DOCUMENTS)
                .map { (kind, name) -> Place(kind, File(top, name)) }
                .filter { top != null && it.folder.isDirectory }
        return often + volumes.map { Place(PlaceKind.VOLUME, it.folder, it.label) }
    }

    /** [folder]를 오른쪽에 보이고 트리를 거기까지 펼침. [place]는 트리에서 고른 뿌리. [again]이면 펼쳐 둔 폴더도 다시 읽음 */
    internal fun show(
        folder: File,
        place: Place? = here?.place,
        again: Boolean = false,
    ) {
        val node = nodeFor(folder, places, place) ?: return
        if (node != here) content = FolderContent.Loading
        here = node
        expanded = expanded + ancestors(node)
        reading?.cancel()
        reading =
            viewModelScope.launch {
                val entries = read(folder)
                content = if (entries == null) FolderContent.Unreadable else FolderContent.Entries(sorted(entries))
                expanded
                    .map { it.folder }
                    .distinct()
                    .filter { it != folder && (again || it !in children) }
                    .forEach { read(it) }
                settings.update { it.copy(lastFolder = folder.path) }
            }
    }

    internal fun up() {
        val top = volume ?: return
        val node = here ?: return
        node.folder.parentFile
            ?.takeIf { it.startsWith(top.folder) }
            ?.let { show(it) }
    }

    internal fun toggle(node: Node) {
        if (node in expanded) {
            expanded = expanded - node
            return
        }
        expanded = expanded + node
        if (node.folder !in children) viewModelScope.launch { read(node.folder) }
    }

    internal fun sortByDate(on: Boolean) {
        byDate = on
        viewModelScope.launch {
            (content as? FolderContent.Entries)?.let { content = FolderContent.Entries(sorted(it.list)) }
            settings.update { it.copy(filesByDate = on) }
        }
    }

    /** 폴더를 읽고 그 하위 폴더를 트리에도 둠. 읽지 못한 폴더는 트리에서 비어 있는 것으로 봄 */
    private suspend fun read(folder: File): List<StorageEntry>? {
        val entries = storage.list(folder)
        children[folder] =
            withContext(Dispatchers.Default) {
                entries
                    .orEmpty()
                    .filter { it.isFolder }
                    .map { it.file }
                    .sortedWith(compareBy(names) { it.name })
            }
        return entries
    }

    /** 폴더 먼저. 날짜순이면 새것부터 */
    private suspend fun sorted(entries: List<StorageEntry>): List<StorageEntry> {
        val newest = byDate
        return withContext(Dispatchers.Default) {
            val byName = compareBy<StorageEntry, String>(names) { it.file.name }
            val order = if (newest) compareByDescending<StorageEntry> { it.modifiedAt }.then(byName) else byName
            entries.sortedWith(compareByDescending<StorageEntry> { it.isFolder }.then(order))
        }
    }
}
