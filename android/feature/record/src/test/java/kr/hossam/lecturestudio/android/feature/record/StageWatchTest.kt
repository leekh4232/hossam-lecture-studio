package kr.hossam.lecturestudio.android.feature.record

import kr.hossam.lecturestudio.android.core.model.IntRect
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StageWatchTest {
    @Test
    fun menuIsLeftOutUntilItHasFadedAway() {
        val watch = StageWatch()
        assertTrue(watch.isClear(0, covered = false, "a"))
        assertFalse(watch.isClear(100_000, covered = true, "a"))
        assertFalse(watch.isClear(200_000, covered = false, "a"))
        assertFalse(watch.isClear(1_099_999, covered = false, "a"))
        assertTrue(watch.isClear(1_100_000, covered = false, "a"))
    }

    @Test
    fun turnedScreenIsLeftOutUntilItSettles() {
        val watch = StageWatch()
        assertTrue(watch.isClear(0, covered = false, "wide"))
        assertFalse(watch.isClear(33_000, covered = false, "tall"))
        assertTrue(watch.isClear(1_033_000, covered = false, "tall"))
    }

    @Test
    fun framesAreHeldBackAndCanBeDropped() {
        val delay = FrameDelay()
        val first = delay.add(0)
        assertNull(delay.next(299_999))
        assertEquals(first, delay.next(300_000))
        delay.add(310_000)
        delay.drop()
        // 버린 뒤에는 앞서 내보낸 화면에 머묾
        assertEquals(first, delay.next(1_000_000))
        val next = delay.add(1_000_000)
        assertEquals(next, delay.next(1_300_000))
    }

    @Test
    fun slotsAreEnoughAtThirtyFrames() {
        val delay = FrameDelay()
        repeat(300) {
            val now = it * 33_333L
            val shown = delay.next(now)
            val slot = delay.add(now)
            assertTrue("$it", slot != null && slot != shown)
        }
    }

    @Test
    fun cropFollowsTheAreaOnTheScreen() {
        val corners = cropCorners(IntRect(100, 200, 900, 650), 1000 to 800)
        // 왼쪽 아래, 오른쪽 아래, 왼쪽 위, 오른쪽 위. 세로는 아래가 0
        val expected = floatArrayOf(0.1005f, 0.188125f, 0.8995f, 0.188125f, 0.1005f, 0.749375f, 0.8995f, 0.749375f)
        assertArrayEquals(expected, corners, 0.00001f)
    }
}
