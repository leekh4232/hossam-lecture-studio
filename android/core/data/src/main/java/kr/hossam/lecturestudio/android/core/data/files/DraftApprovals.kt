package kr.hossam.lecturestudio.android.core.data.files

import android.net.Uri
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kr.hossam.lecturestudio.android.core.model.lesson.LessonException
import kr.hossam.lecturestudio.android.core.model.lesson.LessonFiles
import kr.hossam.lecturestudio.android.core.model.lesson.lessonPath
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

// 초안의 승인(docs/DRAFT.md 「승인」, PC판 desktop/src-tauri/src/lesson/approve.rs를 옮김).
// 강의 폴더에 적으면 AI나 다른 프로그램이 지어낼 수 있으므로 앱의 자료 자리에만 적음

/** 사용자의 승인. [draft]는 승인한 draft.json의 글, [files]는 문서의 봉인 */
class DraftApproval(
    /** 승인한 때(1970년부터 ms) */
    val at: Long,
    val draft: String,
    val files: String,
)

class DraftStanding(
    /** 지금 문서의 봉인. 문서가 없거나 읽을 수 없으면 null이고, 읽을 수 없는 까닭은 [wrong] */
    val files: String?,
    val wrong: String?,
    val approval: DraftApproval?,
    /** 음성이나 강의를 만들었는지 */
    val voiced: Boolean,
)

