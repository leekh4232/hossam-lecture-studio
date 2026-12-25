package kr.hossam.lecturestudio.android.feature.document.save

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kr.hossam.lecturestudio.android.core.data.files.DocumentFiles
import kr.hossam.lecturestudio.android.core.ui.R

/** 저장 창에서 고른 [target]에 쓰면 안 되는 까닭. 지금 문서 [ours]나 다른 탭의 문서([opened])면 주소가 달라도 같은 파일인지 봄. 써도 되면 null */
internal suspend fun DocumentFiles.refusal(
    target: Uri,
    ours: Uri,
    opened: List<String>,
): Int? =
    withContext(Dispatchers.IO) {
        val real = real(target)
        when {
            target == ours || real == real(ours) -> R.string.save_same_file
            opened.map(Uri::parse).any { it == target || real(it) == real } -> R.string.tabs_open_elsewhere
            else -> null
        }
    }
