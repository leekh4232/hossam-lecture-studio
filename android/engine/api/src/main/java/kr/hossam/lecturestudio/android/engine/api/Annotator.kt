package kr.hossam.lecturestudio.android.engine.api

import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kr.hossam.lecturestudio.android.core.model.FloatRect
import kr.hossam.lecturestudio.android.core.model.InkStyle
import kr.hossam.lecturestudio.android.core.model.Outcome
import kr.hossam.lecturestudio.android.core.model.Pt
import kr.hossam.lecturestudio.android.core.model.ShapeKind

/** 쪽 위 주석을 읽고 바꿈(ARCHITECTURE 「판서와 주석」). 명령 하나가 실행 취소 한 단계임 */
interface Annotator {
    /** 문서 권한이 주석 달기를 허락하는지 */
    val canAnnotate: Boolean

    /** 문서 권한이 양식 채우기를 허락하는지. 주석 달기를 허락하면 양식도 채울 수 있음 */
    val canFill: Boolean

    val history: StateFlow<EditHistory>

    /** [page]에서 앱이 고칠 수 있는 주석과 읽을 수 있는 메모. 아래에 있는 것부터. 읽지 못하면 빈 목록 */
    suspend fun annots(page: Int): List<PageAnnot>

    /** [page]에서 채울 수 있는 양식 칸. 읽지 못하면 빈 목록 */
    suspend fun fields(page: Int): List<FormField>

    suspend fun run(command: AnnotCommand): Outcome<Edited>
}

data class EditHistory(
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
)

/** 바꾼 결과 */
data class Edited(
    /** 다시 그릴 쪽. null이면 모든 쪽 */
    val page: Int?,
    /** 만들었거나 선을 더한 주석의 [PageAnnot.ref] */
    val ref: Int? = null,
    /** 거짓이면 바뀐 것이 없음(지우개가 아무 선에도 닿지 않음 등). 실행 취소 단계도 생기지 않음 */
    val changed: Boolean = true,
    /** 참이면 쪽이 바뀌어 쪽 번호와 크기를 다시 읽어야 함. 쪽 바꾸기를 실행 취소하거나 다시 실행했을 때 */
    val repaged: Boolean = false,
)

/** 종류마다 앱이 할 수 있는 일이 다름. 지우기는 모두 됨 */
enum class AnnotKind(
    val moves: Boolean,
    val resizes: Boolean = false,
    val turns: Boolean = false,
    val recolors: Boolean = false,
    /** 선 굵기를 바꿈 */
    val widens: Boolean = false,
) {
    INK(moves = true, resizes = true, turns = true, recolors = true, widens = true),

    /** 사각형, 원, 선, 다각형, 꺾은선 */
    SHAPE(moves = true, resizes = true, recolors = true, widens = true),

    /** 강조, 밑줄, 취소선, 물결 밑줄 */
    MARK(moves = false, recolors = true),
    TEXT_BOX(moves = true, resizes = true, recolors = true),
    NOTE(moves = true, recolors = true),

    /** 앱이나 PC판이 넣은 그림. 크기를 바꿔도 가로세로 비율은 그대로임 */
    PICTURE(moves = true, resizes = true, turns = true),
}

/** 쪽 위 주석 하나. 자리는 쪽 좌표 */
data class PageAnnot(
    /** 문서 안에서 이 주석을 가리키는 번호 */
    val ref: Int,
    val kind: AnnotKind,
    val rect: FloatRect,
    /** 누르면 고를 자리. 글자 표시는 줄마다 하나, 나머지는 [rect] 하나 */
    val areas: List<FloatRect>,
    val style: InkStyle,
    /** [AnnotKind.INK]의 선 */
    val lines: List<List<Pt>> = emptyList(),
    /** 글 상자나 메모의 글 */
    val text: String = "",
    /** 글 상자의 글자 크기(pt) */
    val textSize: Float = 0f,
    val picture: PictureInfo? = null,
    /** 마지막으로 고친 때(ms) */
    val modified: Long = 0,
    /** 거짓이면 만든 프로그램이 잠가 읽기만 하는 메모 */
    val editable: Boolean = true,
    /** [AnnotKind.MARK]의 종류. 물결 밑줄은 밑줄로 침 */
    val mark: MarkKind? = null,
)

/** 넣은 그림. [source]는 문서 안 그림의 번호, [width]와 [height]는 돌리기 전 크기, [degrees]는 시계 방향으로 돌아간 각도 */
data class PictureInfo(
    val source: Int,
    val width: Float,
    val height: Float,
    val degrees: Float,
)

enum class MarkKind { HIGHLIGHT, UNDERLINE, STRIKE_OUT }

enum class FieldKind { TEXT, CHECK, RADIO, COMBO, LIST }

/** 양식 칸 하나. 자리는 쪽 좌표 */
data class FormField(
    val ref: Int,
    val kind: FieldKind,
    val rect: FloatRect,
    val label: String,
    val value: String,
    /** 고를 수 있는 값. [FieldKind.COMBO]와 [FieldKind.LIST]만 */
    val options: List<String> = emptyList(),
    val multiline: Boolean = false,
    val password: Boolean = false,
    /** 0이면 한도 없음 */
    val maxLength: Int = 0,
    /** 글자 크기(pt). 0이면 칸 크기에 맞춤 */
    val textSize: Float = 0f,
)

/**
 * 주석을 바꾸는 명령 하나. 자리는 쪽 좌표. 임시 보관이 적어 두었다가 같은 차례로 다시 실행할 수 있게
 * 다시 실행하는 데 필요한 값만 둠
 */
