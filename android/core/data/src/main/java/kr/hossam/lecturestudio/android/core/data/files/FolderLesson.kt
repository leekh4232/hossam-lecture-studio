package kr.hossam.lecturestudio.android.core.data.files

import kr.hossam.lecturestudio.android.core.model.lesson.LessonException
import kr.hossam.lecturestudio.android.core.model.lesson.LessonFiles
import java.io.InputStream

/** 묶지 않은 강의 폴더 */
internal class FolderLesson(
    private val folder: DocumentFolder,
) : LessonFiles {
    override fun open(
        path: List<String>,
        name: String,
    ): InputStream {
        if (folder.leadsOut(path)) throw LessonException("강의 폴더 밖을 가리키는 링크는 읽지 않습니다: $name")
        return folder.open(path) ?: throw LessonException("파일이 없습니다: $name")
    }

    /** 폴더에 든 파일의 경로 모두. 읽지 못했으면 [java.io.IOException] */
    fun list(): List<List<String>> = folder.list()

    override fun close() = Unit
}
