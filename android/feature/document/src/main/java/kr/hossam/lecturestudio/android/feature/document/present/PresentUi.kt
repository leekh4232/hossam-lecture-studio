package kr.hossam.lecturestudio.android.feature.document.present

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.delay
import kr.hossam.lecturestudio.android.core.data.settings.ShortcutAction
import kr.hossam.lecturestudio.android.core.ui.hasModifier
import kr.hossam.lecturestudio.android.core.ui.isFingerOnEdge
import kr.hossam.lecturestudio.android.feature.document.DocumentLoad
import kr.hossam.lecturestudio.android.feature.document.DocumentViewModel
import kr.hossam.lecturestudio.android.feature.document.ink.InkSession
import kr.hossam.lecturestudio.android.feature.document.ink.PresentBar
import kr.hossam.lecturestudio.android.feature.document.ink.actionOf
import kr.hossam.lecturestudio.android.feature.document.ink.heldTool
import kr.hossam.lecturestudio.android.feature.document.ink.inkColor
import kr.hossam.lecturestudio.android.feature.document.ink.swatchEdge

/** 잠깐 나왔다 숨는 도구 막대. 만질 때마다 [show]로 시간을 다시 잼 */
@Stable
internal class PresentBarState {
    var shown by mutableStateOf(false)
        private set
    private var turn by mutableIntStateOf(0)

    fun show() {
        turn++
    }

    /** 발표를 시작할 때도 한 번 보임 */
    @Composable
    fun HideLater() {
        LaunchedEffect(turn) {
            shown = true
            delay(BAR_MS)
            shown = false
        }
    }
}

/** 화면 가장자리에 손가락을 대면 도구 막대를 보임. 입력은 그대로 아래로 보냄 */
internal fun Modifier.showBarFromEdge(bar: PresentBarState) = showBarOnDown(bar) { isFingerOnEdge(it) }

private fun Modifier.showBarOnDown(
    bar: PresentBarState,
    accepts: PointerInputScope.(PointerInputChange) -> Boolean = { true },
) = pointerInput(bar) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (this@pointerInput.accepts(down)) bar.show()
    }
}

/** S30에서 쪽 위에 겹치는 것: 왼쪽 아래 지금 도구, 아래 가운데 도구 막대. 쪽 번호는 문서 화면의 것을 씀 */
@Composable
internal fun BoxScope.PresentOverlay(
    session: InkSession,
    bar: PresentBarState,
    onBlankPage: () -> Unit,
    onEnd: () -> Unit,
    record: @Composable () -> Unit,
) {
    HeldTool(session, bar::show, Modifier.align(Alignment.BottomStart).padding(16.dp))
    if (bar.shown) {
        val place = Modifier.align(Alignment.BottomCenter).padding(bottom = 64.dp)
        PresentBar(session, onBlankPage, onEnd, record, place.showBarOnDown(bar))
    }
}

/** 지금 도구와 색. 누르면 도구 막대가 나와, 가장자리를 밀기 어려워도 쓸 수 있음 */
@Composable
private fun HeldTool(
    session: InkSession,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val (icon, label) = session.heldTool()
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            Arrangement.spacedBy(8.dp),
            Alignment.CenterVertically,
        ) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(18.dp))
            Text(stringResource(label), fontSize = 13.sp)
            session.styleOf(session.held)?.let {
                Box(Modifier.size(14.dp).background(inkColor(it.color), CircleShape).border(1.dp, swatchEdge(), CircleShape))
            }
        }
    }
}

/**
 * 보이는 동안 시스템 막대를 숨김. 화면 끝을 밀면 잠깐 나옴.
 * [recording]이면 막대가 나온 것을 앱이 알 수 있는 방식으로 바꾸고(잠깐 나오는 막대는 알려지지 않음), 나온 뒤 도로 숨기는 것도 여기서 함
 */
@Composable
internal fun HideSystemBars(recording: Boolean) {
    val window = LocalActivity.current?.window ?: return
    val view = LocalView.current
    val bars = remember(window, view) { WindowCompat.getInsetsController(window, view) }
    val types = WindowInsetsCompat.Type.systemBars()
    DisposableEffect(bars) {
        bars.hide(types)
        onDispose { bars.show(types) }
    }
    LaunchedEffect(bars, recording) {
        bars.systemBarsBehavior =
            if (recording) {
                WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
            } else {
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
    }
    if (!recording) return
    val density = LocalDensity.current
    val shown = WindowInsets.systemBars.run { getTop(density) + getBottom(density) > 0 }
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(bars, shown, focused) {
        if (!shown || !focused) return@LaunchedEffect
        delay(BAR_MS)
        bars.hide(types)
    }
}

/** 발표 모드의 단축키: 시작과 끝, 지워지는 펜, 빈 칠판 쪽(빈 쪽 추가는 `onBlankPageKey`). [recording]이면 끝내지 않음. 받아 쓴 키면 참 */
internal fun DocumentViewModel.onPresentKey(
    event: KeyEvent,
    ready: DocumentLoad.Ready,
    recording: Boolean,
): Boolean {
    val session = ready.ink
    if (event.type != KeyEventType.KeyDown || event.hasModifier || session.isWriting) return false
    val act: () -> Unit =
        if (session.presenting == null) {
            if (session.actionOf(event) != ShortcutAction.PRESENT) return false
            ({ present(true) })
        } else {
            when (session.actionOf(event)) {
                ShortcutAction.PRESENT, ShortcutAction.VIEW -> ({ if (!recording) present(false) })
                ShortcutAction.FADING -> session::pickFading
                ShortcutAction.BOARD -> ({ addBlankPage(session.canvas.page + 1, show = true) })
                // 글 상자는 발표 모드에 두지 않음
                ShortcutAction.TEXT -> ({})
                else -> return false
            }
        }
    if (event.nativeKeyEvent.repeatCount == 0) act()
    return true
}

private const val BAR_MS = 3_000L
