package kr.hossam.lecturestudio.android.core.data.files

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import kr.hossam.lecturestudio.android.core.model.AppError
import kr.hossam.lecturestudio.android.core.model.DocumentKind
import kr.hossam.lecturestudio.android.core.model.Outcome
import kr.hossam.lecturestudio.android.core.model.copyTo
import kr.hossam.lecturestudio.android.core.model.lesson.LessonException
import kr.hossam.lecturestudio.android.core.model.lesson.LessonFiles
import kr.hossam.lecturestudio.android.core.model.lesson.PackedLesson
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.nio.channels.FileChannel

/** 파일에 쓴 결과 */
enum class Written {
    Done,

    /** 첫 바이트를 쓰기 전에 실패해 파일이 그대로임 */
    Untouched,

    /** 쓰다가 실패함 */
    Broken,
}

/** 문서에서 본 다른 자리([DocumentFiles.compare]) */
enum class Place {
    /** 주소만 다른 같은 파일 */
    Same,

    /** 다른 파일이 있음 */
    Other,

    /** 꽂혀 있는 저장소에 그 파일이 없음 */
    Gone,

    /** 지금은 열 수 없음. 없어졌는지, 뽑아 둔 저장소에 그대로 있는지 모름 */
    Unseen,
}

/**
 * 문서 파일 읽기·쓰기는 여기서만 함(ARCHITECTURE 「계층과 의존 방향」).
 * 주소는 다른 앱이나 시스템 창이 준 `content://`와, 폴더 트리나 [direct]로 찾은 실제 파일의 `file://` 둘임.
 * 파일 제공자는 어떤 실행 예외든 던질 수 있으므로 모두 열 수 없는 파일로 봄
 */
