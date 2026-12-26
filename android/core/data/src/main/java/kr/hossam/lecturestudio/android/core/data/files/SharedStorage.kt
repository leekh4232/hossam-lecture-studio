package kr.hossam.lecturestudio.android.core.data.files

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.Settings
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructStat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kr.hossam.lecturestudio.android.core.model.DocumentKind
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes

/** 내장 저장공간, SD 카드, USB 하나. [label]은 안드로이드가 붙인 이름 */
data class StorageVolume(
    val label: String,
    val folder: File,
)

/** 폴더 안의 폴더나, 앱이 여는 형식의 파일 */
data class StorageEntry(
    val file: File,
    val isFolder: Boolean,
    val size: Long,
    val modifiedAt: Long,
)

/**
 * 「모든 파일에 대한 접근」을 허락받았을 때 쓰는 공유 저장소의 실제 파일.
 * 허락받지 않았거나, 공유 저장소 밖이거나, 다른 앱의 자료 폴더(`Android`)면 어느 함수도 파일을 내주지 않음.
 * 앱이 스스로 만드는 [lectures]만 허락 없이도 내줌
 */
class SharedStorage internal constructor(
    private val context: Context,
    private val isGranted: () -> Boolean,
    private val readVolumes: () -> List<StorageVolume>,
) {
    constructor(context: Context) : this(context, ::managesAllFiles, { mountedVolumes(context) })

    /** 안드로이드 10에는 이 권한이 없음 */
    val supported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
    val granted get() = isGranted()

    /**
     * 수업을 저장한 강의가 있는 폴더. 아직 없을 수 있음. 안드로이드 11부터는 허락 없이도 앱이 만든 파일을 읽고 고칠 수 있음.
     * 안드로이드 10은 공유 저장소의 폴더에 쓰지 못하므로 앱을 지우면 함께 사라지는 자리임
     */
    val lectures: File by lazy {
        val shared = Environment.getExternalStorageDirectory().resolve(COPY_FOLDER)
        val folder = if (supported) shared else (context.getExternalFilesDir(null) ?: context.filesDir).resolve(shared.name)
        folder.canonicalFile
    }

    /** 첫 번째가 내장 저장공간. 허락받지 않았으면 비어 있음 */
    fun volumes(): List<StorageVolume> = if (granted) readVolumes() else emptyList()

    /** 이 앱의 권한을 켜는 시스템 화면 */
    fun settingsIntent(): Intent {
        val ours = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}"))
        // 앱 하나의 화면이 없는 기기에서는 앱 목록을 엶
        return if (ours.resolveActivity(context.packageManager) !=
            null
        ) {
            ours
        } else {
            Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
        }
    }

    /** 원래 자리에 쓸 수 없는 문서의 사본을 두는 폴더. 아직 없을 수 있음. 허락받지 않았으면 null */
    fun copyFolder(): File? = volumes().firstOrNull()?.folder?.resolve(COPY_FOLDER)

    /** [path]의 심볼릭 링크를 푼 파일이나 폴더. 내줄 수 없는 자리면 null. 있는지는 보지 않음 */
    fun resolve(path: String): File? {
        val file =
            try {
                File(path).canonicalFile
            } catch (_: IOException) {
                return null
            }
        return file.takeIf { it.startsWith(lectures) || volumes().any { volume -> isShared(it, volume.folder) } }
    }

    /** `file://` 주소의 파일. 다른 주소거나 내줄 수 없는 자리면 null */
    internal fun fileOf(uri: Uri): File? = if (uri.scheme == ContentResolver.SCHEME_FILE) uri.path?.let(::resolve) else null

    /** [folder] 안의 폴더와 열 수 있는 파일. 숨김 파일은 뺌. 읽지 못했으면 null */
    suspend fun list(folder: File): List<StorageEntry>? =
        withContext(Dispatchers.IO) {
            val shared = resolve(folder.path) ?: return@withContext null
            val isTop = volumes().any { it.folder == shared }
            shared.list()?.mapNotNull { name ->
                // 파일이 많은 폴더를 읽다가 다른 폴더로 가면 멈춤
                ensureActive()
                if (name.startsWith(".") || (isTop && name.equals(APP_DATA, ignoreCase = true))) null else entry(File(shared, name))
            }
        }

    /** 고른 파일을 시스템의 파일 목록에도 반영함 */
    internal fun scan(file: File) = MediaScannerConnection.scanFile(context, arrayOf(file.path), null, null)

    /**
     * 다른 앱이 [uri]로 넘겨준 파일 [descriptor]의 실제 자리. 확인할 수 있는 길에서 나온 자리만 보고 이름으로 짐작하지 않음.
     * 같은 파일인지 확인하지 못했거나 하나로 정해지지 않으면 null. [usable]이 아닌 자리는 내용을 견주지 않고 뺌
     */
    internal fun locate(
        uri: Uri,
        descriptor: ParcelFileDescriptor,
        usable: (File) -> Boolean = { true },
    ): File? {
        val found =
            listOfNotNull(linkOf(descriptor), pathOf(uri))
                .mapNotNull { resolve(sharedPath(it)) }
                .distinct()
                .filter { it.isFile && usable(it) }
        return found.firstOrNull { isSameNode(descriptor, it) } ?: found.filter { hasSameContent(descriptor, it) }.singleOrNull()
    }

    /** 연 두 파일이 같은 파일인지. 저장소를 거치는 길이 다르면 inode가 다르게 보이므로 자리도 봄. 내용은 견주지 않음 */
    internal fun isSame(
        a: ParcelFileDescriptor,
        b: ParcelFileDescriptor,
    ): Boolean {
        val place = linkOf(a)?.let(::sharedPath)
        return isSameNode(a, b) || (place?.startsWith("/storage/") == true && place == linkOf(b)?.let(::sharedPath))
    }

    private fun linkOf(descriptor: ParcelFileDescriptor): String? =
        try {
            Os.readlink("/proc/self/fd/${descriptor.fd}")
        } catch (_: ErrnoException) {
            null
        }

    /** 시스템 문서 제공자의 문서 ID나 MediaStore에 적힌 경로 */
    private fun pathOf(uri: Uri): String? {
        if (uri.authority == MediaStore.AUTHORITY) return mediaPath(uri)
        val id =
            try {
                DocumentsContract.getDocumentId(uri)
            } catch (_: IllegalArgumentException) {
                return null
            }
        return when (val place = placeOfDocument(uri.authority, id)) {
            is DocumentPlace.InVolume -> File(folderOf(place.volume), place.path).path
            is DocumentPlace.AtPath -> place.path
            is DocumentPlace.InMedia -> mediaPath(ContentUris.withAppendedId(MediaStore.Files.getContentUri("external"), place.id))
            null -> null
        }
    }

    private fun folderOf(volume: String): File {
        val primary = Environment.getExternalStorageDirectory()
        return when (volume) {
            "primary" -> primary
            "home" -> File(primary, Environment.DIRECTORY_DOCUMENTS)
            else -> File("/storage", volume)
        }
    }

    // 다른 길이 없어 _data를 읽음. 읽은 경로는 같은 파일인지 확인한 뒤에만 씀
    @Suppress("DEPRECATION")
    private fun mediaPath(uri: Uri): String? =
        try {
            context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        } catch (_: RuntimeException) {
            // 제공자마다 던지는 예외가 다름
            null
        }

    private companion object {
        fun managesAllFiles() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()

        fun mountedVolumes(context: Context): List<StorageVolume> {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return emptyList()
            return context
                .getSystemService(StorageManager::class.java)
                .storageVolumes
                .sortedByDescending { it.isPrimary }
                .mapNotNull { volume -> volume.directory?.let { StorageVolume(volume.getDescription(context), it.canonicalFile) } }
        }
    }
}

