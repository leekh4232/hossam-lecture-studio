package kr.hossam.lecturestudio.android.core.model.lesson

import java.io.Closeable
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.text.Normalizer

/** 강의 폴더나 `.lecture`에 든 파일. 밖의 파일은 어떤 이름으로도 읽을 수 없음 */
interface LessonFiles : Closeable {
    /** [path]는 [lessonPath]로 나눈 것이고 [name]은 알릴 때 쓰는 적힌 이름. 읽을 수 없으면 [LessonException] */
    fun open(
        path: List<String>,
        name: String,
    ): InputStream

    companion object {
        /** 강의 폴더와 `.lecture`의 맨 위에 있는 파일 */
        const val LESSON = "lesson.json"

        /** [LESSON]의 `format` */
        const val FORMAT = "hossam-lecture"

        /** 장면 편집으로 처음 저장할 때 남기는 원래 [LESSON] */
        const val BEFORE = "lesson.before-edit.json"

        /** 강의 폴더에 있는 초안(docs/DRAFT.md) */
        const val DRAFT = "draft.json"

        /** 처음 저장할 때 남기는 원래 [DRAFT] */
        const val DRAFT_BEFORE = "draft.before-edit.json"

        /** 묶지 않은 폴더에서 여는 파일 */
        val UNPACKED = setOf(LESSON, DRAFT)

        /** `.lecture`를 푼 크기와 파일 하나의 상한 */
        const val MOST_BYTES = 2L shl 30

        /** `.lecture`에 든 파일 수의 상한 */
        const val MOST_FILES = 10_000
        internal const val TOO_BIG = "강의 파일이 너무 큽니다(2GB까지)"
    }
}

/** 강의 파일에 적힌 이름 [name]의 파일. 한글을 풀어 적은 이름(macOS)으로 들어 있어도 찾음 */
fun LessonFiles.open(name: String): InputStream = byName(name) { AtMost(open(it, name)) }

/** [name]의 경로로 [open]을 해 보고, 안 되면 한글을 모으거나 푼 이름으로 해 봄 */
fun <T> byName(
    name: String,
    open: (List<String>) -> T,
): T {
    var first: LessonException? = null
    for (each in listOf(
        name,
        Normalizer.normalize(name, Normalizer.Form.NFC),
        Normalizer.normalize(name, Normalizer.Form.NFD),
    ).distinct()) {
        try {
            return open(lessonPath(each))
        } catch (e: LessonException) {
            if (first == null) first = e
        }
    }
    throw first!!
}

/** 강의 폴더를 기준으로 한 상대 경로 [name]을 나눔. 폴더 밖이나 인터넷을 가리키면 던짐 */
internal fun lessonPath(name: String): List<String> {
    if ("://" in name) throw LessonException("인터넷 주소는 쓰지 않습니다: $name")
    if ('\\' in name) throw LessonException("경로는 \\ 대신 /로 적으세요: $name")
    // 쌍점은 Windows에서 드라이브나 파일의 다른 흐름을 가리킴
    if (name.startsWith('/') || ':' in name) throw LessonException("강의 폴더를 기준으로 한 상대 경로만 씁니다: $name")
    val parts = name.split('/').filter { it.isNotEmpty() && it != "." }
    if (".." in parts) throw LessonException("강의 폴더 밖의 파일은 읽지 않습니다: $name")
    if (parts.isEmpty()) throw LessonException("파일 이름이 비었습니다")
    return parts
}

/** 상한보다 많이 읽히면 던지는 흐름. 크기를 미리 알 수 없는 폴더의 파일도 막음 */
private class AtMost(
    from: InputStream,
) : FilterInputStream(from) {
    private var count = 0L

    override fun read(): Int = super.read().also { if (it >= 0) add(1) }

    override fun read(
        to: ByteArray,
        offset: Int,
        length: Int,
    ): Int = super.read(to, offset, length).also { if (it > 0) add(it) }

    override fun markSupported() = false

    private fun add(more: Int) {
        count += more
        if (count > LessonFiles.MOST_BYTES) throw IOException(LessonFiles.TOO_BIG)
    }
}
