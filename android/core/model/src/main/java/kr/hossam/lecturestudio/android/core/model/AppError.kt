package kr.hossam.lecturestudio.android.core.model

/** 엔진과 파일 계층은 예외를 밖으로 던지지 않고 이것으로 돌려줌(ARCHITECTURE 「오류 처리」). 화면 상태는 ViewModel이 정함 */
sealed interface AppError {
    /** 권한이 사라졌거나 파일이 없음 */
    data object Lost : AppError

    /** PDF가 아님 */
    data object NotPdf : AppError

    /** PDF 머리는 있지만 MuPDF가 고쳐서도 열지 못함 */
    data object Broken : AppError

    data object WrongPassword : AppError

    /** nbformat 3 이하의 노트북 */
    data object OldNotebook : AppError

    /** JSON이 깨졌거나 노트북이 아님 */
    data object NotNotebook : AppError

    /** 웹뷰가 낡아 html 문서의 외부 연결을 다 막을 수 없음 */
    data object OldWebView : AppError

    /** 웹뷰가 낡아 md와 ipynb의 화면이 돌지 않음 */
    data object OldTextWebView : AppError

    /** 그 밖의 MuPDF 예외. [message]는 로그용 */
    data class Engine(
        val message: String?,
    ) : AppError
}

/** 값 또는 [AppError] */
sealed interface Outcome<out T> {
    data class Ok<out T>(
        val value: T,
    ) : Outcome<T>

    data class Failed(
        val error: AppError,
    ) : Outcome<Nothing>
}
