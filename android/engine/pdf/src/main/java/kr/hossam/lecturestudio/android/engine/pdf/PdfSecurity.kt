package kr.hossam.lecturestudio.android.engine.pdf

import com.artifex.mupdf.fitz.Document
import com.artifex.mupdf.fitz.PDFDocument
import kr.hossam.lecturestudio.android.engine.api.Access
import kr.hossam.lecturestudio.android.engine.api.Permission
import kr.hossam.lecturestudio.android.engine.api.SecurityChange

// 암호와 권한(ARCHITECTURE 「암호와 권한」). 문서를 받는 함수는 모두 엔진 스레드에서만 부름

/**
 * 열 수 있으면 참. 누구나 여는 파일에 틀린 소유자 암호를 넣으면 열쇠가 틀어지므로 빈 암호로 되돌림.
 * `needsPassword`는 빈 암호로 다시 인증해 풀어 둔 권한을 잃으므로, 연 뒤에는 이 함수 밖에서 부르지 않음
 */
internal fun PDFDocument.unlock(password: String?): Boolean =
    if (needsPassword()) {
        password != null && authenticatePassword(password)
    } else {
        password == null || authenticatePassword(password) || authenticatePassword("")
    }

/**
 * 지금 인증한 암호로 할 수 있는 일. MuPDF 1.28.5 자바의 `hasPermission`은 값을 8비트로 잘라, 소유자가 아니면
 * `FORM`·`ASSEMBLE`·`PRINT_HQ`를 허용한 문서에서도 거짓을 주므로 `/P`를 직접 읽음
 */
internal fun PDFDocument.readAccess(): Access {
    val lock = trailer.get("Encrypt")
    if (!lock.isDictionary) return Access()
    // MuPDF처럼 권한이 적혀 있지 않으면 모두 허용으로 봄
    val bits = lock.get("P").let { if (it.isInteger) it.asInteger() else ALL }
    val limits = Permission.entries.filterTo(LinkedHashSet()) { bits and it.bit == 0 }
    // 인증한 단계를 주는 자바 함수가 없으므로 막힌 일을 할 수 있으면 소유자로 봄. 막힌 일이 없는 문서는 위의 잘림 때문에
    // 소유자에게만 참인 `PRINT_HQ`로 봄. MuPDF를 올려 잘림이 고쳐지면 다시 봐야 함
    val owner = hasPermission(limits.firstOrNull()?.toMuPdf() ?: Document.PERMISSION_PRINT_HQ)
    return Access(encrypted = true, owner, limits)
}

private fun Permission.toMuPdf() =
    when (this) {
        Permission.PRINT -> Document.PERMISSION_PRINT
        Permission.MODIFY -> Document.PERMISSION_EDIT
        Permission.COPY -> Document.PERMISSION_COPY
        Permission.ANNOTATE -> Document.PERMISSION_ANNOTATE
        Permission.FORM -> Document.PERMISSION_FORM
        Permission.ASSEMBLE -> Document.PERMISSION_ASSEMBLE
        Permission.PRINT_HQ -> Document.PERMISSION_PRINT_HQ
    }

/** 저장 옵션 뒤에 붙일 암호 옵션. 바꾸지 않으면 빈 글이고, 그때 MuPDF는 원래 암호를 그대로 둠 */
internal fun saveOption(security: SecurityChange?): String =
    when (security) {
        null -> ""
        SecurityChange.Remove -> ",encrypt=none"
        is SecurityChange.Lock -> {
            // 소유자 암호가 비면 누구나 권한을 풀 수 있음
            require(security.owner.isNotEmpty()) { "no owner password" }
            // 화면 읽기 프로그램이 글을 읽는 것은 늘 허용함
            val bits = security.allow.fold(ACCESSIBILITY) { sum, permission -> sum or permission.bit }
            ",encrypt=aes-256,user-password=${quote(security.user)},owner-password=${quote(security.owner)},permissions=$bits"
        }
    }

/** 쉼표와 따옴표가 저장 옵션을 끊지 않게 감쌈 */
private fun quote(password: String) = "\"" + password.replace("\"", "\"\"") + "\""

private const val ALL = -1
private const val ACCESSIBILITY = 1 shl 9
