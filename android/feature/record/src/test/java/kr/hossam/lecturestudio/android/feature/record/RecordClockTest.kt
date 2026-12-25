package kr.hossam.lecturestudio.android.feature.record

import org.junit.Assert.assertEquals
import org.junit.Test

class RecordClockTest {
    /** 앱을 나갔다 온 뒤에 늦게 내보낸 화면도 이은 자리에서 이어짐 */
    @Test
    fun delayedFramesContinueWhereTheVideoStopped() {
        val clock = RecordClock()
        clock.start(1_000_000)
        clock.pause(3_000_000)
        clock.resume(9_000_000)
        assertEquals(1_850_000, clock.timeOf(2_850_000))
        assertEquals(2_000_000, clock.timeOf(9_000_000))
        assertEquals(2_033_333, clock.timeOf(9_033_333))
    }

    private val clock = RecordClock().apply { start(1_000) }

    @Test
    fun startsAtZero() {
        assertEquals(0, clock.timeOf(900))
        assertEquals(0, clock.timeOf(1_000))
        assertEquals(500, clock.timeOf(1_500))
    }

    @Test
    fun pausedTimeIsLeftOut() {
        clock.pause(2_000)
        assertEquals(1_000, clock.timeOf(5_000))
        clock.resume(6_000)
        assertEquals(1_000, clock.timeOf(6_000))
        assertEquals(1_500, clock.timeOf(6_500))
        clock.pause(7_000)
        clock.resume(9_000)
        assertEquals(2_100, clock.timeOf(9_100))
    }

    @Test
    fun framesThatComeLateKeepTheirPlace() {
        clock.pause(2_000)
        clock.resume(6_000)
        // 멈추기 전의 화면이 이어서 한 뒤에 나옴
        assertEquals(900, clock.timeOf(1_900))
        // 멈춘 동안의 화면은 멈춘 때로
        assertEquals(1_000, clock.timeOf(3_000))
    }
}
