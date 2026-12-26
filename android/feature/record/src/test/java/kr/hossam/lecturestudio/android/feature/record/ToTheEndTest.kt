package kr.hossam.lecturestudio.android.feature.record

import android.app.Application
import android.content.Context
import android.content.Intent
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import kr.hossam.lecturestudio.android.core.data.files.ClassFolders
import kr.hossam.lecturestudio.android.core.data.files.SharedStorage
import kr.hossam.lecturestudio.android.core.model.classroom.ClassTelling
import kr.hossam.lecturestudio.android.core.ui.ClassView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import java.io.File
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** 놓는 데 시간이 걸리고, 켜는 사이에 시험이 [stopped]를 부를 때까지 기다리는 마이크 */
@Implements(AudioRecord::class)
class SlowMicrophone {
    private var isOn = false

    @Implementation
    fun startRecording() {
        opening.countDown()
        stopped.await(10, TimeUnit.SECONDS)
        isOn = true
    }

    @Implementation
    fun getRecordingState() = if (isOn) AudioRecord.RECORDSTATE_RECORDING else AudioRecord.RECORDSTATE_STOPPED

    @Implementation
    fun release() {
        // 금방 끝나면 기다리지 않고 이어 가서, 취소된 작업이 뒤의 일을 건너뛰는지 볼 수 없음
        Thread.sleep(100)
        released++
    }

    /** 원래는 여기서도 놓으므로, 앞의 시험이 쓴 것이 치워질 때 함께 세어짐 */
    @Implementation
    fun finalize() = Unit

    companion object {
        lateinit var opening: CountDownLatch
        lateinit var stopped: CountDownLatch

        @Volatile
        var released = 0
    }
}

/** 마이크를 여는 사이에 그만두어도 연 것을 모두 놓음 */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [SlowMicrophone::class])
class ToTheEndTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Before
    fun setUp() {
        SlowMicrophone.opening = CountDownLatch(1)
        SlowMicrophone.stopped = CountDownLatch(1)
        SlowMicrophone.released = 0
    }

    /** 메인 스레드에 온 일을 하며 [isDone]이 되기를 기다림 */
    private fun waitFor(isDone: () -> Boolean) {
        val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!isDone()) {
            assertTrue("끝나지 않음", System.nanoTime() < until)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
    }

    @Test
    fun `a recording stopped while it gets ready gives the screen back`() {
        var stops = 0
        val recorder = ScreenRecorder(app).apply { stage.enter(this) { 1f } }
        recorder.begin(code = -1, Intent(), SoundChoice(mic = true, device = false), document = "문서")
        recorder.start(projection { stops++ })
        waitFor { SlowMicrophone.opening.count == 0L }
        recorder.finish()
        SlowMicrophone.stopped.countDown()
        waitFor { !recorder.state.value.busy }
        assertEquals(1, stops)
        assertEquals(1, SlowMicrophone.released)
    }

    /** 시스템의 화면 녹화. 그만두면 [onStop]을 부름 */
    private fun projection(onStop: () -> Unit): MediaProjection {
        val system = Class.forName("android.media.projection.IMediaProjection")
        val answers =
            Proxy.newProxyInstance(system.classLoader, arrayOf(system)) { _, method, _ ->
                if (method.name == "stop") onStop()
                when (method.returnType) {
                    Boolean::class.java -> false
                    Int::class.java -> 0
                    else -> null
                }
            }
        return MediaProjection::class.java
            .getDeclaredConstructor(Context::class.java, system)
            .apply { isAccessible = true }
            .newInstance(app, answers)
    }

    @Test
    fun `a class stopped while the microphone opens gives it back`() {
        val view =
            object : ClassView {
                override val name = "수업.pdf"
                var isOver = false

                override suspend fun beside() = null

                override suspend fun begin(
                    folder: File,
                    title: String,
                    tell: ClassTelling,
                ) = "$title.pdf"

                override suspend fun end() {
                    isOver = true
                }
            }
        val folders = ClassFolders(SharedStorage(app), File(folder.root, "left"))
        val keeper = ClassKeeper(app, folders)
        keeper.begin(view)
        waitFor { SlowMicrophone.opening.count == 0L }
        keeper.end()
        SlowMicrophone.stopped.countDown()
        waitFor { keeper.state.value is ClassState.Idle }
        assertEquals(1, SlowMicrophone.released)
        assertTrue(view.isOver)
        assertEquals(emptyList<File>(), folders.left)
    }
}
