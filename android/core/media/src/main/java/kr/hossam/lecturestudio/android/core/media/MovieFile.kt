package kr.hossam.lecturestudio.android.core.media

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import java.io.File
import java.io.IOException

const val VIDEO_TYPE = "video/mp4"
private const val SUBTITLE_TYPE = "application/x-subrip"

// MediaStore가 끝에 빗금을 붙여 적어 두므로 찾을 때도 같게 함
private const val FOLDER_NAME = "Hossam Lecture Studio/"
private val FOLDER = "${Environment.DIRECTORY_MOVIES}/$FOLDER_NAME"

/** 안드로이드 10은 영상 폴더에 자막을 받지 않음 */
private val SUBTITLE_FOLDERS = listOf(FOLDER, "${Environment.DIRECTORY_DOCUMENTS}/$FOLDER_NAME")

private val videos get() = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
private val files get() = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

/** 영상이 놓일 저장소. 찾지 못하면 null */
fun videoDisk(context: Context): File? = context.getExternalFilesDir(null)

/** 남은 자리. 모르면 막지 않게 가장 큰 값 */
fun File?.space(): Long = this?.usableSpace ?: Long.MAX_VALUE

/** `Movies/Hossam Lecture Studio`의 영상 하나. [publish]할 때까지 다른 앱에 보이지 않음 */
class MovieFile(
    private val resolver: ContentResolver,
    /** 확장자를 뺀 이름. [publish]할 때의 것으로 저장함 */
    var title: String,
) {
    var name = "${freeTitle()}.mp4"
        private set
    private val uri =
        resolver.insert(
            videos,
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, VIDEO_TYPE)
                put(MediaStore.MediaColumns.RELATIVE_PATH, FOLDER)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            },
        ) ?: throw IOException("cannot create the video")
    val descriptor: ParcelFileDescriptor = resolver.openFileDescriptor(uri, "rw") ?: throw IOException("cannot open the video")
    private var published = false

    /** 영상이나 자막이 이미 있는 이름이면 뒤에 (2)부터 붙임 */
    private fun freeTitle() =
        generateSequence(1) { it + 1 }
            .map { if (it == 1) title else "$title ($it)" }
            .first { !exists("$it.mp4") && !exists("$it.srt") }

    private fun exists(name: String): Boolean =
        resolver
            .query(
                files,
                arrayOf(MediaStore.MediaColumns._ID),
                "${MediaStore.MediaColumns.RELATIVE_PATH} IN (?, ?) AND ${MediaStore.MediaColumns.DISPLAY_NAME} = ?",
                (SUBTITLE_FOLDERS + name).toTypedArray(),
                null,
            )?.use { it.count > 0 } == true

    /** 영상에 이름을 붙여 내놓고, 있으면 [subtitles]도 같은 이름의 SRT로 저장함. 자막을 저장하지 못하면 영상도 내놓지 않음 */
    fun publish(subtitles: String? = null): Uri {
        descriptor.close()
        val values =
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "${freeTitle()}.mp4")
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
        resolver.update(uri, values, null, null)
        // 앱이 볼 수 없는 파일과 이름이 겹치면 시스템이 번호를 붙임
        name = nameOf(uri) ?: values.getAsString(MediaStore.MediaColumns.DISPLAY_NAME)
        if (subtitles != null) saveSubtitles("${name.removeSuffix(".mp4")}.srt", subtitles)
        published = true
        return uri
    }

    private fun nameOf(uri: Uri): String? =
        resolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }

    private fun saveSubtitles(
        name: String,
        text: String,
    ) {
        val made = SUBTITLE_FOLDERS.firstNotNullOfOrNull { createSubtitles(name, it) } ?: throw IOException("cannot create the subtitles")
        try {
            val stream = resolver.openOutputStream(made, "w") ?: throw IOException("cannot open the subtitles")
            stream.use { it.write(text.toByteArray()) }
        } catch (e: IOException) {
            resolver.delete(made, null, null)
            throw e
        }
    }

    private fun createSubtitles(
        name: String,
        folder: String,
    ): Uri? {
        val values =
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, SUBTITLE_TYPE)
                put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
            }
        return try {
            resolver.insert(files, values)
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: IllegalStateException) {
            null
        }
    }

    fun close() {
        descriptor.close()
        if (!published) resolver.delete(uri, null, null)
    }

    companion object {
        /** 앱이 꺼져 만들다 만 영상을 지움. 아무것도 만들고 있지 않을 때 부름 */
        fun tidy(resolver: ContentResolver) {
            val mine = "${MediaStore.MediaColumns.IS_PENDING} = 1 AND ${MediaStore.MediaColumns.RELATIVE_PATH} = ?"
            val columns = arrayOf(MediaStore.MediaColumns._ID)
            val found =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val how =
                        Bundle().apply {
                            putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_ONLY)
                            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, mine)
                            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf(FOLDER))
                        }
                    resolver.query(videos, columns, how, null)
                } else {
                    @Suppress("DEPRECATION")
                    resolver.query(MediaStore.setIncludePending(videos), columns, mine, arrayOf(FOLDER), null)
                }
            val ids = found?.use { generateSequence { if (it.moveToNext()) it.getLong(0) else null }.toList() }.orEmpty()
            for (id in ids) {
                try {
                    resolver.delete(ContentUris.withAppendedId(videos, id), null, null)
                } catch (_: SecurityException) {
                    // 앱을 다시 깔기 전의 것이라 이 앱의 것이 아님
                }
            }
        }
    }
}
