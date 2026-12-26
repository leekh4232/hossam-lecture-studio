package kr.hossam.lecturestudio.android.engine.lesson

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import kotlinx.coroutines.MainScope
import kr.hossam.lecturestudio.android.core.data.files.DocumentFiles
import kr.hossam.lecturestudio.android.core.data.files.SharedStorage
import kr.hossam.lecturestudio.android.engine.api.DocumentEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
@Config(application = MakeServiceTest.App::class)
class MakeServiceTest {
    class App :
        Application(),
        VideoMakerOwner {
        override val videoMaker by lazy {
            val opener =
                LessonOpener(
                    DocumentFiles(contentResolver, SharedStorage(this)),
                    unused<DocumentEngine>(),
                    unused<LessonStage>(),
                    File("."),
                )
            VideoMaker(this, opener, MainScope())
        }

        private inline fun <reified T> unused() =
            Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, _, _ -> error("not used") } as T
    }

    @Test
    fun theTimeLimitIsToldAsTheServiceEnds() {
        val service = Robolectric.buildService(MakeService::class.java).create().get()
        service.onTimeout(1, 0)
        assertTrue(shadowOf(service as Service).isStoppedBySelf)
        val notifications = RuntimeEnvironment.getApplication().getSystemService(NotificationManager::class.java)
        val told =
            notifications.activeNotifications
                .single()
                .notification.extras
        assertEquals("영상을 만들지 못했습니다", told.getString(Notification.EXTRA_TITLE))
        assertEquals("안드로이드가 하루에 허락하는 시간을 넘어 멈췄습니다", told.getString(Notification.EXTRA_TEXT))
    }
}
