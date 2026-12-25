package kr.hossam.lecturestudio.android.feature.feedback

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

/** 등록될 때까지 지킬 글 */
@Serializable
internal data class Draft(
    val title: String = "",
    val body: String = "",
    /** 보냈지만 결과를 모름. 이미 등록됐을 수 있음 */
    val uncertain: Boolean = false,
) {
    val isEmpty get() = title.isBlank() && body.isBlank() && !uncertain
}

internal class DraftFile(
    private val file: File,
) {
    private var written: Draft? = null

    fun read(): Draft =
        try {
            if (file.exists()) Json.decodeFromString<Draft>(file.readText()) else Draft()
        } catch (_: IOException) {
            Draft()
        } catch (_: SerializationException) {
            Draft()
        }

    /** [latest]가 주는 글을 씀. 여러 스레드에서 불러도 마지막에 쓴 것이 가장 새 글임. 쓰지 못해도 글은 화면에 남으므로 멈추지 않음 */
    fun write(latest: () -> Draft): Unit =
        synchronized(this) {
            val draft = latest()
            if (draft == written) return
            try {
                if (draft.isEmpty) file.delete() else file.replaceWith(Json.encodeToString(draft).toByteArray())
                written = draft
            } catch (_: IOException) {
                written = null
            }
        }
}
