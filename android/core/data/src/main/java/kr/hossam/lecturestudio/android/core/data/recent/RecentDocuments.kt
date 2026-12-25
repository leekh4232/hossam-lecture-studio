package kr.hossam.lecturestudio.android.core.data.recent

import android.net.Uri
import kotlinx.coroutines.flow.Flow
import kr.hossam.lecturestudio.android.core.data.files.DocumentFiles
import kr.hossam.lecturestudio.android.core.data.files.OpenedFile
import kr.hossam.lecturestudio.android.core.model.PagePosition
import java.util.concurrent.CopyOnWriteArrayList

/** 최근 목록과 영구 권한을 함께 다룸. 목록에서 빠진 문서의 권한은 바로 돌려주되, 열려 있으면 닫을 때 돌려줌 */
class RecentDocuments(
    private val dao: RecentDao,
    private val files: DocumentFiles,
) {
    val list: Flow<List<RecentDocument>> = dao.observe(KEEP)

    // 열려 있는 문서. 같은 문서를 닫으면서 다시 열면 잠깐 두 번 들어 있음
    private val held = CopyOnWriteArrayList<String>()

    /** 열려 있는 동안 권한을 돌려주지 않게 함. 문서를 닫으면 [letGo]를 부름 */
    fun hold(uri: String) {
        held += uri
    }

    /** 닫은 문서와, 받았지만 열지 않은 문서. 목록에 없으면 권한을 돌려줌 */
    suspend fun letGo(uri: String) {
        held -= uri
        if (dao.find(uri) == null) release(listOf(uri))
    }

    /** 연 문서를 목록에 넣고 읽던 자리를 돌려줌. 처음 여는 문서면 null */
    suspend fun opened(
        file: OpenedFile,
        fingerprint: String,
        persisted: Boolean,
        openedAt: Long,
    ): PagePosition? {
        val isNew = dao.find(file.uri.toString()) == null && dao.findByFingerprint(fingerprint) == null
        val dropped =
            dao.recordOpened(
                RecentDocument(
                    uri = file.uri.toString(),
                    displayName = file.displayName,
                    size = file.size,
                    lastModified = file.lastModified,
                    fingerprint = fingerprint,
                    openedAt = openedAt,
                    persisted = persisted,
                ),
                KEEP,
                KEEP_BOOKMARKED,
            )
        release(dropped)
        return if (isNew) null else position(file.uri)
    }

    suspend fun remove(uri: Uri) {
        dao.delete(listOf(uri.toString()))
        release(listOf(uri.toString()))
    }

    /**
     * 목록에서 빼고 뺀 줄을 돌려줌. [restore]로 되돌릴 수 있게 권한은 그대로 들고 있음.
     * 되돌릴 수 없게 되면 문서마다 [letGo]를 불러야 권한을 돌려줌
     */
    suspend fun take(uris: List<String>): List<RecentDocument> {
        val documents = dao.find(uris)
        documents.forEach { hold(it.uri) }
        dao.delete(documents.map { it.uri })
        return documents
    }

    /** [take]로 뺀 줄을 차례와 읽던 자리까지 되돌림 */
    suspend fun restore(documents: List<RecentDocument>) {
        dao.putBack(documents)
        documents.forEach { letGo(it.uri) }
    }

    /** 목록에 적힌 파일 이름. 목록에 없으면 null */
    suspend fun name(uri: String): String? = dao.find(uri)?.displayName

    /** 옆 파일을 읽을 폴더. 고른 적이 없으면 null */
    suspend fun folder(uri: Uri): Uri? = dao.find(uri.toString())?.folder?.let(Uri::parse)

    suspend fun saveFolder(
        uri: Uri,
        folder: Uri,
    ) {
        dao.updateFolder(uri.toString(), folder.toString())
        releaseFolders()
    }

    /** 목록에서 빠진 문서와, 이제 어느 문서도 쓰지 않는 폴더 */
    private suspend fun release(dropped: List<String>) {
        val closed = dropped - held.toSet()
        if (closed.isEmpty()) return
        closed.forEach { files.releaseAccess(Uri.parse(it)) }
        releaseFolders()
    }

    /** 목록에 없는 문서가 열려 있으면 그 문서의 폴더를 알 수 없으므로 닫을 때까지 미룸 */
    private suspend fun releaseFolders() {
        if (held.all { dao.find(it) != null }) files.releaseFolders(keep = dao.folders())
    }

    suspend fun savePosition(
        uri: Uri,
        page: Int,
        offsetInPage: Float,
        zoom: Float,
    ) = dao.updatePosition(uri.toString(), page, offsetInPage, zoom)

    /** 다음에 열 때 [page]부터 보임 */
    suspend fun savePage(
        uri: Uri,
        page: Int,
    ) = dao.updatePage(uri.toString(), page)

    /** 읽던 자리. 목록에 없으면 null */
    suspend fun position(uri: Uri): PagePosition? = dao.find(uri.toString())?.let { PagePosition(it.page, it.offsetInPage, it.zoom) }

    companion object {
        const val KEEP = 20

        /** 북마크가 있어 목록 밖에서도 들고 있는 문서까지 합친 한도. Android 10의 영구 권한 한도(128개)보다 작게 둠 */
        const val KEEP_BOOKMARKED = 100
    }
}