/** 볼륨 맨 위의 이 폴더에는 다른 앱의 자료가 있음 */
private const val APP_DATA = "Android"

/** 심볼릭 링크를 푼 [file]이 [volume] 안이고 다른 앱의 자료 폴더가 아닌지 */
internal fun isShared(
    file: File,
    volume: File,
): Boolean =
    file.startsWith(volume) &&
        !file
            .relativeTo(volume)
            .path
            .substringBefore(File.separatorChar)
            .equals(APP_DATA, ignoreCase = true)

/** 시스템이 안에서 쓰는 저장소 경로를 앱이 보는 경로로 바꿈. 파일 제공자가 연 파일은 안쪽 경로로 보일 수 있음 */
internal fun sharedPath(path: String): String =
    path
        .replaceFirst(Regex("^/(?:data/media|$VIEWS/emulated)/(\\d+)/"), "/storage/emulated/$1/")
        .replaceFirst(Regex("^/(?:mnt/media_rw|$VIEWS)/([0-9A-F]{4}-[0-9A-F]{4})/"), "/storage/$1/")

/** 앱마다 다르게 보이는 저장소가 붙는 자리 */
private const val VIEWS = "mnt/(?:user|pass_through|installer|androidwritable|runtime)/\\w+"

/** 시스템 문서 제공자의 문서 ID가 가리키는 자리 */
internal sealed interface DocumentPlace {
    data class InVolume(
        val volume: String,
        val path: String,
    ) : DocumentPlace