class DocumentFiles(
    private val resolver: ContentResolver,
    private val storage: SharedStorage,
) {
    /**
     * `rw`를 먼저 해 보고 안 되면 `r`로 엶. 파일이 없거나 권한이 사라졌으면 [AppError.Lost].
     * [SharedStorage]가 내주지 않는 `file://`과 다른 주소도 [AppError.Lost].
     */
    fun open(uri: Uri): Outcome<OpenedFile> {
        val readWrite = openDescriptor(uri, "rw")
        val descriptor = readWrite ?: openDescriptor(uri, "r") ?: return LOST
        return try {
            Outcome.Ok(describe(uri, descriptor, openedReadWrite = readWrite != null))
        } catch (_: RuntimeException) {
            descriptor.close()
            LOST
        }
    }

    /**
     * 다른 앱이 넘겨준 [uri] 대신 쓸 실제 파일의 주소. 원래 자리에 저장할 수 없는 주소이거나 옆 파일을 읽는 html, 강의 파일, 초안일 때만 찾음.
     * 권한이 없거나, 같은 파일을 찾지 못했거나, 바꿀 까닭이 없으면 null
     */
    fun direct(uri: Uri): Uri? {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT || !storage.granted) return null
        val opened = (open(uri) as? Outcome.Ok)?.value ?: return null
        return opened.use {
            val readsBeside = kind(uri) in setOf(DocumentKind.HTML, DocumentKind.LESSON, DocumentKind.DRAFT)
            if (it.writable && !readsBeside) return null
            storage.locate(uri, it.descriptor) { file -> readsBeside || file.canWrite() }?.let(Uri::fromFile)
        }
    }

    /**
     * 쓸 수 없는 [uri]로 연 문서를 이제 저장할 수 있는 주소와 그 파일을 고친 때. 실제 자리를 찾지 못해도,
     * 「모든 파일에 대한 접근」을 켜면 [uri]에 바로 쓸 수 있게 되기도 함(MediaStore). 없으면 null
     */
    fun saveable(uri: Uri): Pair<Uri, Long?>? {
        val place = direct(uri) ?: uri
        return (open(place) as? Outcome.Ok)?.value?.use { if (it.writable) place to it.lastModified else null }
    }

    /** 실제 자리를 찾았으면 그 주소, 아니면 [uri] 그대로. 주소가 달라도 같은 파일인지 견줄 때 씀 */
    fun real(uri: Uri): Uri {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT || !storage.granted) return uri
        val file = openDescriptor(uri, "r")?.use { storage.locate(uri, it) } ?: return uri
        return Uri.fromFile(file)
    }

    /** [COPY_FOLDER]에 [name]으로 만든 빈 새 파일. 같은 이름이 있으면 번호를 붙임. 만들지 못했으면 null */
    fun newCopy(name: String): Uri? {
        val folder = storage.copyFolder() ?: return resolver.createCopy(name, DocumentKind.of(name).mime)
        return createNumbered(folder, name)?.let(Uri::fromFile)
    }

    /** 내용이 같더라도 [other]가 [uri]와 다른 파일인지. 어느 하나를 열 수 없으면 거짓 */
    fun isOther(
        uri: Uri,
        other: Uri,
    ) = compare(uri, other) == Place.Other

    /** [uri]에 연 파일에서 본 [other] 자리. 내용은 견주지 않음 */
    fun compare(
        uri: Uri,
        other: Uri,
    ): Place {
        if (uri == other) return Place.Same
        val mine = openDescriptor(uri, "r") ?: return Place.Unseen
        return mine.use {
            val theirs = openDescriptor(other, "r")
            when {
                theirs != null -> theirs.use { if (storage.isSame(mine, it) || real(uri) == real(other)) Place.Same else Place.Other }
                storage.fileOf(other)?.exists() == false -> Place.Gone
                else -> Place.Unseen
            }
        }
    }

    /** 어느 화면으로 열지. 이름도 형식도 모르면 PDF로 보고, 여는 쪽이 파일을 찾을 수 없음을 알림 */
    fun kind(uri: Uri): DocumentKind {
        val name =
            try {
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                }
            } catch (_: RuntimeException) {
                null
            } ?: uri.lastPathSegment.orEmpty()
        val mime = resolver.getType(uri)
        // 저장 창에서 확장자를 지우고 저장한 강의는 내용으로 알아봄
        return DocumentKind.known(name, mime) ?: if (isZip(uri)) DocumentKind.LESSON else DocumentKind.PDF
    }

    private fun isZip(uri: Uri): Boolean =
        try {
            openDescriptor(uri, "r")?.use { opened ->
                val head = ByteArray(ZIP_HEAD.size)
                FileInputStream(opened.fileDescriptor).read(head) == head.size && head.contentEquals(ZIP_HEAD)
            } ?: false
        } catch (_: IOException) {
            false
        }

    /** 저장 창에서 [extension]을 지운 이름이면 붙이고 새 주소를 돌려줌. 이름을 바꿀 수 없으면 [uri] 그대로 */
    fun withExtension(
        uri: Uri,
        extension: String,
    ): Uri {
        val name = (open(uri) as? Outcome.Ok)?.value?.use { it.displayName } ?: return uri
        if (name.endsWith(".$extension", ignoreCase = true)) return uri
        return try {
            DocumentsContract.renameDocument(resolver, uri, "$name.$extension") ?: uri
        } catch (_: Exception) {
            // 이름 바꾸기를 받지 않는 문서 제공자. 제공자마다 던지는 예외가 다름
            uri
        }
    }

    /** [file]의 글을 끝까지 읽고 닫음. 읽지 못했거나 너무 크면 null */
    fun readText(file: OpenedFile): String? = readBytes(file, MAX_TEXT_BYTES)?.decodeToString()?.removePrefix("\uFEFF")

    /** [file]을 끝까지 읽고 닫음. 읽지 못했거나 [limit]바이트보다 크면 null */
    fun readBytes(
        file: OpenedFile,
        limit: Long,
    ): ByteArray? =
        try {
            ParcelFileDescriptor.AutoCloseInputStream(file.descriptor).use { input ->
                if (file.descriptor.statSize > limit) null else input.readBytes()
            }
        } catch (_: IOException) {
            null
        }

    /** 폴더 고르기 창에서 고른 [tree] */
    fun folder(tree: Uri): DocumentFolder = TreeFolder(resolver, tree)

    /** 실제 파일 [uri]가 든 폴더. 저장소의 맨 위면 저장소 전체를 읽게 되므로 null */
    fun folderAround(uri: Uri): DocumentFolder? = realFolder(uri)?.let(::RealFolder)

    fun realFolder(uri: Uri): File? =
        storage.fileOf(uri)?.parentFile?.takeUnless { folder -> storage.volumes().any { folder == it.folder } }

    /**
     * 강의 파일 [uri]에 든 파일들. 묶은 것이면 그 안, lesson.json이나 draft.json이면 든 폴더이고 그 폴더를 읽을 수 없으면 사용자가 고른 [picked].
     * 둘 다 없거나 [picked]에 이 파일이 없으면 null. 앞뒤로 옮겨 다니며 읽을 수 없는 제공자의 파일은 [spare]에 베껴 읽음. 읽을 수 없으면 [LessonException]
     */
    fun lesson(
        uri: Uri,
        picked: Uri?,
        spare: File,
    ): LessonFiles? {
        val opened = (open(uri) as? Outcome.Ok)?.value ?: throw LessonException("파일을 열 수 없습니다. 옮겼거나 지웠는지 확인하세요")
        val name = opened.displayName.substringAfterLast('/')
        if (name in LessonFiles.UNPACKED) {
            val text = readBytes(opened, MAX_TEXT_BYTES)
            return (folderAround(uri) ?: picked?.let(::folder)?.takeIf { it.holds(name, text) })?.let(::FolderLesson)
        }
        if (opened.descriptor.statSize >= 0) {
            val input = ParcelFileDescriptor.AutoCloseInputStream(opened.descriptor)
            return packed(input.channel)
        }
        opened.close()
        if (copyInto(spare, uri) == null) throw LessonException("파일을 읽지 못했습니다")
        return packed(FileInputStream(spare).channel)
    }

    private fun DocumentFolder.holds(
        name: String,
        text: ByteArray?,
    ): Boolean =
        try {
            open(listOf(name))?.use { it.readBytes() }?.contentEquals(text) == true
        } catch (_: IOException) {
            false
        }

    private fun packed(channel: FileChannel): LessonFiles =
        try {
            PackedLesson(channel)
        } catch (e: LessonException) {
            channel.close()
            throw e
        }

    /** 엔진에 넘긴 설명자를 닫거나 건드리지 않도록 따로 연 설명자로 [FileFingerprint]를 셈. 열 수 없으면 null */
    fun fingerprint(uri: Uri): String? {
        val descriptor = openDescriptor(uri, "r") ?: return null
        return try {
            FileFingerprint.of(descriptor)
        } catch (_: IOException) {
            null
        }
    }

    /** 열어 둔 [descriptor]의 지문. 닫지 않고 위치도 움직이지 않음. 한 번만 읽을 수 있는 파이프면 null */
    fun fingerprint(descriptor: ParcelFileDescriptor): String? =
        try {
            if (descriptor.statSize < 0) null else FileFingerprint.of(FileInputStream(descriptor.fileDescriptor).channel)
        } catch (_: IOException) {
            null
        }

    /**
     * 영구 권한을 받음. [grantFlags]는 받은 인텐트의 `flags`. 앱의 「파일 열기」 결과는
     * 읽기·쓰기·영구 권한 플래그를 모두 넘김. 영구 권한 플래그가 없으면 받을 수 없으므로 false.
     * 읽기·쓰기가 거부되면 읽기만 받음.
     */
    fun keepAccess(
        uri: Uri,
        grantFlags: Int,
    ): Boolean {
        if (grantFlags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION == 0) return false
        val requested = grantFlags and (READ or WRITE)
        return take(uri, requested) || (requested != READ && take(uri, READ))
    }

    /** 최근 목록에서 빠진 문서의 영구 권한을 돌려줌. 한도(앱마다 512개, Android 10은 128개)에 닿지 않게 함 */
    fun releaseAccess(uri: Uri) {
        val held = resolver.persistedUriPermissions.firstOrNull { it.uri == uri } ?: return
        val flags = (if (held.isReadPermission) READ else 0) or (if (held.isWritePermission) WRITE else 0)
        try {
            resolver.releasePersistableUriPermission(uri, flags)
        } catch (_: SecurityException) {
            // 이미 사라진 권한
        }
    }

    /** [keep]에 없는 폴더의 영구 권한을 돌려줌 */
    fun releaseFolders(keep: List<String>) =
        resolver.persistedUriPermissions
            .map { it.uri }
            .filter { DocumentsContract.isTreeUri(it) && it.toString() !in keep }
            .forEach(::releaseAccess)

    /** 앱을 다시 켜도 열 수 있는지. 최근 목록의 「다시 열려면 파일 열기로 고르세요」 표시에 씀 */
    fun hasKeptAccess(uri: Uri): Boolean =
        uri.scheme == ContentResolver.SCHEME_FILE || resolver.persistedUriPermissions.any { it.uri == uri }

    /**
     * 최근 목록의 「파일을 찾을 수 없음」 판정. 문서 제공자에게 이름·크기를 물어 답이 없거나
     * 권한이 사라졌으면 false. 문서 제공자는 없는 문서를 물으면 null을 돌려줌
     */
    fun reachable(uri: Uri): Boolean {
        if (uri.scheme == ContentResolver.SCHEME_FILE) return storage.fileOf(uri)?.isFile == true
        return try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { it.moveToFirst() } == true
        } catch (_: RuntimeException) {
            false
        }
    }

    /** [uri] 파일의 앞 [keep]바이트 뒤를 [content]로 바꾸고 디스크에 내림 */
    fun write(
        uri: Uri,
        keep: Long,
        content: File,
    ): Written {
        var touched = false
        val done =
            edit(uri) { target ->
                if (target.size() < keep) throw IOException("file shrank before saving")
                FileInputStream(content).channel.use {
                    touched = true
                    target.truncate(keep).position(keep)
                    it.copyTo(target, it.size())
                }
                target.force(true)
                if (target.size() != keep + content.length()) throw IOException("size differs after writing")
            }
        return if (done) {
            Written.Done
        } else if (touched) {
            Written.Broken
        } else {
            Written.Untouched
        }
    }

    fun truncate(
        uri: Uri,
        size: Long,
    ): Boolean =
        edit(uri) {
            it.truncate(size)
            it.force(true)
        }

    /** 열어 둔 [source] 파일의 앞 [count]바이트를 [target]에 씀 */
    fun copyFront(
        source: ParcelFileDescriptor,
        count: Long,
        target: Uri,
    ): Boolean =
        edit(target) {
            // 부른 쪽이 닫으므로 스트림을 닫지 않음
            val front = FileInputStream(source.fileDescriptor).channel
            front.position(0)
            front.copyTo(it, count)
        }

    /** [uri] 파일을 앱 안의 [target]에 베끼고 이름을 돌려줌. 읽지 못했으면 null */
    fun copyInto(
        target: File,
        uri: Uri,
    ): String? {
        val source = (open(uri) as? Outcome.Ok)?.value ?: return null
        return try {
            source.use { file ->
                FileOutputStream(target).use { FileInputStream(file.descriptor.fileDescriptor).copyTo(it) }
            }
            source.displayName
        } catch (_: IOException) {
            null
        }
    }

    /**
     * [uri] 파일의 [keep]바이트 뒤가 [content]의 앞부분과 같은지(쓰다 만 저장인지).
     * [content]가 없거나 다르면 거짓, [uri]를 열 수 없으면 null
     */
    fun startsWithin(
        uri: Uri,
        keep: Long,
        content: File,
    ): Boolean? {
        val descriptor = openDescriptor(uri, "r") ?: return null
        return try {
            ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { written ->
                val size = written.channel.size() - keep
                if (!content.exists() || size !in 0..content.length()) return false
                written.channel.position(keep)
                val left = written.buffered()
                content.inputStream().buffered().use { expected ->
                    generateSequence { left.read().takeIf { it >= 0 } }.all { it == expected.read() }
                }
            }
        } catch (_: IOException) {
            null
        }
    }

    /** 저장 창에서 막 만든 파일처럼 비어 있는지. 크기를 모르면 거짓 */
    fun isEmpty(uri: Uri): Boolean = openDescriptor(uri, "r")?.use { it.statSize == 0L } ?: false

    /** 만들다 만 새 파일을 지움. 지우지 못해도 그대로 둠 */
    fun delete(uri: Uri) {
        try {
            when {
                uri.scheme == ContentResolver.SCHEME_FILE -> storage.fileOf(uri)?.delete()
                uri.authority == MediaStore.AUTHORITY -> resolver.delete(uri, null, null)
                else -> DocumentsContract.deleteDocument(resolver, uri)
            }
        } catch (_: Exception) {
            // 지우기를 받지 않는 문서 제공자. 제공자마다 던지는 예외가 다름
        }
    }

    private fun edit(
        uri: Uri,
        block: (FileChannel) -> Unit,
    ): Boolean {
        val descriptor = openDescriptor(uri, "rw") ?: return false
        return try {
            ParcelFileDescriptor.AutoCloseOutputStream(descriptor).use { block(it.channel) }
            storage.fileOf(uri)?.let(storage::scan)
            true
        } catch (_: IOException) {
            false
        }
    }

    private fun take(
        uri: Uri,
        flags: Int,
    ): Boolean =
        try {
            resolver.takePersistableUriPermission(uri, flags)
            true
        } catch (_: SecurityException) {
            false
        }

    private fun openDescriptor(
        uri: Uri,
        mode: String,
    ): ParcelFileDescriptor? =
        try {
            when (uri.scheme) {
                ContentResolver.SCHEME_CONTENT -> resolver.openFileDescriptor(uri, mode)
                // 없는 파일을 rw로 열면 새로 생기므로 있는지 먼저 봄
                else ->
                    storage
                        .fileOf(
                            uri,
                        )?.takeIf { it.isFile }
                        ?.let { ParcelFileDescriptor.open(it, ParcelFileDescriptor.parseMode(mode)) }
            }
        } catch (_: RuntimeException) {
            null
        } catch (_: FileNotFoundException) {
            null
        }

    private fun describe(
        uri: Uri,
        descriptor: ParcelFileDescriptor,
        openedReadWrite: Boolean,
    ): OpenedFile {
        storage.fileOf(uri)?.let {
            // 강의 폴더마다 이름이 같으므로 폴더를 함께 보임
            val name = if (it.name in LessonFiles.UNPACKED) "${it.parentFile?.name}/${it.name}" else it.name
            return OpenedFile(uri, descriptor, openedReadWrite, name, descriptor.statSize, it.lastModified())
        }
        var name: String? = null
        var size: Long? = null
        var lastModified: Long? = null
        var flags: Int? = null
        // 문서 제공자가 아닌 곳(FileProvider 등)은 모르는 열 이름을 받지 않을 수 있어 projection을 비움
        resolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                fun index(column: String) = cursor.getColumnIndex(column).takeIf { it >= 0 && !cursor.isNull(it) }
                name = index(OpenableColumns.DISPLAY_NAME)?.let(cursor::getString)
                size = index(OpenableColumns.SIZE)?.let(cursor::getLong)
                lastModified = index(DocumentsContract.Document.COLUMN_LAST_MODIFIED)?.let(cursor::getLong)
                flags = index(DocumentsContract.Document.COLUMN_FLAGS)?.let(cursor::getInt)
            }
        }
        return OpenedFile(
            uri = uri,
            descriptor = descriptor,
            // MediaStore는 COLUMN_FLAGS를 주지 않고, 쓸 수 없는 파일은 rw로 열어 주지 않음
            writable = if (uri.authority == MediaStore.AUTHORITY) openedReadWrite else isWritable(openedReadWrite, flags),
            displayName = name ?: uri.lastPathSegment.orEmpty(),
            // 막 만든 사본은 MediaStore에 적힌 크기가 아직 0일 수 있음
            size = size?.takeIf { it > 0 } ?: descriptor.statSize,
            lastModified = lastModified,
        )
    }

    private companion object {
        const val READ = Intent.FLAG_GRANT_READ_URI_PERMISSION
        const val WRITE = Intent.FLAG_GRANT_WRITE_URI_PERMISSION

        /** 이보다 큰 글은 웹뷰에 넘기다 메모리가 모자랄 수 있음 */
        const val MAX_TEXT_BYTES = 20L * 1024 * 1024
        val ZIP_HEAD = byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 3, 4)
        val LOST = Outcome.Failed(AppError.Lost)
    }
}

/**
 * `rw`로 열리고 `COLUMN_FLAGS`에 `FLAG_SUPPORTS_WRITE`가 있어야 쓸 수 있는 파일.
 * `DocumentFile.canWrite()`는 지우기 권한만 있어도 참이라 쓰지 않음.
 */
internal fun isWritable(
    openedReadWrite: Boolean,
    flags: Int?,
): Boolean = openedReadWrite && flags != null && flags and DocumentsContract.Document.FLAG_SUPPORTS_WRITE != 0
