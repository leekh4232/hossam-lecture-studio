package kr.hossam.lecturestudio.android.engine.api

/** 문서를 만든 사람이 막을 수 있는 일. [bit]는 PDF 암호 사전의 `/P` 값에서 허용을 뜻하는 자리 */
enum class Permission(
    val bit: Int,
) {
    PRINT(1 shl 2),

    /** 내용 수정. 앱에는 이 권한으로 하는 기능이 없고 암호를 걸 때 고르기만 함 */
    MODIFY(1 shl 3),
    COPY(1 shl 4),
    ANNOTATE(1 shl 5),
    FORM(1 shl 8),
    ASSEMBLE(1 shl 10),

    /** 없으면 [PRINT]가 있어도 저해상도로만 인쇄함 */
    PRINT_HQ(1 shl 11),
}

/** 문서의 암호와 권한. [owner]는 소유자 암호로 열었거나 푼 것, [limits]는 파일이 막아 둔 일(소유자도 읽을 수 있음) */
data class Access(
    val encrypted: Boolean = false,
    val owner: Boolean = false,
    val limits: Set<Permission> = emptySet(),
) {
    fun allows(permission: Permission): Boolean =
        when {
            owner || permission !in limits -> true
            // 주석을 달 수 있으면 양식도 채울 수 있음(PDF 규격)
            permission == Permission.FORM -> Permission.ANNOTATE !in limits
            else -> false
        }

    /** 암호와 권한을 바꿀 수 있는지 */
    val changeable get() = !encrypted || owner
}

/** 저장하면서 암호와 권한을 어떻게 바꿀지. 바꾸지 않으면 null을 씀. 암호가 로그에 남지 않게 data class로 만들지 않음 */
sealed interface SecurityChange {
    data object Remove : SecurityChange

    /** [user]는 열기 암호이고 비어 있으면 누구나 엶. [owner]는 비울 수 없음 */
    class Lock(
        val user: String,
        val owner: String,
        val allow: Set<Permission>,
    ) : SecurityChange
}

/** 이대로 저장한 파일을 모든 권한으로 열 암호. [now]는 지금 문서를 연 암호 */
fun SecurityChange?.passwordAfter(now: String?): String? =
    when (this) {
        null -> now
        SecurityChange.Remove -> null
        is SecurityChange.Lock -> owner
    }

/** 이대로 저장한 파일을 열 때 암호를 묻는지. [now]는 지금 문서를 열 때 물었는지 */
fun SecurityChange?.lockedAfter(now: Boolean): Boolean =
    when (this) {
        null -> now
        SecurityChange.Remove -> false
        is SecurityChange.Lock -> user.isNotEmpty()
    }
