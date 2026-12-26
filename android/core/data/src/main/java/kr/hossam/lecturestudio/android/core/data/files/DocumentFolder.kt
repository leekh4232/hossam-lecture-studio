package kr.hossam.lecturestudio.android.core.data.files

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import kr.hossam.lecturestudio.android.core.model.named
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap

/** 문서가 옆 파일을 읽을 수 있는 폴더. 어떤 경로로도 이 폴더 밖으로 나갈 수 없음. 여러 스레드에서 불러도 됨 */
interface DocumentFolder {
    /** 폴더의 이름. 모르면 빈 글 */
    val name: String get() = ""

    /** 폴더에서 [path]를 따라간 파일. 한글을 모으거나 풀어 적은 이름도 찾음. 없거나 읽을 수 없으면 null */
    fun open(path: List<String>): InputStream?

    /** [path]를 따라가면 심볼릭 링크로 폴더 밖에 나가는지. 문서 제공자는 링크를 알려 주지 않으므로 모르면 거짓 */
    fun leadsOut(path: List<String>): Boolean = false

    /** 안에 든 파일의 경로 모두. 읽지 못했거나 알 수 없는 폴더면 [IOException] */
    fun list(): List<List<String>> = throw IOException("cannot list the folder")

    /** 안에 든 파일을 하나씩 찾아 내려감. 이름이 [skips]인 파일과 폴더, 심볼릭 링크는 뺌. 읽지 못하면 [IOException] */
    fun files(skips: (String) -> Boolean): Sequence<FolderFile> = throw IOException("cannot list the folder")
}

/** 폴더 안의 파일 하나 */
class FolderFile(
    val path: List<String>,
    val size: Long,
)

/** 사용자가 폴더 고르기 창에서 고른 폴더([tree]). 이름을 한 단계씩 찾아 내려감. 폴더마다 목록을 한 번만 읽어 둠 */
internal class TreeFolder(
    private val resolver: ContentResolver,
    private val tree: Uri,
) : DocumentFolder {
    private class Child(
        val id: String,
        val isFolder: Boolean,
        val size: Long,
    )

    private val top = DocumentsContract.getTreeDocumentId(tree)

    // 폴더의 문서 id마다 그 안의 이름과 문서
    private val listed = ConcurrentHashMap<String, Map<String, Child>>()

    override val name: String
        get() =
            try {
                val columns = arrayOf(Document.COLUMN_DISPLAY_NAME)
                resolver.query(DocumentsContract.buildDocumentUriUsingTree(tree, top), columns, null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                }
            } catch (_: Exception) {
                null
            }.orEmpty()

    override fun open(path: List<String>): InputStream? =
        try {
            val file = path.fold(top) { folder, name -> children(folder).named(name)?.id ?: return null }
            resolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, file))
        } catch (_: Exception) {
            // 권한이 사라졌거나 파일이 아니라 폴더임. 제공자마다 던지는 예외가 다름
            null
        }

    override fun list(): List<List<String>> = files { false }.map { it.path }.toList()

    override fun files(skips: (String) -> Boolean): Sequence<FolderFile> = filesIn(top, emptyList(), skips)

    private fun filesIn(
        folder: String,
        path: List<String>,
        skips: (String) -> Boolean,
    ): Sequence<FolderFile> =
        sequence {
            val inside =
                try {
                    children(folder)
                } catch (e: Exception) {
                    // 권한이 사라졌음. 제공자마다 던지는 예외가 다름
                    throw IOException("cannot list the folder", e)
                }
            for ((name, child) in inside) {
                when {
                    skips(name) -> Unit
                    child.isFolder -> yieldAll(filesIn(child.id, path + name, skips))
                    else -> yield(FolderFile(path + name, child.size))
                }
            }
        }

    private fun children(folder: String): Map<String, Child> =
        listed.computeIfAbsent(folder) {
            val columns =
                arrayOf(Document.COLUMN_DISPLAY_NAME, Document.COLUMN_DOCUMENT_ID, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE)
            buildMap {
                resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, folder), columns, null, null, null)?.use {
                    while (it.moveToNext()) {
                        put(it.getString(0), Child(it.getString(1), it.getString(2) == Document.MIME_TYPE_DIR, it.getLong(3)))
                    }
                }
            }
        }
}

/** 실제 파일로 연 문서가 든 폴더 [root](심볼릭 링크를 푼 것) */
internal class RealFolder(
    private val root: File,
) : DocumentFolder {
    override val name: String get() = root.name

    override fun open(path: List<String>): InputStream? =
        try {
            file(path)?.let(::FileInputStream)
        } catch (_: IOException) {
            null
        }

    /** [path]를 따라간 실제 파일. 폴더 밖이거나 없으면 null */
    fun file(path: List<String>): File? {
        // 주소의 %2F를 푼 조각에는 /가 들어 있을 수 있음
        if (path.any { it.isEmpty() || it == "." || it == ".." || '/' in it }) return null
        return try {
            // 심볼릭 링크가 폴더 밖을 가리키면 내주지 않음
            follow(path).takeIf { it.startsWith(root) && it.isFile }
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

    override fun list(): List<List<String>> =
        root
            .walkTopDown()
            .onFail { _, e -> throw e }
            .filter { it.isFile }
            .map { it.relativeTo(root).path.split('/') }
            // 폴더 밖을 가리키는 링크는 읽지 않음
            .filterNot(::leadsOut)
            .toList()

    override fun files(skips: (String) -> Boolean): Sequence<FolderFile> =
        root
            .walkTopDown()
            .onEnter { it == root || !(skips(it.name) || Files.isSymbolicLink(it.toPath())) }
            .onFail { _, e -> throw e }
            .filter { it.isFile && !skips(it.name) && !Files.isSymbolicLink(it.toPath()) }
            .map { FolderFile(it.relativeTo(root).path.split('/'), it.length()) }

    private fun follow(path: List<String>) = path.fold(root, ::inside).canonicalFile

    private fun inside(
        folder: File,
        name: String,
    ): File {
        val file = File(folder, name)
        if (file.exists()) return file
        return folder.listFiles()?.associateBy { it.name }?.named(name) ?: file
    }
}