    data class AtPath(
        val path: String,
    ) : DocumentPlace

    data class InMedia(
        val id: Long,
    ) : DocumentPlace
}

internal fun placeOfDocument(
    authority: String?,
    id: String,
): DocumentPlace? {
    val kind = id.substringBefore(':', "")
    val rest = id.substringAfter(':')
    return when (authority) {
        "com.android.externalstorage.documents" -> if (kind.isEmpty()) null else DocumentPlace.InVolume(kind, rest)
        "com.android.providers.downloads.documents" ->
            when (kind) {
                "raw" -> DocumentPlace.AtPath(rest)
                "msf" -> rest.toLongOrNull()?.let(DocumentPlace::InMedia)
                else -> null
            }
        "com.android.providers.media.documents" -> rest.toLongOrNull()?.let(DocumentPlace::InMedia)
        else -> null
    }
}

private fun isSameNode(
    descriptor: ParcelFileDescriptor,
    file: File,
): Boolean =
    try {
        isSameNode(Os.fstat(descriptor.fileDescriptor), Os.stat(file.path))
    } catch (_: ErrnoException) {
        false
    }

private fun isSameNode(
    a: ParcelFileDescriptor,
    b: ParcelFileDescriptor,
): Boolean =
    try {
        isSameNode(Os.fstat(a.fileDescriptor), Os.fstat(b.fileDescriptor))
    } catch (_: ErrnoException) {
        false
    }

// 번호를 매기지 않는 저장소는 0을 줌
private fun isSameNode(
    a: StructStat,
    b: StructStat,
) = a.st_ino != 0L && OsConstants.S_ISREG(a.st_mode) && a.st_dev == b.st_dev && a.st_ino == b.st_ino

/**
 * 크기와 내용 전체가 같은지. 저장소를 거치는 길이 다르면 같은 파일도 장치와 inode가 다르게 보임.
 * 해시를 셈하려면 어차피 둘 다 읽어야 하므로 바이트를 바로 견줌. [descriptor]의 위치는 움직이지 않음
 */
internal fun hasSameContent(
    descriptor: ParcelFileDescriptor,
    file: File,
): Boolean =
    try {
        // 받은 설명자는 부른 쪽이 닫으므로 스트림을 닫지 않음
        val opened = FileInputStream(descriptor.fileDescriptor).channel
        FileInputStream(file).channel.use { found -> descriptor.statSize == found.size() && sameBytes(opened, found) }
    } catch (_: IOException) {
        false
    }

private fun sameBytes(
    a: FileChannel,
    b: FileChannel,
): Boolean {
    val size = b.size()
    val left = ByteBuffer.allocate(COMPARE_BYTES)
    val right = ByteBuffer.allocate(COMPARE_BYTES)
    var at = 0L
    while (at < size) {
        val count = minOf(size - at, COMPARE_BYTES.toLong()).toInt()
        if (!left.fill(a, at, count) || !right.fill(b, at, count) || left != right) return false
        at += count
    }
    return true
}

/** [channel]의 [at]부터 [count]바이트를 읽음. 다 읽지 못했으면 거짓 */
private fun ByteBuffer.fill(
    channel: FileChannel,
    at: Long,
    count: Int,
): Boolean {
    clear().limit(count)
    while (hasRemaining()) {
        if (channel.read(this, at + position()) < 0) return false
    }
    flip()
    return true
}

private const val COMPARE_BYTES = 256 * 1024

private fun entry(file: File): StorageEntry? {
    val attributes =
        try {
            Files.readAttributes(file.toPath(), BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        } catch (_: IOException) {
            return null
        }
    val opens = attributes.isDirectory || (attributes.isRegularFile && DocumentKind.opens(file.name))
    if (!opens) return null
    return StorageEntry(file, attributes.isDirectory, attributes.size(), attributes.lastModifiedTime().toMillis())
}
