package kr.hossam.lecturestudio.android.core.data.draft

import android.database.SQLException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kr.hossam.lecturestudio.android.core.data.Kept
import kr.hossam.lecturestudio.android.core.data.recorded
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 저장하지 않은 변경을 문서마다 `<폴더>/<이름>/log.jsonl`에 한 줄씩 적어 둠(ARCHITECTURE 「임시 보관: 명령 기록」).
 * 끼워 넣은 PDF의 사본도 같은 폴더에 두고 함께 지움. 부른 차례대로 하나씩 처리함
 */
class Drafts(
    private val dao: DraftDao,
    private val root: File,
    private val limit: Long = LIMIT,
) {
    private val order = Mutex()

    // 열려 있는 문서의 보관 이름([Draft.key]). 같은 문서를 닫으면서 다시 열면 잠깐 두 번 들어 있음
    private val held = CopyOnWriteArrayList<String>()

    /** 열려 있는 동안 [deleteAll]이 지우지 않게 함. 문서를 닫으면 [release]를 부름 */
    fun hold(key: String) {
        held += key
    }

    fun release(key: String) {
        held -= key
    }

    /**
     * [uri]에 연, 지문이 [fingerprint]인 파일의 보관본. 이 자리에서 보관한 것을 먼저 찾고, 없으면 다른 자리에서 옮겨 온 것을 찾음.
     * [isElsewhere]는 보관한 자리에 내용이 같은 다른 파일이 그대로 있는지 알려 줌. 그 보관본과, 고친 때가 달라 되살릴 수 없는
     * 다른 자리의 보관본은 이 파일의 것이 아닐 수 있으므로 내주지 않음. 기록을 읽지 못하면 [IOException]
     */
    suspend fun find(
        fingerprint: String,
        uri: String,
        lastModified: Long?,
        isElsewhere: suspend (String) -> Boolean,
    ): Draft? =
        reading {
            val all = dao.of(fingerprint)
            all.find { it.uri == uri } ?: all.find { it.sameTime(lastModified) && (it.uri == null || !isElsewhere(it.uri)) }
        }

    /** [uri]에 있는 파일에 마지막으로 보관한 때. [origin]은 그 파일의 지문. 보관한 것이 없으면 null, 기록을 읽지 못하면 [IOException] */
    suspend fun lastKept(
        uri: String,
        origin: String?,
        isElsewhere: suspend (String) -> Boolean,
    ): Long? =
        reading {
            dao
                .near(uri, origin.orEmpty())
                .filter { it.uri == null || it.uri == uri || !isElsewhere(it.uri) }
                .maxOfOrNull { it.savedAt }
        }

    private suspend fun <T> reading(block: suspend () -> T): T =
        try {
            block()
        } catch (e: SQLException) {
            throw IOException("cannot read the drafts", e)
        }

    /** 저장하다 되돌린 [uri]의 파일은 내용이 같아도 고친 때가 [lastModified]로 바뀜 */
    suspend fun touch(
        uri: String,
        lastModified: Long?,
    ) = locked { recorded(Unit) { dao.touch(uri, lastModified) } }

    /** 보관한 파일이 지금 [uri]에 있고 고친 때가 [lastModified]임. 저장하다 되돌린 파일은 내용이 같아도 고친 때가 바뀜 */
    suspend fun place(
        key: String,
        uri: String,
        lastModified: Long?,
    ) = locked { recorded(Unit) { dao.place(key, uri, lastModified) } }

    /** 한 줄을 덧붙이고 디스크에 내림. 쓰지 못했거나 폴더가 [limit]를 넘었으면 거짓 */
    suspend fun append(
        draft: Draft,
        line: String,
    ): Boolean =
        locked {
            val used = folder(draft.key).listFiles().orEmpty().sumOf { it.length() }
            if (used + line.length > limit) return@locked false
            try {
                folder(draft.key).mkdirs()
                FileOutputStream(log(draft.key), true).use {
                    it.write("$line\n".toByteArray())
                    it.fd.sync()
                }
            } catch (_: IOException) {
                return@locked false
            }
            recorded(false) {
                dao.put(draft)
                true
            }
        }

    /** 적은 차례대로. 적은 것이 없으면 빈 목록, 읽지 못하면 [IOException] */
    suspend fun read(key: String): List<String> = locked { log(key).takeIf { it.exists() }?.readLines().orEmpty() }

    /** [from]의 기록과 끼워 넣은 PDF의 사본을 [to]에도 둠. [from]은 그대로 둠. 다 베끼지 못하면 [IOException] */
    suspend fun copy(
        from: Draft,
        to: Draft,
    ) = locked {
        val source = folder(from.key)
        val target = folder(to.key)
        try {
            source.copyRecursively(target)
            // 기록은 사본의 자리를 적고 있음
            log(to.key).writeText(log(from.key).readText().replace(source.path, target.path))
            reading { dao.put(to) }
        } catch (e: IOException) {
            target.deleteRecursively()
            throw e
        }
    }

    /** 다른 자리의 보관본을 되살리지 않기로 한 것을 적어 다시 묻지 않게 함. 그 보관본은 그대로 둠 */
    suspend fun refuse(
        key: String,
        fingerprint: String,
        uri: String,
    ) = locked { recorded(Unit) { dao.put(Draft(key, fingerprint, uri, lastModified = null, savedAt = 0)) } }

    /** 앞 [count]줄만 남김. 줄이 가리키는 파일은 그대로 둠 */
    suspend fun cut(
        key: String,
        count: Int,
    ): Unit =
        locked {
            try {
                val log = log(key)
                val kept = log.readLines().take(count)
                val next = File(folder(key), "log.new")
                next.writeText(kept.joinToString("") { "$it\n" })
                next.renameTo(log)
            } catch (_: IOException) {
                // 기록이 없거나 쓸 수 없음. 다음에 되살릴 때 같은 줄에서 다시 멈춤
            }
        }

    /** 끼워 넣을 PDF를 베껴 둘 빈자리. [delete]할 때 함께 지움 */
    suspend fun newFile(key: String): File =
        locked {
            folder(key).mkdirs()
            File(folder(key), "${UUID.randomUUID()}.pdf")
        }

    suspend fun delete(key: String) = locked { forget(key) }

    /** 되살릴 변경이 남지 않은 기록을 비움. 다른 자리의 보관본을 묻지 않도록 이 파일의 줄은 둠 */
    suspend fun empty(key: String) = locked { folder(key).deleteRecursively() }

    /** 보관하지 않은 문서에 끼워 넣은 PDF의 사본처럼 주인 없는 폴더를 지움. 기록을 읽지 못하면 그대로 둠 */
    suspend fun sweep() =
        locked {
            val used = recorded(null) { dao.keys() } ?: return@locked
            for (key in root.list().orEmpty().toSet() - used.toSet() - held.toSet()) folder(key).deleteRecursively()
        }

    /** [uri]에 있던 파일의 보관본을 모두 지움. 끝나지 않은 저장을 이어서 끝내면 그 안에 다 들어 있음 */
    suspend fun deleteAt(uri: String) = locked { recorded(emptyList()) { dao.keysAt(uri) }.forEach { forget(it) } }

    // DB의 줄을 지우지 못해도 글이 든 폴더는 지움. 기록이 없는 줄은 되살릴 것이 없는 것으로 봄
    private suspend fun forget(key: String) {
        recorded(Unit) { dao.delete(key) }
        folder(key).deleteRecursively()
    }

    /** 변경 기록만 지움. 끼워 넣은 PDF의 사본은 열려 있는 문서가 저장에 실패하면 다시 실행할 때 쓰므로 둠 */
    suspend fun deleteLog(key: String) =
        locked {
            recorded(Unit) { dao.delete(key) }
            log(key).delete()
        }

    /** 열려 있는 문서의 것만 빼고 모두 지움 */
    suspend fun deleteAll() =
        locked {
            for (key in recorded(emptyList()) { dao.keys() } + root.list().orEmpty() - held.toSet()) forget(key)
        }

    /** 보관한 문서 수와 폴더 크기 */
    suspend fun kept(): Kept = locked { Kept(root.list().orEmpty().size, root.walkTopDown().filter { it.isFile }.sumOf { it.length() }) }

    private fun folder(key: String) = File(root, key)

    private fun log(key: String) = File(folder(key), "log.jsonl")

    private suspend fun <T> locked(block: suspend () -> T): T = order.withLock { withContext(Dispatchers.IO) { block() } }

    private companion object {
        // 문서마다 200MB(ARCHITECTURE 「주인이 정한 값」)
        const val LIMIT = 200L * 1024 * 1024
    }
}
