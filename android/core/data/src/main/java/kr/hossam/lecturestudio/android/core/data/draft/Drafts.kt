package kr.hossam.lecturestudio.android.core.data.draft

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kr.hossam.lecturestudio.android.core.data.Kept
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 저장하지 않은 변경을 문서마다 `<폴더>/<지문>/log.jsonl`에 한 줄씩 적어 둠(ARCHITECTURE 「임시 보관: 명령 기록」).
 * 끼워 넣은 PDF의 사본도 같은 폴더에 두고 함께 지움. 부른 차례대로 하나씩 처리함
 */
class Drafts(
    private val dao: DraftDao,
    private val root: File,
    private val limit: Long = LIMIT,
) {
    private val order = Mutex()

    // 열려 있는 문서의 지문. 같은 문서를 닫으면서 다시 열면 잠깐 두 번 들어 있음
    private val held = CopyOnWriteArrayList<String>()

    /** 열려 있는 동안 [deleteAll]이 지우지 않게 함. 문서를 닫으면 [release]를 부름 */
    fun hold(fingerprint: String) {
        held += fingerprint
    }

    fun release(fingerprint: String) {
        held -= fingerprint
    }

    suspend fun find(fingerprint: String): Draft? = dao.find(fingerprint)

    /** 한 줄을 덧붙이고 디스크에 내림. 쓰지 못했거나 폴더가 [limit]를 넘었으면 거짓 */
    suspend fun append(
        draft: Draft,
        line: String,
    ): Boolean =
        locked {
            val used = folder(draft.fingerprint).listFiles().orEmpty().sumOf { it.length() }
            if (used + line.length > limit) return@locked false
            try {
                folder(draft.fingerprint).mkdirs()
                FileOutputStream(log(draft.fingerprint), true).use {
                    it.write("$line\n".toByteArray())
                    it.fd.sync()
                }
            } catch (_: IOException) {
                return@locked false
            }
            dao.put(draft)
            true
        }

    /** 적은 차례대로. 읽지 못하면 빈 목록 */
    suspend fun read(fingerprint: String): List<String> =
        locked {
            try {
                log(fingerprint).readLines()
            } catch (_: IOException) {
                emptyList()
            }
        }

    /** 앞 [count]줄만 남김. 줄이 가리키는 파일은 그대로 둠 */
    suspend fun cut(
        fingerprint: String,
        count: Int,
    ): Unit =
        locked {
            try {
                val log = log(fingerprint)
                val kept = log.readLines().take(count)
                val next = File(folder(fingerprint), "log.new")
                next.writeText(kept.joinToString("") { "$it\n" })
                next.renameTo(log)
            } catch (_: IOException) {
                // 기록이 없거나 쓸 수 없음. 다음에 되살릴 때 같은 줄에서 다시 멈춤
            }
        }

    /** 끼워 넣을 PDF를 베껴 둘 빈자리. [delete]할 때 함께 지움 */
    suspend fun newFile(fingerprint: String): File =
        locked {
            folder(fingerprint).mkdirs()
            File(folder(fingerprint), "${UUID.randomUUID()}.pdf")
        }

    suspend fun delete(fingerprint: String) =
        locked {
            dao.delete(fingerprint)
            folder(fingerprint).deleteRecursively()
        }

    /** 변경 기록만 지움. 끼워 넣은 PDF의 사본은 열려 있는 문서가 저장에 실패하면 다시 실행할 때 쓰므로 둠 */
    suspend fun deleteLog(fingerprint: String) =
        locked {
            dao.delete(fingerprint)
            log(fingerprint).delete()
        }

    /** 열려 있는 문서의 것만 빼고 모두 지움 */
    suspend fun deleteAll() =
        locked {
            for (fingerprint in dao.fingerprints() + root.list().orEmpty() - held.toSet()) {
                dao.delete(fingerprint)
                folder(fingerprint).deleteRecursively()
            }
        }

    /** 보관한 문서 수와 폴더 크기 */
    suspend fun kept(): Kept = locked { Kept(root.list().orEmpty().size, root.walkTopDown().filter { it.isFile }.sumOf { it.length() }) }

    private fun folder(fingerprint: String) = File(root, fingerprint)

    private fun log(fingerprint: String) = File(folder(fingerprint), "log.jsonl")

    private suspend fun <T> locked(block: suspend () -> T): T = order.withLock { withContext(Dispatchers.IO) { block() } }

    private companion object {
        // 문서마다 200MB(ARCHITECTURE 「주인이 정한 값」)
        const val LIMIT = 200L * 1024 * 1024
    }
}
