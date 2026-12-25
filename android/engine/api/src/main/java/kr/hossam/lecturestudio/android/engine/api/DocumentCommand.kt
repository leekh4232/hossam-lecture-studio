package kr.hossam.lecturestudio.android.engine.api

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 문서를 바꾸는 명령 하나. 임시 보관 기록에 한 줄로 적히고, 같은 파일을 다시 열어 같은 차례로 실행하면
 * 같은 상태가 됨(ARCHITECTURE 「임시 보관: 명령 기록」). 하위 명령의 `@SerialName`은 기록 파일에 남으므로 바꾸지 않음
 */
@Serializable
sealed interface DocumentCommand

/** 줄바꿈이 없는 JSON 한 줄 */
fun DocumentCommand.encode(): String = Json.encodeToString(DocumentCommand.serializer(), this)

/** [encode]한 줄을 되돌림. 쓰다 만 줄이나 모르는 명령이면 null */
fun decodeCommand(line: String): DocumentCommand? =
    try {
        Json.decodeFromString(DocumentCommand.serializer(), line)
    } catch (_: IllegalArgumentException) {
        null
    }

/** 이 차례로 실행한 뒤 남은 변경 수. 실행 취소는 하나를 빼고 다시 실행은 하나를 더함. 모르는 명령(null)도 하나로 셈 */
fun List<DocumentCommand?>.changeCount(): Int = size - 2 * count { it == AnnotCommand.Undo }
