package kr.hossam.lecturestudio.android.core.data.save

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kr.hossam.lecturestudio.android.core.data.files.DocumentFiles
import java.io.File
import java.util.UUID

/**
 * 앱 안 임시 파일에 다 쓴 내용으로 원래 파일을 바꿈. SAF에는 파일을 통째로 바꿔 끼우는 방법이 없어서,
 * 쓰기 전에 무엇을 쓰는지 적어 두고 도중에 앱이 죽으면 다음에 열 때 [recover]가 이어서 끝냄
 */
class PendingSaves(
    private val dao: PendingSaveDao,
    private val files: DocumentFiles,
    private val folder: File,
) {
    /** 앞서 끝내지 못하고 남은 임시 파일을 지움. 저장을 시작할 때 부름 */
    suspend fun clean() =
        withContext(Dispatchers.IO) {
            val used = dao.paths()
            folder.listFiles()?.filter { it.path !in used }?.forEach { it.delete() }
            folder.mkdirs()
        }

    /** 저장할 내용을 쓸 새 임시 파일 자리 */
    fun newFile() = File(folder, "${UUID.randomUUID()}.pdf")

    /**
     * [uri] 파일의 앞 [keep]바이트 뒤를 [content]로 바꾸고 [verify]로 확인함. 한 번 시작하면 취소되지 않음.
     * 실패하면 [keep]바이트로 잘라 저장 전으로 돌려놓음. 돌려놓지 못했거나 전체를 바꾸던 중이면
     * [content]와 기록을 남겨 두어 [recover]가 다시 함
     */
    suspend fun commit(
        uri: Uri,
        keep: Long,
        content: File,
        verify: suspend () -> Boolean,
    ): Boolean =
        withContext(NonCancellable + Dispatchers.IO) {
            dao.put(PendingSave(uri.toString(), keep, content.path))
            finish(uri, keep, content, verify)
        }

    /** 끝나지 않은 저장이 있으면 이어서 끝냄. 끝냈으면 참 */
    suspend fun recover(uri: Uri): Boolean =
        withContext(NonCancellable + Dispatchers.IO) {
            val save = dao.find(uri.toString()) ?: return@withContext false
            val content = File(save.path)
            when (files.startsWithin(uri, save.keep, content)) {
                // 지금 파일을 열 수 없음. 다음에 다시 봄
                null -> false
                true -> finish(uri, save.keep, content) { true }
                // 그 뒤에 다른 앱이 파일을 바꿨으므로 건드리지 않음
                false -> {
                    clear(uri, content)
                    false
                }
            }
        }

    /** 원래 파일을 저장 전으로도 돌려놓지 못한 저장이 남아 있는지 */
    suspend fun unfinished(uri: Uri): Boolean = dao.find(uri.toString()) != null

    /** 끝나지 않은 저장의 내용을 새 파일 [target]에 씀. 원래 파일의 기록은 그대로 둠 */
    suspend fun rescue(
        uri: Uri,
        target: Uri,
    ): Boolean =
        withContext(NonCancellable + Dispatchers.IO) {
            val save = dao.find(uri.toString()) ?: return@withContext false
            files.copyFront(uri, save.keep, target) && files.write(target, save.keep, File(save.path))
        }

    private suspend fun finish(
        uri: Uri,
        keep: Long,
        content: File,
        verify: suspend () -> Boolean,
    ): Boolean {
        val saved = files.write(uri, keep, content) && verify()
        if (saved || (keep > 0 && files.truncate(uri, keep))) clear(uri, content)
        return saved
    }

    private suspend fun clear(
        uri: Uri,
        content: File,
    ) {
        dao.delete(uri.toString())
        content.delete()
    }
}
