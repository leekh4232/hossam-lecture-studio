package kr.hossam.lecturestudio.android.feature.document.output

import java.io.File
import java.util.UUID

/** 인쇄와 크기 줄이기로 만들어 넘겨주기까지만 두는 파일. 다 쓴 쪽이 지움 */
class WorkFiles(
    private val folder: File,
) {
    /** 앱이 꺼져 지우지 못한 파일을 지움. 앱이 뜰 때 한 번 부름 */
    fun clean() {
        folder.listFiles()?.forEach { it.delete() }
    }

    fun newFile(): File {
        folder.mkdirs()
        return File(folder, "${UUID.randomUUID()}.pdf")
    }
}
