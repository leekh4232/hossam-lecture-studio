package kr.hossam.lecturestudio.android.core.ui

import android.view.Display
import android.view.inspector.WindowInspector
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import kr.hossam.lecturestudio.android.core.model.IntRect
import java.util.concurrent.atomic.AtomicInteger

/**
 * 영상에 담을 문서 자리(ARCHITECTURE 「영상 녹화」). 문서 화면이 자리를 알리고 녹화가 받아 씀.
 * 바꾸는 것은 모두 메인 스레드이고, [area], [covered], [away]는 녹화 스레드에서도 읽음
 */
class RecordStage {
    private var owner: Any? = null

    // 지금 문서의 비율(가로/세로)
    private var document by mutableStateOf<(() -> Float)?>(null)

    /** 녹화할 문서가 화면에 있는지 */
    val hasDocument get() = document != null

    /** 녹화하는 동안 지키는 문서 자리의 비율. 녹화하지 않으면 null */
    var ratio by mutableStateOf<Float?>(null)
        private set

    /** 문서 자리. 단위는 디스플레이의 px */
    var area by mutableStateOf<IntRect?>(null)
        private set

    /** 다른 앱으로 나가 있거나 화면이 꺼졌는지 */
    @Volatile
    var away = false

    private val covers = AtomicInteger()

    /** 문서 말고 다른 것이 문서 자리에 보일 수 있는지. 메뉴와 창은 화면에 나오기 전에 창 목록에 먼저 들어감 */
    val covered get() = area == null || covers.get() > 0 || windows() != 1

    /** 강의의 문서를 그리려고 앱 안에만 둔 화면의 창은 보이지 않으므로 세지 않음 */
    private fun windows() = WindowInspector.getGlobalWindowViews().count { (it.display?.flags ?: 0) and Display.FLAG_PRIVATE == 0 }

    /** 지금 문서의 비율로 시작함. 문서가 없으면 거짓 */
    fun start(): Boolean {
        ratio = document?.invoke()?.coerceIn(NARROWEST, WIDEST)
        return ratio != null
    }

    fun stop() {
        ratio = null
    }

    /** [owner]의 문서가 화면에 나옴 */
    fun enter(
        owner: Any,
        ratio: () -> Float,
    ) {
        this.owner = owner
        document = ratio
    }

    fun place(
        owner: Any,
        area: IntRect,
    ) {
        if (owner === this.owner) this.area = area
    }

    fun leave(owner: Any) {
        if (owner !== this.owner) return
        this.owner = null
        document = null
        area = null
    }

    fun cover() {
        covers.incrementAndGet()
    }

    fun uncover() {
        covers.decrementAndGet()
    }

    private companion object {
        // 인코더가 받는 크기 안에 들게 함. 더 길쭉한 쪽은 남는 곳이 검게 보임
        const val NARROWEST = 0.4f
        const val WIDEST = 2.5f
    }
}

val LocalRecordStage = staticCompositionLocalOf { RecordStage() }

/** 이것이 있는 동안 영상은 마지막 문서 화면에 머묾. 앱의 창 안에서 문서를 덮는 것에 붙임. 따로 뜨는 창과 메뉴에는 없어도 됨 */
@Composable
fun CoversDocument() {
    val stage = LocalRecordStage.current
    DisposableEffect(stage) {
        stage.cover()
        onDispose { stage.uncover() }
    }
}

/** 문서 위에 뜨는 짧은 알림 */
@Composable
fun MessageHost(
    state: SnackbarHostState,
    modifier: Modifier = Modifier,
) = SnackbarHost(state, modifier) {
    CoversDocument()
    Snackbar(it)
}
