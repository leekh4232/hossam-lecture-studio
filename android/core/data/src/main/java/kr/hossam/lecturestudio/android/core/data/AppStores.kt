package kr.hossam.lecturestudio.android.core.data

import android.content.Context
import kr.hossam.lecturestudio.android.core.data.bookmark.Bookmarks
import kr.hossam.lecturestudio.android.core.data.draft.Drafts
import kr.hossam.lecturestudio.android.core.data.files.DocumentFiles
import kr.hossam.lecturestudio.android.core.data.recent.RecentDocuments
import kr.hossam.lecturestudio.android.core.data.save.PendingSaves
import kr.hossam.lecturestudio.android.core.data.signature.SignatureDatabase
import kr.hossam.lecturestudio.android.core.data.signature.Signatures
import java.io.File

/** 앱 DB(`lecture-studio.db`) 하나를 나눠 쓰는 저장소들. 서명만 백업하지 않는 DB에 따로 둠. Room은 `:core:data` 밖으로 내보내지 않음 */
class AppStores(
    context: Context,
    files: DocumentFiles,
) {
    private val signatureDao = SignatureDatabase.create(context).signatureDao()
    private val db = AppDatabase.create(context, signatureDao)

    val recent = RecentDocuments(db.recentDao(), files)
    val bookmarks = Bookmarks(db.bookmarkDao())
    val signatures = Signatures(signatureDao)

    // 캐시 폴더는 시스템이 비울 수 있고, 둘 다 다른 기기로 옮길 까닭이 없어 백업하지 않는 폴더에 둠
    val pendingSaves = PendingSaves(db.pendingSaveDao(), files, File(context.noBackupFilesDir, "saving"))
    val drafts = Drafts(db.draftDao(), File(context.noBackupFilesDir, "drafts"))
}
