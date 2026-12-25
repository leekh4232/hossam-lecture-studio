package kr.hossam.lecturestudio.android.feature.record

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class RecordMathTest {
    @Test
    fun longSideIs1920WhateverThePage() {
        assertEquals(1920 to 1080, videoSize(960f / 540, 1920, 2, 2))
        assertEquals(1080 to 1920, videoSize(540f / 960, 1920, 2, 2))
        assertEquals(1356 to 1920, videoSize(595f / 842, 1920, 2, 2))
        assertEquals(1280 to 720, videoSize(16f / 9, 1280, 2, 2))
    }

    @Test
    fun sidesFollowTheStepOfTheEncoder() {
        assertEquals(1920 to 1440, videoSize(4f / 3, 1920, 16, 16))
        assertEquals(1920 to 1088, videoSize(16f / 9, 1920, 16, 16))
        // 홀수는 받지 않음
        assertEquals(1356 to 1920, videoSize(595f / 842, 1920, 1, 1))
    }

    @Test
    fun hoursAreShownOnlyWhenNeeded() {
        assertEquals("00:07", timeText(7))
        assertEquals("59:59", timeText(3_599))
        assertEquals("1:03:07", timeText(3_787))
    }

    @Test
    fun videoIsNamedAfterTheTimeAndTheDocument() {
        val time = LocalDateTime.of(2026, 12, 23, 16, 30, 5)
        assertEquals("2026-12-23 16;30;05ㅣlecture", videoName(time, "lecture"))
        assertEquals("2026-12-23 16;30;05ㅣ1장_ 값_이름", videoName(time, "1장: 값/이름"))
    }

    @Test
    fun onlyTheDocumentPartOfALongNameIsCut() {
        val name = videoName(LocalDateTime.of(2026, 12, 23, 16, 30, 5), "가".repeat(200))
        assertTrue(name.startsWith("2026-12-23 16;30;05ㅣ가"))
        // 앞부분 22바이트에 세 바이트짜리 66자
        assertEquals(220, name.toByteArray().size)
    }
}
