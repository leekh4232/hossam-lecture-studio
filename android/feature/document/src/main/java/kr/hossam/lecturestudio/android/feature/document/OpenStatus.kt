package kr.hossam.lecturestudio.android.feature.document

import kr.hossam.lecturestudio.android.core.model.AppError
import kr.hossam.lecturestudio.android.core.ui.R
import kr.hossam.lecturestudio.android.engine.api.OpenResult

/** 이보다 큰 파일은 여는 중 창(S26)을 처음부터 띄움. 작은 파일은 위 막대 아래 진행 줄만(ARCHITECTURE 「진행 표시」) */
internal const val LARGE_FILE_BYTES = 50L * 1024 * 1024

/**
 * 엔진 열기 결과를 화면 상태로. 그대로 보여 줄 문서면 null(부르는 쪽이 읽던 자리를 읽어 [DocumentLoad.Ready]로 바꿈).
 * 엔진이 고쳐서 연 문서는 보여 주기 전에 묻고(S25), 틀린 암호는 암호 창(S24)에 알림
 */
internal fun loadAfterOpen(result: OpenResult): DocumentLoad? =
    when (result) {
        is OpenResult.Opened -> if (result.document.repaired) DocumentLoad.Failed(AppError.Broken, repairable = true) else null
        OpenResult.NeedsPassword -> DocumentLoad.NeedsPassword()
        is OpenResult.Failed ->
            if (result.error == AppError.WrongPassword) DocumentLoad.NeedsPassword(wrong = true) else DocumentLoad.Failed(result.error)
    }

/** 진행 값을 1% 단위로 끊음. 엔진이 읽을 때마다 화면 상태를 바꾸지 않으려고 씀 */
internal fun progressPercent(
    read: Long,
    total: Long,
): Int = if (total <= 0) 0 else (read.coerceIn(0, total) * 100 / total).toInt()

/** S25 본문 문구 */
internal fun failureMessage(
    error: AppError,
    repairable: Boolean,
): Int =
    when {
        repairable -> R.string.s25_repairable
        error == AppError.Lost -> R.string.s25_lost
        error == AppError.NotPdf -> R.string.s25_not_pdf
        error == AppError.Broken -> R.string.s25_broken
        error == AppError.OldNotebook -> R.string.s25_old_notebook
        error == AppError.NotNotebook -> R.string.s25_not_notebook
        error == AppError.OldWebView -> R.string.s25_old_web_view
        error == AppError.OldTextWebView -> R.string.s25_old_text_web_view
        else -> R.string.s25_engine
    }

/** 쪽 번호 칩(S5) 글: 「12 / 248」. [page]는 0부터 */
internal fun pageChipText(
    page: Int,
    pageCount: Int,
): String = "${page + 1} / $pageCount"

/** 쪽으로 가기 창에 넣은 글을 쪽 차례(0부터)로. 숫자가 아니거나 1~[pageCount] 밖이면 null */
internal fun parsePageNumber(
    text: String,
    pageCount: Int,
): Int? =
    text
        .trim()
        .toIntOrNull()
        ?.takeIf { it in 1..pageCount }
        ?.minus(1)
