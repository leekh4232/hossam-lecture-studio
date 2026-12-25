package kr.hossam.lecturestudio.android.feature.settings

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kr.hossam.lecturestudio.android.core.data.Kept
import kr.hossam.lecturestudio.android.core.data.bookmark.Bookmarks
import kr.hossam.lecturestudio.android.core.data.draft.Drafts
import kr.hossam.lecturestudio.android.core.data.settings.AppSettings
import kr.hossam.lecturestudio.android.core.data.settings.Settings
import kr.hossam.lecturestudio.android.core.data.signature.Signatures
import kr.hossam.lecturestudio.android.core.ui.R

/** 설정에서 크기를 보고 지울 수 있는 보관 자료 */
internal enum class KeptKind(
    @param:StringRes val label: Int,
    @param:StringRes val warning: Int,
) {
    BOOKMARKS(R.string.home_tab_bookmarks, R.string.set_delete_bookmarks),
    SIGNATURES(R.string.ink_signature, R.string.set_delete_signatures),
    DRAFTS(R.string.set_draft_files, R.string.set_delete_drafts),
}

class SettingsViewModel(
    private val appSettings: AppSettings,
    private val bookmarks: Bookmarks,
    private val signatures: Signatures,
    private val drafts: Drafts,
) : ViewModel() {
    /** 읽기 전이면 null */
    internal val settings: StateFlow<Settings?> = appSettings.all.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val mutableKept = MutableStateFlow(emptyMap<KeptKind, Kept>())
    internal val kept: StateFlow<Map<KeptKind, Kept>> = mutableKept.asStateFlow()

    init {
        viewModelScope.launch { readKept() }
    }

    private suspend fun readKept() {
        mutableKept.value =
            mapOf(
                KeptKind.BOOKMARKS to bookmarks.kept(),
                KeptKind.SIGNATURES to signatures.kept(),
                KeptKind.DRAFTS to drafts.kept(),
            )
    }

    internal fun update(change: (Settings) -> Settings) {
        viewModelScope.launch { appSettings.update(change) }
    }

    /** 지금 열린 문서의 임시 보관본은 [Drafts.deleteAll]이 남김 */
    internal fun delete(kind: KeptKind) {
        viewModelScope.launch {
            // 화면을 나가도 반만 지운 채 멈추지 않게 함
            withContext(NonCancellable) {
                when (kind) {
                    KeptKind.BOOKMARKS -> bookmarks.deleteAll()
                    KeptKind.SIGNATURES -> signatures.deleteAll()
                    KeptKind.DRAFTS -> drafts.deleteAll()
                }
            }
            readKept()
        }
    }
}
