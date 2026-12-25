package kr.hossam.lecturestudio.android.core.data.files

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

/** 문서가 옆 파일을 읽을 수 있는 폴더. 어떤 경로로도 이 폴더 밖으로 나갈 수 없음. 여러 스레드에서 불러도 됨 */
interface DocumentFolder {
    /** 폴더에서 [path]를 따라간 파일. 없거나 읽을 수 없으면 null */
    fun open(path: List<String>): InputStream?

    /** [path]를 따라가면 심볼릭 링크로 폴더 밖에 나가는지. 문서 제공자는 링크를 알려 주지 않으므로 모르면 거짓 */
    fun leadsOut(path: List<String>): Boolean = false
}

/** 사용자가 폴더 고르기 창에서 고른 폴더([tree]). 이름을 한 단계씩 찾아 내려감. 폴더마다 목록을 한 번만 읽어 둠 */
internal class TreeFolder(
    private val resolver: ContentResolver,
    private val tree: Uri,
) : DocumentFolder {
    // 폴더의 문서 id마다 그 안의 이름과 문서 id
    private val listed = ConcurrentHashMap<String, Map<String, String>>()

    override fun open(path: List<String>): InputStream? =
        try {
            val file = path.fold(DocumentsContract.getTreeDocumentId(tree)) { folder, name -> children(folder)[name] ?: return null }
            resolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, file))
        } catch (_: Exception) {
            // 권한이 사라졌거나 파일이 아니라 폴더임. 제공자마다 던지는 예외가 다름
            null
        }

    private fun children(folder: String): Map<String, String> =
        listed.computeIfAbsent(folder) {
            val columns = arrayOf(Document.COLUMN_DISPLAY_NAME, Document.COLUMN_DOCUMENT_ID)
            buildMap {
                resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, folder), columns, null, null, null)?.use {
                    while (it.moveToNext()) put(it.getString(0), it.getString(1))
                }
            }
        }
}

/** 실제 파일로 연 문서가 든 폴더 [root](심볼릭 링크를 푼 것) */
internal class RealFolder(
    private val root: File,
) : DocumentFolder {
    override fun open(path: List<String>): InputStream? {
        // 주소의 %2F를 푼 조각에는 /가 들어 있을 수 있음
        if (path.any { it.isEmpty() || it == "." || it == ".." || '/' in it }) return null
        return try {
            // 심볼릭 링크가 폴더 밖을 가리키면 내주지 않음
            val file = follow(path)
            if (file.startsWith(root) && file.isFile) FileInputStream(file) else null
        } catch (_: IOException) {
            null
        }
    }

    override fun leadsOut(path: List<String>): Boolean =
        try {
            !follow(path).startsWith(root)
        } catch (_: IOException) {
            false
        }

    private fun follow(path: List<String>) = File(root, path.joinToString("/")).canonicalFile
}