/** 승인을 [kept] 폴더에 적어 둠. 실제 파일로 연 초안만 다룸([has]) */
class DraftApprovals(
    private val documents: DocumentFiles,
    private val kept: File,
) {
    /** 저장하고 승인할 수 있는 초안인지. 폴더 고르기로 연 것은 바꿔 넣지도, 심볼릭 링크를 가려내지도 못함 */
    fun has(uri: Uri): Boolean = documents.realFolder(uri) != null

    /** 읽지 못하면 [IOException] */
    fun standing(uri: Uri): DraftStanding {
        val folder = folderOf(uri)
        var wrong: String? = null
        val files =
            documentIn(textIn(folder))?.let { document ->
                try {
                    seal(folder, document)
                } catch (e: LessonException) {
                    wrong = e.message
                    null
                }
            }
        val voiced = File(folder, LessonFiles.LESSON).isFile || File(folder, AUDIO).isDirectory
        return DraftStanding(files, wrong, approvalOf(folder), voiced)
    }

    /**
     * 화면에 보인 그대로일 때만 승인을 적음. [text]는 보인 draft.json의 글, [files]는 그때 문서의 봉인. 그 뒤에 바뀌었으면 거짓.
     * 적지 못하면 까닭을 던짐
     */
    fun approve(
        uri: Uri,
        text: String,
        files: String,
        now: Long,
    ): Boolean {
        val folder = folderOf(uri)
        val document = documentIn(text) ?: throw LessonException("document(보여 줄 문서)가 없습니다")
        if (textIn(folder) != text || seal(folder, document) != files) return false
        val approval =
            buildJsonObject {
                put("path", pathOf(folder))
                put("at", now)
                put("draft", text)
                put("files", files)
            }
        try {
            kept.mkdirs()
            val fresh = File(kept, ".new")
            FileOutputStream(fresh).use {
                it.write(approval.toString().encodeToByteArray())
                it.fd.sync()
            }
            Files.move(fresh.toPath(), fileFor(folder).toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (e: IOException) {
            throw LessonException("승인을 적어 두지 못했습니다: ${e.message}")
        }
        return true
    }

    /** 초안의 글과, 문서의 파일들을 크기와 고친 때만으로 가려낸 것. 연 동안 바뀌었는지 자주 볼 때 씀. 초안이 잠깐 없으면 [IOException] */
    fun glance(uri: Uri): Pair<String, String> {
        val folder = folderOf(uri)
        val text = textIn(folder)
        val parts =
            try {
                documentIn(text)?.let { partsOf(folder, it) }.orEmpty()
            } catch (_: LessonException) {
                // 없는 문서는 검사가 알림
                emptyList()
            }
        return text to parts.joinToString("\n") { (name, file) -> "$name ${file.length()} ${file.lastModified()}" }
    }

    private fun folderOf(uri: Uri) = documents.realFolder(uri) ?: throw IOException("not a real folder")

    private fun textIn(folder: File) = File(folder, LessonFiles.DRAFT).readText()

    private fun documentIn(text: String): String? =
        try {
            (Json.parseToJsonElement(text.removePrefix("\uFEFF")).jsonObject["document"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

    private fun pathOf(folder: File) = File(folder, LessonFiles.DRAFT).path

    private fun fileFor(folder: File) = File(kept, "${hashOf(pathOf(folder).encodeToByteArray())}.json")

    private fun approvalOf(folder: File): DraftApproval? =
        try {
            val said = Json.parseToJsonElement(fileFor(folder).readText()).jsonObject
            val text = { name: String -> said[name]!!.jsonPrimitive.contentOrNull!! }
            DraftApproval(said["at"]!!.jsonPrimitive.longOrNull!!, text("draft"), text("files")).takeIf { text("path") == pathOf(folder) }
        } catch (_: Exception) {
            // 승인한 적이 없거나 읽을 수 없는 기록. 어느 쪽이든 승인되지 않은 것임
            null
        }

    private companion object {
        const val AUDIO = "audio"
    }
}

/** 초안으로 만드는 것과 앱이 남기는 것. 바뀌어도 승인이 풀리지 않음 */
private val MADE =
    setOf(LessonFiles.DRAFT, LessonFiles.DRAFT_BEFORE, LessonFiles.LESSON, LessonFiles.BEFORE, "audio", "recording")

private fun isLeftOut(name: String) = name.startsWith('.') || name == "node_modules" || name.endsWith(".lecture", ignoreCase = true)

/** 문서를 이루는 파일들과 폴더 안의 이름. PDF는 그 파일 하나이고, 다른 문서는 부를 수 있는 옆 파일까지. 심볼릭 링크는 따라가지 않음 */
private fun partsOf(
    folder: File,
    document: String,
): List<Pair<String, File>> {
    val real = RealFolder(folder)
    val file = real.file(lessonPath(document)) ?: throw LessonException("파일이 없습니다: $document")
    val itself = "" to file
    if (file.extension.equals("pdf", ignoreCase = true)) return listOf(itself)
    val all = mutableListOf(itself)
    var size = file.length()
    val folders = ArrayDeque(listOf(folder))
    while (folders.isNotEmpty()) {
        val top = folders.removeLast()
        val inside = top.listFiles() ?: throw LessonException("강의 폴더를 읽지 못했습니다: ${top.name}")
        for (each in inside) {
            if (isLeftOut(each.name) || top == folder && each.name in MADE) continue
            val isLink = Files.isSymbolicLink(each.toPath())
            if (each.isDirectory && !isLink) {
                folders += each
                continue
            }
            if (!isLink) size += each.length()
            if (all.size > LessonFiles.MOST_FILES || size > LessonFiles.MOST_BYTES) {
                throw LessonException("강의 폴더에 파일이 ${LessonFiles.MOST_FILES}개나 2GB를 넘어 승인할 수 없습니다. 강의에 쓰는 파일만 남기세요")
            }
            all += each.relativeTo(folder).path to each
        }
    }
    return all.sortedBy { it.first }
}

/** 문서를 이루는 파일들의 이름과 내용을 한 값으로 묶음 */
private fun seal(
    folder: File,
    document: String,
): String {
    val all = MessageDigest.getInstance(SHA)
    for ((name, file) in partsOf(folder, document)) {
        val (kind, hash) =
            try {
                if (Files.isSymbolicLink(file.toPath())) {
                    "link" to hashOf(Files.readSymbolicLink(file.toPath()).toString().encodeToByteArray())
                } else {
                    "file" to hashOf(file)
                }
            } catch (e: IOException) {
                throw LessonException("파일을 읽지 못했습니다: $name (${e.message})")
            }
        // 이름의 길이를 함께 넣어, 다른 폴더가 같은 글로 이어지지 않게 함
        all.update("$kind ${name.encodeToByteArray().size} $name $hash ".encodeToByteArray())
    }
    return all.digest().toHexString()
}

private const val SHA = "SHA-256"

private fun hashOf(bytes: ByteArray) = MessageDigest.getInstance(SHA).digest(bytes).toHexString()

private fun hashOf(file: File): String {
    val digest = MessageDigest.getInstance(SHA)
    file.inputStream().use { from ->
        val part = ByteArray(64 * 1024)
        while (true) {
            val count = from.read(part)
            if (count < 0) break
            digest.update(part, 0, count)
        }
    }
    return digest.digest().toHexString()
}
