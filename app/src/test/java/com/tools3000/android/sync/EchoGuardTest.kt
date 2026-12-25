package com.tools3000.android.sync

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EchoGuardTest {
    @Test
    fun ignoresWithinTtlAndExpiresAfter() {
        val guard = EchoGuard(ttlMs = 3000L)
        guard.mark("hash-abc", nowMs = 1000L)
        assertTrue(guard.shouldIgnore("hash-abc", nowMs = 2000L))
        assertFalse(guard.shouldIgnore("hash-other", nowMs = 2000L))
        assertFalse(guard.shouldIgnore("hash-abc", nowMs = 4500L))
    }
}