@Serializable
sealed interface AnnotCommand : DocumentCommand {
    /** 바꿀 쪽. 실행 취소와 다시 실행은 해 봐야 알므로 null */
    val page: Int?

    /** 붙임 메모 하나. [x], [y]는 메모 아이콘의 왼쪽 위 */
    @Serializable
    @SerialName("note")
    data class AddNote(
        override val page: Int,
        val x: Float,
        val y: Float,
        val text: String,
    ) : AnnotCommand

    /** [joinTo]가 있으면 그 판서에 선을 더하고, 없거나 사라졌으면 새 판서를 만듦 */
    @Serializable
    @SerialName("ink")
    data class Ink(
        override val page: Int,
        val lines: List<List<Pt>>,
        val style: InkStyle,
        val joinTo: Int? = null,
    ) : AnnotCommand

    /** [from]과 [to] 사이 글을 형광펜으로 칠함. 글자 정보가 없는 쪽이면 [orElse]를 그림 */
    @Serializable
    @SerialName("highlight")
    data class Highlight(
        val from: Pt,
        val to: Pt,
        val orElse: Ink,
    ) : AnnotCommand {
        override val page get() = orElse.page
    }

    /**
     * 판서에서 [path] 둘레 [radius] 안을 지움. [part]면 지나간 부분만, 아니면 닿은 획 전체.
     * [marks]면 글자에 맞춘 형광펜도 지움. 이 값이 없는 옛 임시 보관은 적을 때처럼 판서만 지움
     */
    @Serializable
    @SerialName("erase")
    data class Erase(
        override val page: Int,
        val path: List<Pt>,
        val radius: Float,
        val part: Boolean,
        val marks: Boolean = false,
    ) : AnnotCommand

    /** 쪽의 판서(펜 선과 자유 형광펜)를 모두 지움. 다른 주석은 남김 */
    @Serializable
    @SerialName("clear_ink")
    data class ClearInk(
        override val page: Int,
    ) : AnnotCommand

    /** [to]에 맞게 옮기고 늘림. [AnnotKind.resizes]가 아니면 크기는 그대로여야 함 */
    @Serializable
    @SerialName("move")
    data class Move(
        override val page: Int,
        val ref: Int,
        val to: FloatRect,
    ) : AnnotCommand

    /** 판서를 가운데를 축으로 시계 방향으로 돌림 */
    @Serializable
    @SerialName("turn")
    data class Turn(
        override val page: Int,
        val ref: Int,
        val degrees: Float,
    ) : AnnotCommand

    @Serializable
    @SerialName("color")
    data class Color(
        override val page: Int,
        val ref: Int,
        val color: Int,
    ) : AnnotCommand

    @Serializable
    @SerialName("width")
    data class Width(
        override val page: Int,
        val ref: Int,
        val width: Float,
    ) : AnnotCommand

    @Serializable
    @SerialName("delete")
    data class Delete(
        override val page: Int,
        val ref: Int,
    ) : AnnotCommand

    /** 글자를 칠하거나 줄을 그음. [areas]는 줄마다 하나 */
    @Serializable
    @SerialName("mark")
    data class Mark(
        override val page: Int,
        val kind: MarkKind,
        val areas: List<FloatRect>,
        val color: Int,
    ) : AnnotCommand

    /** 새 글 상자. [rect]는 화면에서 글이 차지한 자리이고, 엔진이 PDF에 그려질 글에 맞게 넓힘. [wrap]이면 [rect]의 폭에서 줄을 바꿈 */
    @Serializable
    @SerialName("text")
    data class Write(
        override val page: Int,
        val rect: FloatRect,
        val text: String,
        val size: Float,
        val color: Int,
        val wrap: Boolean = false,
    ) : AnnotCommand

    /** 글 상자나 메모의 글을 바꿈. [rect]와 [size]는 글 상자만 씀 */
    @Serializable
    @SerialName("contents")
    data class Contents(
        override val page: Int,
        val ref: Int,
        val text: String,
        val rect: FloatRect? = null,
        val size: Float? = null,
    ) : AnnotCommand

    /** [from]에서 [to]까지 끌어 그린 도형. 화살표는 [to]를 가리킴 */
    @Serializable
    @SerialName("shape")
    data class Shape(
        override val page: Int,
        val kind: ShapeKind,
        val from: Pt,
        val to: Pt,
        val color: Int,
    ) : AnnotCommand

    /** 그림. [rect]는 돌리기 전 자리. 새 그림은 [data](JPEG나 PNG의 Base64), 복사한 그림은 [source]([PictureInfo.source])로 넣음 */
    @Serializable
    @SerialName("picture")
    data class Picture(
        override val page: Int,
        val rect: FloatRect,
        val degrees: Float = 0f,
        val data: String? = null,
        val source: Int? = null,
    ) : AnnotCommand

    /** 글·고르기 양식 칸에 값을 넣음 */
    @Serializable
    @SerialName("field")
    data class Fill(
        override val page: Int,
        val ref: Int,
        val value: String,
    ) : AnnotCommand

    /** 체크·라디오 칸을 누름 */
    @Serializable
    @SerialName("toggle")
    data class Toggle(
        override val page: Int,
        val ref: Int,
    ) : AnnotCommand

    @Serializable
    @SerialName("undo")
    data object Undo : AnnotCommand {
        override val page: Int? get() = null
    }

    @Serializable
    @SerialName("redo")
    data object Redo : AnnotCommand {
        override val page: Int? get() = null
    }
}
