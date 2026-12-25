package kr.hossam.lecturestudio.android.core.data.files

import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.IOException

/** 원래 자리에 쓸 수 없는 문서의 사본을 두는 폴더(내장 저장공간 안의 경로) */
val COPY_FOLDER = "${Environment.DIRECTORY_DOCUMENTS}/Hossam Lecture Studio"

/** 그 폴더의 이름 */
val LECTURES_FOLDER = COPY_FOLDER.substringAfterLast('/')

/** [folder]에 [name]으로 빈 파일을 만듦. 같은 이름이 있으면 번호를 붙임. 만들지 못했으면 null */
internal fun createNumbered(
    folder: File,
    name: String,
): File? =
    try {
        folder.mkdirs()
        val safe = fileName(name)
        // createNewFile은 이미 있으면 거짓이라 있는 파일을 덮지 않음
        (0..MAX_COPIES).asSequence().map { File(folder, numbered(safe, it)) }.firstOrNull { it.createNewFile() }
    } catch (_: IOException) {
        null
    }

/** 권한 없이도 되는 길. MediaStore가 같은 이름에 번호를 붙이고, 앱이 만든 파일이라 다음에도 쓸 수 있음 */
internal fun ContentResolver.createCopy(
    name: String,
    mime: String,
): Uri? {
    val values =
        ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName(name))
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, COPY_FOLDER)
        }
    return try {
        val uri = insert(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
        // 줄만 만드는 판이 있으므로 파일도 만들어 둠
        uri?.also { openOutputStream(it, "w")?.close() }
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: IllegalStateException) {
        null
    } catch (_: SecurityException) {
        null
    }
}

/** 「강의노트.pdf」의 [count]번째 이름: 「강의노트 (1).pdf」. 0이면 그대로 */
internal fun numbered(
    name: String,
    count: Int,
): String {
    if (count == 0) return name
    val extension = name.substringAfterLast('.', "")
    return if (extension.isEmpty()) "$name ($count)" else "${name.dropLast(extension.length + 1)} ($count).$extension"
}

/** 다른 앱이 준 이름에서 경로로 읽히거나 저장소가 받지 않는 글자를 바꿈. 숨김 파일이 되지 않게 앞의 점도 바꿈 */
internal fun fileName(name: String): String = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]|^\\."), "_").ifBlank { "_" }

private const val MAX_COPIES = 9999
