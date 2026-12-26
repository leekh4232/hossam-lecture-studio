package kr.hossam.lecturestudio.android.feature.document.lesson

import android.content.Context
import android.os.Looper
import android.webkit.WebSettings
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kr.hossam.lecturestudio.android.core.data.settings.AppSettings
import kr.hossam.lecturestudio.android.core.model.lesson.LessonFiles
import kr.hossam.lecturestudio.android.core.model.lesson.LessonKind
import kr.hossam.lecturestudio.android.core.model.lesson.LessonVideo
import kr.hossam.lecturestudio.android.engine.lesson.StageDocument
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

/** 웹뷰를 깨우는 물음에 낡은 판이라고 답하고, 물은 스레드를 적음 */
@Implements(WebSettings::class)
class OldWebView {
    companion object {
        val askedOn = mutableListOf<Looper?>()

        @Implementation
        @JvmStatic
        fun getDefaultUserAgent(context: Context): String {
            askedOn += Looper.myLooper()
            return "Chrome/87.0.0.0"
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [OldWebView::class])
class WebStageTest {
    private val files =
        object : LessonFiles {
            override fun open(
                path: List<String>,
                name: String,
            ) = "# 제목".byteInputStream()

            override fun close() = Unit
        }

    /** 다른 스레드에서 깨우면 메인 스레드에서 만드는 웹뷰와 부딪혀 앱이 꺼짐 */
    @Test
    fun theWebViewIsAskedOfItsAgeOnTheMainThread() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        val document = StageDocument("강의.md", LessonKind.FLOW, files, LessonVideo(1280, 720, 30, 0))
        val opening =
            CoroutineScope(Dispatchers.IO).async {
                runCatching { WebStage(app, AppSettings(app)).open(document) { error("not opened") } }
            }
        while (!opening.isCompleted) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        assertEquals(listOf(Looper.getMainLooper()), OldWebView.askedOn)
        assertTrue("88 이상이 필요합니다" in opening.getCompleted().exceptionOrNull()!!.message!!)
    }
}
