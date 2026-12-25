package kr.hossam.lecturestudio.android.core.ui

import android.content.ClipData
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import kr.hossam.lecturestudio.android.core.model.DocumentKind
import java.io.File

/** [file]을 다른 앱에 줄 주소. 줄 수 있는 폴더는 `res/xml/shared_files.xml`에 적음 */
fun Context.sharedUri(file: File): Uri = FileProvider.getUriForFile(this, "$packageName.files", file)

/** [clip]의 파일을 다른 앱으로 보내는 창을 띄움. 고른 앱에만 읽게 함 */
fun Context.shareFile(
    clip: ClipData,
    type: String,
) {
    val uris = List(clip.itemCount) { clip.getItemAt(it).uri }
    val intent =
        if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.single())
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }
    intent.setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    // 파일마다 읽기 권한이 넘어가고, 공유 창의 미리보기도 읽을 수 있게 함
    intent.clipData = clip
    startActivity(Intent.createChooser(intent, null))
}

/** 문서 파일을 다른 앱으로 보냄. 받은 앱이 다른 앱에 넘기기를 허락하지 않은 파일이면 거짓 */
fun Context.shareDocument(
    uri: Uri,
    kind: DocumentKind,
): Boolean = shareDocuments(listOf(uri to kind))

/** [documents]를 한 번에 보냄. 비어 있으면 안 됨. 하나라도 보낼 수 없으면 아무것도 보내지 않고 거짓 */
fun Context.shareDocuments(documents: List<Pair<Uri, DocumentKind>>): Boolean =
    try {
        val uris =
            documents.map { (uri, _) ->
                val path = uri.path.takeIf { uri.scheme == ContentResolver.SCHEME_FILE }
                if (path == null) uri else sharedUri(File(path))
            }
        val clip = ClipData.newRawUri(null, uris.first())
        uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
        shareFile(clip, DocumentKind.commonMime(documents.map { it.second }))
        true
    } catch (_: SecurityException) {
        false
    } catch (_: IllegalArgumentException) {
        // 다른 앱에 줄 수 있는 폴더 밖
        false
    }
