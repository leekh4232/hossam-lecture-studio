package kr.hossam.lecturestudio.android.feature.document.lesson

import android.graphics.RectF
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kr.hossam.lecturestudio.android.core.ui.R

/** 멈춤 문제의 답을 기다리거나 정답을 보인 채 멈춰 있을 때, 그림의 보기 위에 겹치는 누르는 자리와 다음으로 가는 단추 */
@Composable
internal fun QuizKeys(
    viewModel: LessonViewModel,
    ready: LessonLoad.Ready,
) {
    val timed = ready.opened.times.scenes[viewModel.scene]
    val quiz = timed.scene.quiz ?: return
    val t = viewModel.now
    if (t < timed.asked) return
    val asking = t < timed.answered
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val video = ready.opened.lesson!!.video
        val placed = placeOf(Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat()), video.width, video.height)
        ready.picture.choicesAt(t).forEachIndexed { i, box ->
            val label = "${i + 1}. ${quiz.choices[i]}"
            Box(
                Modifier
                    .over(box, placed)
                    .clickable(role = Role.Button) { viewModel.pick(i + 1) }
                    .semantics { contentDescription = label },
            )
        }
        // 마지막 장면의 정답에서는 갈 곳이 없음
        if (asking || timed.end < ready.opened.times.total) {
            Button(viewModel::goOn, Modifier.align(Alignment.BottomEnd).padding(16.dp)) {
                Text(stringResource(if (asking) R.string.lesson_quiz_skip else R.string.lesson_quiz_next))
            }
        }
    }
}

@Composable
private fun Modifier.over(
    box: RectF,
    placed: Placed,
): Modifier =
    with(LocalDensity.current) {
        offset((placed.left + box.left * placed.scale).toDp(), (placed.top + box.top * placed.scale).toDp())
            .size((box.width() * placed.scale).toDp(), (box.height() * placed.scale).toDp())
    }
