package kr.hossam.lecturestudio.android.feature.record

import android.content.Context
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.view.Display
import android.view.Surface
import kr.hossam.lecturestudio.android.core.ui.RecordStage

/**
 * 화면 전체를 받아 [stage]의 문서 자리만 [output]에 초당 30장으로 그림(ARCHITECTURE 「영상 녹화」). 다른 것이 문서를 덮는 동안에는 마지막 문서 화면을 되풀이함.
 * 만든 뒤에는 [start]한 스레드에서만 부르고, 그 스레드에서 [stop]한 뒤 [release]함. 시각은 모두 마이크로초
 */
internal class StageCamera(
    private val context: Context,
    private val projection: MediaProjection,
    private val stage: RecordStage,
    output: Surface,
    size: Pair<Int, Int>,
) {
    private val gl = CropGl(output, size.first, size.second, FrameDelay.SLOTS)
    private val watch = StageWatch()
    private val delay = FrameDelay()
    private val main = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
    private var display: VirtualDisplay? = null
    private var screen = 0 to 0
    private var nextAt = 0L

    // 이보다 이른 화면은 내보내지 않음
    private var from = 0L

    /** 문서 화면을 한 장이라도 내보냄 */
    var begun = false
        private set

    fun start(
        name: String,
        now: Long,
    ) {
        gl.attach()
        from = now
        screen = screenSize()
        gl.resizeInput(screen.first, screen.second)
        display =
            projection.createVirtualDisplay(
                name,
                screen.first,
                screen.second,
                context.resources.displayMetrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                gl.input,
                null,
                null,
            )
    }

    /** 문서만 보이는지. 멈춘 동안에도 불러야 다시 이을 때를 앎 */
    fun isClear(now: Long): Boolean {
        followScreen()
        return watch.isClear(now, stage.covered, screen to stage.area)
    }

    /** 때가 되었으면 화면 한 장을 받아 넘김 */
    fun tick(now: Long) {
        if (now < nextAt) return
        nextAt = maxOf(nextAt + FRAME, now)
        gl.latch()
        // 집은 뒤에 보아야 함. 메뉴가 담긴 화면을 집었다면 메뉴는 이미 창 목록에 있음
        val clear = isClear(now)
        val area = stage.area
        val shown = delay.next(now)
        if (!clear || area == null) {
            delay.drop()
        } else if (gl.hasScreen) {
            delay.add(now)?.let { gl.keep(it, cropCorners(area, screen)) }
        }
        val at = now - FrameDelay.DELAY
        if (shown != null && at >= from) {
            gl.show(shown, at * 1_000)
            begun = true
        }
    }

    /** 받는 곳을 떼면 화면이 오지 않음 */
    fun pause() {
        display?.surface = null
        delay.drop()
        gl.forget()
    }

    /** 다시 붙이면 지금 화면부터 옴 */
    fun resume(now: Long) {
        from = now
        display?.surface = gl.input
    }

    fun stop() {
        display?.release()
        gl.detach()
    }

    fun release() = gl.release()

    /** 화면이 돌면 받는 크기도 맞춤. 그러지 않으면 작게 줄어 옴 */
    private fun followScreen() {
        val now = screenSize()
        if (now == screen) return
        screen = now
        gl.resizeInput(now.first, now.second)
        display?.resize(now.first, now.second, context.resources.displayMetrics.densityDpi)
    }

    private fun screenSize(): Pair<Int, Int> {
        val size = Point()
        @Suppress("DEPRECATION")
        main.getRealSize(size)
        return size.x to size.y
    }

    private companion object {
        const val FRAME = 1_000_000L / 30
    }
}
