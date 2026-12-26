package kr.hossam.lecturestudio.android.feature.document.ink

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kr.hossam.lecturestudio.android.core.model.FloatRect
import kr.hossam.lecturestudio.android.core.model.PageSize
import kr.hossam.lecturestudio.android.core.model.Pt
import kr.hossam.lecturestudio.android.engine.api.AnnotCommand
import kr.hossam.lecturestudio.android.engine.api.FormField
import kr.hossam.lecturestudio.android.engine.api.PageAnnot

/** 글을 쓰려고 열어 둔 칸. 한 번에 하나만 열림 */
@Stable
internal sealed interface Editor {
    val page: Int
    val state: TextFieldState

    /** 쓴 것을 문서에 넣을 명령. 바꾼 것이 없으면 null */
    fun command(): AnnotCommand?
}

/** 글 상자(S15). [annot]이 null이면 새 글 상자이고, [rect]의 왼쪽 위에서 시작해 오른쪽 끝(쪽의 끝)까지 쓸 수 있음 */
@Stable
internal class TextEditor(
    override val page: Int,
    val rect: FloatRect,
    size: Float,
    color: Int,
    val annot: PageAnnot? = null,
) : Editor {
    override val state = TextFieldState(annot?.text.orEmpty())
    var size by mutableFloatStateOf(size)
    var color by mutableIntStateOf(color)

    /** 화면에서 글이 차지한 크기(pt) */
    var laidOut by mutableStateOf(PageSize(0f, 0f))

    override fun command(): AnnotCommand? {
        val text = state.text.toString().removeSuffix("\n")
        val bottom = rect.top + laidOut.height
        if (annot == null) {
            if (text.isBlank()) return null
            // PDF의 글자는 화면의 글자보다 조금 넓을 수 있음
            val right = rect.left + laidOut.width * 1.06f + ROOM
            val box = rect.copy(right = minOf(right, rect.right), bottom = bottom + ROOM)
            return AnnotCommand.Write(page, box, text, size, color, wrap = right > rect.right)
        }
        if (text.isBlank()) return AnnotCommand.Delete(page, annot.ref)
        val resized = size != annot.textSize
        if (text == annot.text && !resized && bottom <= rect.bottom) return null
        return AnnotCommand.Contents(page, annot.ref, text, rect.copy(bottom = bottom + ROOM), size.takeIf { resized })
    }

    private companion object {
        /** 글 둘레에 더 두는 자리(pt) */
        const val ROOM = 2f
    }
}

/** 붙임 메모. [annot]이 null이면 [at]을 왼쪽 위로 하는 새 메모 */
@Stable
internal class NoteEditor(
    override val page: Int,
    val at: Pt,
    val annot: PageAnnot? = null,
    val editable: Boolean = true,
) : Editor {
    override val state = TextFieldState(annot?.text.orEmpty())

    override fun command(): AnnotCommand? {
        val text = state.text.toString()
        return when {
            !editable || text == annot?.text -> null
            annot != null -> AnnotCommand.Contents(page, annot.ref, text)
            text.isBlank() -> null
            else -> AnnotCommand.AddNote(page, at.x, at.y, text)
        }
    }
}

/** 양식의 글 칸이나 고르기 칸 */
@Stable
internal class FieldEditor(
    override val page: Int,
    val field: FormField,
) : Editor {
    override val state = TextFieldState(field.value)

    override fun command(): AnnotCommand? {
        val value = state.text.toString()
        return if (value == field.value) null else AnnotCommand.Fill(page, field.ref, value)
    }
}
