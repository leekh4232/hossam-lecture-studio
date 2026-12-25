package kr.hossam.lecturestudio.android.core.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp

/** 가로 배치인지(ARCHITECTURE 「화면 방향과 크기」) */
@Composable
fun isWide() = LocalWindowInfo.current.containerSize.let { it.width > it.height }

/** 화면의 본문 [content]와 옆 칸 [side]. 가로는 옆 칸이 본문을 밀어내고 세로는 가림막과 함께 본문 위에 겹침 */
@Composable
fun SideLayout(
    open: Boolean,
    onClose: () -> Unit,
    side: @Composable (Modifier) -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    if (isWide()) {
        Row(Modifier.fillMaxSize()) {
            if (open) side(Modifier.width(280.dp).fillMaxHeight())
            Box(Modifier.weight(1f).fillMaxHeight(), content = content)
        }
        return
    }
    Box(Modifier.fillMaxSize()) {
        content()
        AnimatedVisibility(open, enter = fadeIn(), exit = fadeOut()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.scrim)
                    .clickable(interactionSource = null, indication = null, onClick = onClose),
            )
        }
        AnimatedVisibility(open, enter = slideInHorizontally { -it }, exit = slideOutHorizontally { -it }) {
            side(Modifier.width(320.dp).fillMaxHeight().shadow(8.dp))
        }
    }
}
