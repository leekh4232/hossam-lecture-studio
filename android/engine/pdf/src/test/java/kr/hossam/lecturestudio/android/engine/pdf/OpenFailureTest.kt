package kr.hossam.lecturestudio.android.engine.pdf

import kr.hossam.lecturestudio.android.core.model.AppError
import org.junit.Assert.assertEquals
import org.junit.Test

class OpenFailureTest {
    @Test
    fun pdfHeaderMeansBroken() {
        assertEquals(AppError.Broken, openFailure("%PDF-1.7\n%garbage".toByteArray()))
        // MuPDF처럼 머리 앞에 다른 바이트가 있어도 PDF로 봄
        assertEquals(AppError.Broken, openFailure("junk\n%PDF-1.4".toByteArray()))
    }

    @Test
    fun missingHeaderMeansNotPdf() {
        assertEquals(AppError.NotPdf, openFailure("PK\u0003\u0004 zip".toByteArray()))
        assertEquals(AppError.NotPdf, openFailure(ByteArray(0)))
    }
}
