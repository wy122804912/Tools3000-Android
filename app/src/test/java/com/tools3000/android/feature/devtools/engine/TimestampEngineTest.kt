package com.tools3000.android.feature.devtools.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

class TimestampEngineTest {
    @Test
    fun secondsAndMillisConvertAccurately() {
        val sec = TimestampEngine.fromEpochInput("1700000000", ZoneOffset.UTC).getOrThrow()
        assertEquals("秒", sec.unitDetected)
        assertEquals("2023-11-14 22:13:20", sec.utcText)
        assertEquals(1700000000000L, sec.epochMillis)

        val ms = TimestampEngine.fromEpochInput("1700000000123", ZoneOffset.UTC).getOrThrow()
        assertEquals("毫秒", ms.unitDetected)
        assertEquals("2023-11-14 22:13:20.123", ms.utcText)
    }

    @Test
    fun dateStringConvertsToEpoch() {
        val res = TimestampEngine.fromDateTimeInput("2023-11-14 22:13:20", ZoneOffset.UTC).getOrThrow()
        assertEquals(1700000000L, res.epochSeconds)
    }

    @Test
    fun startOfTodayIsUtcMidnight() {
        val now = Instant.parse("2026-12-25T13:30:00Z")
        val midnight = TimestampEngine.startOfTodayEpochMillis(ZoneOffset.UTC, now)
        assertEquals(Instant.parse("2026-12-25T00:00:00Z").toEpochMilli(), midnight)
        assertTrue(midnight < now.toEpochMilli())
    }
}
