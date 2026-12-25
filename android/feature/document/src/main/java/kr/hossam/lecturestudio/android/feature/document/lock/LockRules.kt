package kr.hossam.lecturestudio.android.feature.document.lock

import androidx.annotation.StringRes
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.engine.api.Access
import kr.hossam.lecturestudio.android.engine.api.Permission
import kr.hossam.lecturestudio.android.engine.api.SecurityChange
import java.text.Normalizer

/** 다른 이름으로 저장(S19)의 암호 묶음. [NEXT]는 「저장」이 할 대로 함 */
enum class LockChoice { NEXT, KEEP, NEW, REMOVE }

/** 고를 수 있는 것. [next]는 다음 저장에서 바꾸기로 한 것이고, 소유자가 아니면 바꾸지 못함(원본 `lockChoices`) */
internal fun lockChoices(
    access: Access,
    next: SecurityChange?,
): List<LockChoice> =
    buildList {
        add(LockChoice.NEXT)
        if (!access.changeable) return@buildList
        if (next != null) add(LockChoice.KEEP)
        add(LockChoice.NEW)
        if (access.encrypted && next != SecurityChange.Remove) add(LockChoice.REMOVE)
    }

@StringRes
internal fun LockChoice.label(next: SecurityChange?): Int =
    when (this) {
        LockChoice.NEXT ->
            when (next) {
                null -> R.string.lock_keep
                SecurityChange.Remove -> R.string.lock_remove
                is SecurityChange.Lock -> R.string.lock_put_set
            }
        LockChoice.KEEP -> R.string.lock_keep
        LockChoice.NEW -> R.string.lock_new
        LockChoice.REMOVE -> R.string.lock_remove
    }

internal fun LockChoice.change(next: SecurityChange?): SecurityChange? =
    when (this) {
        LockChoice.NEXT, LockChoice.NEW -> next
        LockChoice.KEEP -> null
        LockChoice.REMOVE -> SecurityChange.Remove
    }

/** 넣은 암호를 걸 수 없는 까닭. 걸 수 있으면 null */
@StringRes
internal fun passwordProblem(
    user: String,
    userAgain: String,
    owner: String,
    ownerAgain: String,
): Int? {
    val both = user + owner
    return when {
        // 소유자 암호가 비면 누구나 권한을 풀 수 있음
        owner.isEmpty() -> R.string.lock_need_owner
        !both.isPlain() -> R.string.lock_bad_character
        maxOf(user.toByteArray().size, owner.toByteArray().size) > MAX_BYTES -> R.string.lock_too_long
        user == owner -> R.string.lock_same
        user != userAgain || owner != ownerAgain -> R.string.lock_mismatch
        else -> null
    }
}

/**
 * 다른 앱에서도 같은 암호로 열리는 글자만 있는지. 자바는 이모지를 MuPDF에 다른 바이트로 넘기고, MuPDF는 전각 문자나 낱자를
 * PDF 규격(SASLprep)대로 바꾸지 않음
 */
private fun String.isPlain() = none { it.isISOControl() || it.isSurrogate() } && Normalizer.isNormalized(this, Normalizer.Form.NFKC)

/** 문서가 막아 둔 기능의 이름. 인쇄가 되면 고품질 인쇄만 막혔는지도 봄 */
internal fun limitNames(access: Access): List<Int> =
    buildList {
        if (!access.allows(Permission.ANNOTATE)) add(R.string.lock_annotate)
        if (!access.allows(Permission.FORM)) add(R.string.lock_form)
        if (!access.allows(Permission.ASSEMBLE)) add(R.string.lock_assemble)
        if (!access.allows(Permission.PRINT)) {
            add(R.string.lock_print)
        } else if (!access.allows(Permission.PRINT_HQ)) {
            add(R.string.lock_print_hq)
        }
        if (!access.allows(Permission.COPY)) add(R.string.lock_copy)
    }

/** 막아 둔 일을 하려 할 때의 까닭 */
@StringRes
internal fun deniedText(permission: Permission): Int =
    when (permission) {
        Permission.ANNOTATE -> R.string.ink_denied
        Permission.FORM -> R.string.form_denied
        Permission.ASSEMBLE -> R.string.pages_denied
        Permission.PRINT, Permission.PRINT_HQ -> R.string.print_denied
        Permission.COPY, Permission.MODIFY -> R.string.copy_denied
    }

// MuPDF는 127바이트에서 자름
private const val MAX_BYTES = 127
