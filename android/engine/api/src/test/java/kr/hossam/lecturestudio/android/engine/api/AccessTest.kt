package kr.hossam.lecturestudio.android.engine.api

import org.junit.Assert.assertEquals
import org.junit.Test

class AccessTest {
    /** 권한만 막은 문서는 누구나 열므로 잠긴 문서가 아님 */
    @Test
    fun onlyAnOpenPasswordLocks() {
        for (now in listOf(true, false)) {
            assertEquals(now, null.lockedAfter(now))
            assertEquals(false, SecurityChange.Remove.lockedAfter(now))
            assertEquals(false, SecurityChange.Lock("", "주인", emptySet()).lockedAfter(now))
            assertEquals(true, SecurityChange.Lock("열기", "주인", emptySet()).lockedAfter(now))
        }
    }
}
