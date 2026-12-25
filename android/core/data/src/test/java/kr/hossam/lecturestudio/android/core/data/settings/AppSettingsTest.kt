package kr.hossam.lecturestudio.android.core.data.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kr.hossam.lecturestudio.android.core.model.InkTool
import kr.hossam.lecturestudio.android.core.model.PenKind
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppSettingsTest {
    /** 문서 두 개를 열어 두고 번갈아 펜을 바꿔도 종류마다 고른 값이 남음 */
    @Test
    fun openDocumentsShareEveryPen() =
        runBlocking {
            val settings = AppSettings(ApplicationProvider.getApplicationContext<Context>())
            val ball = settings.tools.first().withWidth(InkTool.PEN, 6f)
            settings.saveTools(ball)
            val pencil =
                settings.tools
                    .first()
                    .copy(penKind = PenKind.PENCIL)
                    .withColor(InkTool.PEN, 2)
            settings.saveTools(pencil)
            val seen = settings.tools.first()
            assertEquals(6f, seen.pens.getValue(PenKind.BALL).width)
            assertEquals(2, seen.pens.getValue(PenKind.PENCIL).color)

            // 설정에서 색 목록을 바꾸면 같은 색을 따라감
            val color = seen.style(InkTool.PEN)?.color
            settings.update { it.copy(presets = it.presets.copy(penColors = it.presets.penColors.reversed())) }
            assertEquals(
                color,
                settings.tools
                    .first()
                    .style(InkTool.PEN)
                    ?.color,
            )
        }
}
