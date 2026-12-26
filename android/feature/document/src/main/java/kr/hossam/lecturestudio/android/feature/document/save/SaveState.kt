package kr.hossam.lecturestudio.android.feature.document.save

import android.net.Uri
import androidx.annotation.StringRes
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.engine.api.Permission
import kr.hossam.lecturestudio.android.feature.document.lock.LockChoice
import java.io.File

/** 저장하거나 쪽을 바꾸는 중. [step]이 null이면 짧게 끝나는 일이라 진행 줄만 보임 */
data class Saving(
    val step: SaveStep? = null,
    /** 임시 파일을 얼마나 썼는지(0~100). 원래 파일 크기로 어림함 */
    val percent: Int = 0,
    @param:StringRes val title: Int = R.string.save_progress_title,
)

/** 문서 위에 뜨는 창 */
sealed interface SaveDialog {
    /** S18. 고른 뒤 [leave]로 감 */
    data class Unsaved(
        val leave: DocumentEvent.Leave,
    ) : SaveDialog

    /** S19. [leave]가 있으면 저장한 뒤 새 파일 대신 그리로 감. [name]은 암호 창에 다녀오는 동안 지킬 파일 이름 */
    data class SaveAs(
        val leave: DocumentEvent.Leave?,
        val name: String? = null,
        val lock: LockChoice = LockChoice.NEXT,
    ) : SaveDialog

    /** 원래 자리에 바로 저장하도록 「모든 파일에 대한 접근」을 켤지 처음 한 번 물음. 저장한 뒤 [leave]로 감 */
    data class Access(
        val leave: DocumentEvent.Leave?,
    ) : SaveDialog

    /** 저장하려는데 다른 앱이 파일을 바꿨음 */
    data object ChangedOutside : SaveDialog

    /** 연 뒤에 원래 자리의 파일이 없어짐. 다른 이름으로 저장하면 [leave]로 감 */
    data class Gone(
        val leave: DocumentEvent.Leave?,
    ) : SaveDialog

    /** 파일 전체를 새로 쓰면 전자 서명이 깨짐. 그대로 저장하면 [leave]로 감 */
    data class BreaksSignature(
        val leave: DocumentEvent.Leave?,
    ) : SaveDialog

    /** 원래 파일을 바꾸다 실패함 */
    data object ReplaceFailed : SaveDialog

    /** 권한을 풀 소유자 암호를 묻는 중(S27). 풀면 [then]으로 감. [wrong]은 앞서 넣은 암호가 틀림 */
    data class Unlock(
        val then: SaveDialog? = null,
        val wrong: Boolean = false,
    ) : SaveDialog

    /** 「암호와 권한…」. 닫으면 [back]으로 돌아감 */
    data class Security(
        val back: SaveDialog? = null,
    ) : SaveDialog

    /** S33. [from]바이트 문서를 [to]바이트로 줄여 앱 안 파일 [file]에 만들어 둠. [signed]면 새 파일의 전자 서명이 깨짐 */
    data class Compressed(
        val file: File,
        val from: Long,
        val to: Long,
        val signed: Boolean,
    ) : SaveDialog

    /** 영역 캡처 그림 [file]을 클립보드에 넣을지 공유할지 */
    data class Captured(
        val file: File,
    ) : SaveDialog

    /** S34 */
    data object Print : SaveDialog

    /** 저장하지 않은 변경이 빠진 파일을 공유해도 되는지 */
    data object Share : SaveDialog

    /** [at] 자리에 넣을 노트 쪽을 고름 */
    data class Note(
        val at: Int,
    ) : SaveDialog
}

/** 화면이 한 번만 처리할 일 */
sealed interface DocumentEvent {
    data class Say(
        @param:StringRes val text: Int,
    ) : DocumentEvent

    /** 문서를 만든 사람이 [permission]을 막아 두어 할 수 없음 */
    data class Denied(
        val permission: Permission,
    ) : DocumentEvent

    /** [count]쪽을 지웠음. 바로 되돌릴 수 있게 알림 */
    data class PagesDeleted(
        val count: Int,
    ) : DocumentEvent

    /** 저장하지 않은 변경이 없을 때 다른 앱이 파일을 바꿨음 */
    data object ChangedOutside : DocumentEvent

    /** 문서의 웹·메일 링크를 다른 앱으로 엶 */
    data class OpenLink(
        val uri: String,
    ) : DocumentEvent

    /** 만들어 둔 PDF [file]을 안드로이드 인쇄 화면에 넘김 */
    data class Print(
        val file: File,
        val name: String,
        val pages: Int,
    ) : DocumentEvent

    /** 문서 파일을 다른 앱으로 보냄 */
    data class Share(
        val uri: Uri,
    ) : DocumentEvent

    /** 원래 자리에 쓸 수 없어 [name]으로 사본을 저장함 */
    data class Copied(
        val name: String,
    ) : DocumentEvent

    /** 문서를 떠남. [to]는 이어서 열 문서, 없으면 첫 화면. [notice]는 떠난 뒤에도 보일 알림 */
    data class Leave(
        val to: String?,
        @param:StringRes val notice: Int? = null,
    ) : DocumentEvent
}
