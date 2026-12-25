package com.tools3000.android.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HeartbeatPolicyTest {
    @Test
    fun healthyReplyDoesNotIncrementMissedOrReconnect() {
        val result = HeartbeatPolicy.evaluateMissedHeartbeat(
            nowMs = 40_000L,
            lastPingSentMs = 20_000L,
            lastActivityMs = 20_500L,
            currentMissed = 0,
        )
        assertEquals(0, result.missedHeartbeats)
        assertFalse(result.shouldReconnect)
    }

    @Test
    fun pingWithinTimeoutDoesNotCountAsMissed() {
        val result = HeartbeatPolicy.evaluateMissedHeartbeat(
            nowMs = 31_000L,
            lastPingSentMs = 20_000L,
            lastActivityMs = 10_000L,
            currentMissed = 0,
        )
        assertEquals(0, result.missedHeartbeats)
        assertFalse(result.shouldReconnect)
    }

    @Test
    fun singleMissedHeartbeatDoesNotForceReconnect() {
        val result = HeartbeatPolicy.evaluateMissedHeartbeat(
            nowMs = 35_000L,
            lastPingSentMs = 20_000L,
            lastActivityMs = 10_000L,
            currentMissed = 0,
        )
        assertEquals(1, result.missedHeartbeats)
        assertFalse(result.shouldReconnect)
    }

    @Test
    fun secondConsecutiveMissedHeartbeatTriggersReconnect() {
        val result = HeartbeatPolicy.evaluateMissedHeartbeat(
            nowMs = 65_000L,
            lastPingSentMs = 50_000L,
            lastActivityMs = 10_000L,
            currentMissed = 1,
        )
        assertEquals(2, result.missedHeartbeats)
        assertTrue(result.shouldReconnect)
    }

    @Test
    fun shouldSendPingRespectsMinimumGap() {
        assertTrue(HeartbeatPolicy.shouldSendPingNow(nowMs = 10_000L, lastPingSentMs = 0L))
        assertFalse(HeartbeatPolicy.shouldSendPingNow(nowMs = 30_000L, lastPingSentMs = 10_000L))
        assertTrue(HeartbeatPolicy.shouldSendPingNow(nowMs = 35_000L, lastPingSentMs = 10_000L))
    }

    @Test
    fun probeTimeoutDetectsStaleConnection() {
        assertTrue(HeartbeatPolicy.isProbeTimedOut(probeSentAtMs = 50_000L, lastActivityMs = 49_999L))
        assertFalse(HeartbeatPolicy.isProbeTimedOut(probeSentAtMs = 50_000L, lastActivityMs = 50_000L))
        assertFalse(HeartbeatPolicy.isProbeTimedOut(probeSentAtMs = 50_000L, lastActivityMs = 51_200L))
    }

    @Test
    fun autoReconnectOnlyRunsWhenActiveAndScreenInteractive() {
        assertTrue(HeartbeatPolicy.shouldAutoReconnect(stopped = false, screenInteractive = true))
        assertFalse(HeartbeatPolicy.shouldAutoReconnect(stopped = false, screenInteractive = false))
        assertFalse(HeartbeatPolicy.shouldAutoReconnect(stopped = true, screenInteractive = true))
        assertFalse(HeartbeatPolicy.shouldAutoReconnect(stopped = true, screenInteractive = false))
    }

    @Test
    fun reconnectBackoffStopsAfterMaxAttempts() {
        assertEquals(1_500L, HeartbeatPolicy.nextReconnectDelayMs(1))
        assertEquals(3_000L, HeartbeatPolicy.nextReconnectDelayMs(2))
        assertEquals(5_000L, HeartbeatPolicy.nextReconnectDelayMs(3))
        assertEquals(8_000L, HeartbeatPolicy.nextReconnectDelayMs(4))
        assertEquals(10_000L, HeartbeatPolicy.nextReconnectDelayMs(5))
        assertEquals(15_000L, HeartbeatPolicy.nextReconnectDelayMs(6))
        assertNull(HeartbeatPolicy.nextReconnectDelayMs(7))
        assertNull(HeartbeatPolicy.nextReconnectDelayMs(0))
    }
}
