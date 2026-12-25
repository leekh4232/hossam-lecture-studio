package kr.hossam.lecturestudio.android.core.ui

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.editableText
import androidx.compose.ui.semantics.inputText
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString

/**
 * 암호 칸의 접근성 정보에 넣은 글자 대신 글자 수만큼의 점을 실음.
 * Compose 1.13.1의 암호 칸은 화면에서만 가리고 접근성 정보에는 넣은 글자를 그대로 내보냄.
 * 암호 표시, 이름, 커서, 넣기 동작은 그대로라 화면 읽기로 계속 쓸 수 있음
 */
fun Modifier.maskedPassword(state: TextFieldState): Modifier =
    semantics {
        val dots = AnnotatedString("•".repeat(state.text.length))
        inputText = dots
        editableText = dots
    }
