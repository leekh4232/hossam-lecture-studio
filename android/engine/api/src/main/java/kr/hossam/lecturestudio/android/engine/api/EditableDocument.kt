package kr.hossam.lecturestudio.android.engine.api

import kr.hossam.lecturestudio.android.core.model.AppError
import java.io.File

/**
 * 고치고 저장할 수 있는 문서. 저장은 앱 안 파일에만 쓰고, 원래 파일은 부르는 쪽이 바꿈.
 * [writeTail]이나 [writeCopy]를 한 번이라도 부른 문서는 다시 저장하지 않음. MuPDF가 저장한 문서에
 * 이어서 증분 저장해도 되는지 확인하지 못해서, 저장이 되든 안 되든 파일을 다시 열어 씀
 */
interface EditableDocument : OpenDocument {
    /** [password]가 소유자 암호이면 닫을 때까지 권한을 모두 풀고 참. 아니면 그대로 둠 */
    suspend fun unlock(password: String): Boolean

    suspend fun execute(command: DocumentCommand): AppError?

    /** 원래 바이트 뒤에 바뀐 것만 덧붙여 저장할 수 있는지. 고쳐서 연 문서, 쪽을 바꾼 문서, 있던 글이나 판서를 지우거나 바꾼 문서는 거짓 */
    suspend fun canAppend(): Boolean

    /** 전자 서명이 들어 있는지. 파일 전체를 새로 쓰면 서명이 깨짐 */
    suspend fun isSigned(): Boolean

    /** [pages]만 추출하면 양식 칸이나 다른 쪽으로 가는 링크가 빠지는지 */
    suspend fun extractLeavesOut(pages: List<Int>): Boolean

    /** 쪽에 붙은 메모, 판서, 양식 칸의 수. 저장한 파일에 다 들어갔는지 견줄 때 씀. 읽지 못하면 null */
    suspend fun countMarks(): Int?

    /** 원래 파일 끝에 덧붙일 바이트만 [tail]에 씀 */
    suspend fun writeTail(tail: File): AppError?

    /** 지금 상태 전체를 [target]에 쓰고 [security]대로 암호를 바꿈. [smaller]면 화질을 지키며 가장 작게 씀. 취소하면 멈춤. [onWritten]은 지금까지 쓴 바이트 수로 엔진 스레드에서 부름 */
    suspend fun writeCopy(
        target: File,
        security: SecurityChange?,
        smaller: Boolean = false,
        onWritten: (Long) -> Unit,
    ): AppError?
}
