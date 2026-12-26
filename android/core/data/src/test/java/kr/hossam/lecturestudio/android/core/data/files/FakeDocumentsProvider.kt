package kr.hossam.lecturestudio.android.core.data.files

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException

/** 문서 제공자 흉내. 마지막 경로 조각으로 [docs]에서 파일을 찾음 */
class FakeDocumentsProvider : ContentProvider() {
    class Doc(
        val file: File,
        val flags: Int?,
        val allowsReadWrite: Boolean,
        val lastModified: Long? = null,
        /** 물어보거나 열 때 던질 예외 */
        val fault: RuntimeException? = null,
    )

    val docs = mutableMapOf<String, Doc>()
    var mime = "application/pdf"

    override fun onCreate() = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? {
        val doc = docs[uri.lastPathSegment] ?: return null
        doc.fault?.let { throw it }
        val row =
            buildMap<String, Any?> {
                put(OpenableColumns.DISPLAY_NAME, doc.file.name)
                put(OpenableColumns.SIZE, doc.file.length())
                doc.flags?.let { put(Document.COLUMN_FLAGS, it) }
                doc.lastModified?.let { put(Document.COLUMN_LAST_MODIFIED, it) }
            }
        return MatrixCursor(row.keys.toTypedArray()).apply { addRow(row.values.toTypedArray()) }
    }

    override fun openFile(
        uri: Uri,
        mode: String,
    ): ParcelFileDescriptor {
        val doc = docs[uri.lastPathSegment] ?: throw FileNotFoundException(uri.toString())
        doc.fault?.let { throw it }
        if ('w' in mode && !doc.allowsReadWrite) throw SecurityException("read only")
        return ParcelFileDescriptor.open(doc.file, ParcelFileDescriptor.parseMode(mode))
    }

    override fun getType(uri: Uri) = mime

    override fun insert(
        uri: Uri,
        values: ContentValues?,
    ): Uri? = null

    override fun delete(
        uri: Uri,
        selection: String?,
        selectionArgs: Array<out String>?,
    ) = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ) = 0
}
