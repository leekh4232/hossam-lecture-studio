package kr.hossam.lecturestudio.android.engine.lesson

import kr.hossam.lecturestudio.android.core.model.lesson.LessonVideo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** PC판의 `stage.rs`에 있는 시험과 같은 경우 */
class FitTest {
    private fun video(
        width: Int,
        height: Int,
    ) = LessonVideo(width, height, 30, 0)

    @Test
    fun `a slide of nearly the shape of the video fills it`() {
        val scale = fit(1278.26, 720.0, video(1920, 1080))
        assertTrue(1278.26 * scale >= 1919.999 && 720 * scale < 1083)
        assertEquals(1.5, fit(960.0, 720.0, video(1920, 1080)), 0.0)
        assertEquals(0.84375, fit(1280.0, 720.0, video(1080, 1920)), 0.0)
    }
}
