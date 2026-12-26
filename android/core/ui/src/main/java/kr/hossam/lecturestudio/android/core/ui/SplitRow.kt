package kr.hossam.lecturestudio.android.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/** 양 끝에 놓는 [start]와 [end]. 한 줄에 들어가지 않으면(좁은 창, 큰 글자) [end]를 다음 줄로 내림 */
@Composable
fun SplitRow(
    start: @Composable () -> Unit,
    end: @Composable () -> Unit,
) = FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
    start()
    end()
}
