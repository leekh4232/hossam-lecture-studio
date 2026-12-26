package kr.hossam.lecturestudio.android.core.data.save

import android.net.Uri
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kr.hossam.lecturestudio.android.core.data.files.DocumentFiles
import kr.hossam.lecturestudio.android.core.data.files.Written
import kr.hossam.lecturestudio.android.core.data.recorded
import java.io.File
import java.io.IOException
import java.util.UUID

enum class Replaced {
    Done,

    /** 바꾸지 못했고 원래 파일은 내용이 저장 전 그대로임 */
    Kept,

    /** 바꾸다 실패해 원래 파일이 온전하지 않음. 쓸 내용은 앱 안에 남아 있음 */
    Broken,
}

/** 끝나지 않은 저장을 이어서 해 본 결과 */
enum class Recovered {
    /** 할 것이 없거나 할 수 없었음 */
    Nothing,

    /** 이번에도 쓰지 못해 저장 전 내용으로 되돌림. 고친 때는 바뀌었을 수 있음 */
    PutBack,

    Finished,
}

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
            // 기록을 읽지 못하면 쓰는 파일인지 모르므로 지우지 않음
            recorded(null) { dao.paths() }?.let { used -> folder.listFiles()?.filter { it.path !in used }?.forEach { it.delete() } }
            folder.mkdirs()
        }

    /** 저장할 내용을 쓸 새 임시 파일 자리 */
    fun newFile() = File(folder, "${UUID.randomUUID()}.pdf")

    /**
     * [uri] 파일의 앞 [keep]바이트 뒤를 [content]로 바꾸고 [verify]로 확인함. 한 번 시작하면 취소되지 않음.
     * 실패하면 [keep]바이트로 잘라 저장 전으로 돌려놓음. 돌려놓지 못했거나 전체를 바꾸던 중이면
     * [content]와 기록을 남겨 두어 [recover]가 다시 함. 무엇을 쓰는지 적어 둘 수 없으면 원래 파일을 건드리지 않음
     */
    suspend fun commit(
        uri: Uri,
        keep: Long,
        content: File,
        verify: suspend () -> Boolean,
    ): Replaced =
        withContext(NonCancellable + Dispatchers.IO) {
            val save = PendingSave(uri.toString(), keep, content.path, files.fingerprint(uri))
            val noted =
                recorded(false) {
                    dao.put(save)
                    true
                }
            if (noted) return@withContext finish(uri, keep, content, verify = verify)
            content.delete()
            Replaced.Kept
        }

    /**
     * 끝나지 않은 저장이 있으면 이어서 끝냄. [lastKept]는 원래 파일의 지문을 받아 그 파일의 변경을 마지막으로 임시 보관한 때를 알려 줌.
     * 저장을 시작한 뒤에 보관한 것이 있으면 사용자가 원래 파일에서 다시 시작한 것이므로 옛 내용으로 덮지 않음
     */
    suspend fun recover(
        uri: Uri,
        lastKept: suspend (String?) -> Long?,
    ): Recovered =
        withContext(NonCancellable + Dispatchers.IO) {
            val save = find(uri) ?: return@withContext Recovered.Nothing
            val content = File(save.path)
            val keptAt =
                try {
                    lastKept(save.origin)
                } catch (_: IOException) {
                    // 더 새것이 있는지 모르므로 다음에 다시 봄
                    return@withContext Recovered.Nothing
                }
            // 첫 바이트를 쓰기 전에 멈췄으면 원래 파일이 그대로임
            val untouched = isUntouched(save)
            if (keptAt != null && keptAt > content.lastModified()) {
                // 쓰다 만 파일이면 온전한 내용은 여기에만 있으므로 남김
                if (untouched) clear(uri, content)
                return@withContext Recovered.Nothing
            }
            when (if (untouched && content.exists()) true else files.startsWithin(uri, save.keep, content)) {
                // 지금 파일을 열 수 없음. 다음에 다시 봄
                null -> Recovered.Nothing
                // 이번에도 쓰지 못하면 내용을 남겨 두고 다음에 다시 함
                true ->
                    when {
                        finish(uri, save.keep, content, forgetsKept = false) { true } == Replaced.Done -> Recovered.Finished
                        isUntouched(save) -> Recovered.PutBack
                        else -> Recovered.Nothing
                    }
                // 그 뒤에 다른 앱이 파일을 바꿨으므로 건드리지 않음
                false -> {
                    clear(uri, content)
                    Recovered.Nothing
                }
            }
        }

    /** 끝나지 않은 저장을 사용자가 버림. 쓰다 만 파일이면 온전한 내용은 여기에만 있으므로 남김 */
    suspend fun forget(uri: Uri): Unit =
        withContext(NonCancellable + Dispatchers.IO) {
            find(uri)?.takeIf(::isUntouched)?.let { clear(uri, File(it.path)) }
        }

    private fun isUntouched(save: PendingSave) = save.origin != null && files.fingerprint(Uri.parse(save.uri)) == save.origin

    /**
     * 끝나지 않은 저장의 내용을 새 파일 [target]에 씀. 원래 파일의 기록은 그대로 둠.
     * 그대로 두는 앞부분은 [origin]에서 읽음. 원래 파일이 지워졌어도 열어 둔 설명자로는 읽을 수 있음
     */
    suspend fun rescue(
        uri: Uri,
        origin: ParcelFileDescriptor,
        target: Uri,
    ): Boolean =
        // 디스패처를 함께 바꾸면 취소되었을 때 결과 대신 취소 예외를 던져, 부르는 쪽이 다 쓴 [target]을 지움
        withContext(NonCancellable) {
            withContext(Dispatchers.IO) {
                val save = find(uri) ?: return@withContext false
                (save.keep == 0L || files.copyFront(origin, save.keep, target)) &&
                    files.write(target, save.keep, File(save.path)) == Written.Done
            }
        }

    private suspend fun find(uri: Uri) = recorded(null) { dao.find(uri.toString()) }

    private suspend fun finish(
        uri: Uri,
        keep: Long,
        content: File,
        forgetsKept: Boolean = true,
        verify: suspend () -> Boolean,
    ): Replaced {
        val written = files.write(uri, keep, content)
        val result =
            when {
                written == Written.Done && verify() -> Replaced.Done
                written == Written.Untouched || (keep > 0 && files.truncate(uri, keep)) -> Replaced.Kept
                else -> Replaced.Broken
            }
        if (result == Replaced.Done || (result == Replaced.Kept && forgetsKept)) clear(uri, content)
        return result
    }

    private suspend fun clear(
        uri: Uri,
        content: File,
    ) {
        recorded(Unit) { dao.delete(uri.toString()) }
        content.delete()
    }
}
