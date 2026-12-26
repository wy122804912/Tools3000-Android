package com.tools3000.android.feature.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MobilePasswordAccessTest {
    @Test
    fun oneHourLeaseIsAbsoluteAndReadingDoesNotExtendIt() {
        var now = 15_000L
        val access = MobilePasswordAccess(clockMs = { now }, initialLeaseEnabled = true)

        assertFalse(access.isActive())
        assertEquals(0L, access.remainingMs())

        val gen = access.generation()
        assertTrue(access.markVerified(gen))
        assertTrue(access.isActive())
        assertEquals(MobilePasswordAccess.LIFETIME_MS, access.remainingMs())

        // 接近 1 小时边界仍有效，但读取不续期
        now += MobilePasswordAccess.LIFETIME_MS - 1L
        assertTrue(access.isActive())
        assertEquals(1L, access.remainingMs())

        // 到达 1 小时立即失效
        now += 1L
        assertFalse(access.isActive())
        assertEquals(0L, access.remainingMs())
    }

    @Test
    fun lockInvalidatesActiveLeaseAndStaleGenerationCallback() {
        var now = 10_000L
        val access = MobilePasswordAccess(clockMs = { now }, initialLeaseEnabled = true)

        val staleGen = access.generation()
        access.lock()
        assertFalse(access.markVerified(staleGen))
        assertFalse(access.isActive())

        val freshGen = access.generation()
        assertTrue(access.markVerified(freshGen))
        assertTrue(access.isActive())

        access.lock()
        assertFalse(access.isActive())
        assertFalse(access.status.value.unlocked)
    }

    @Test
    fun disablingLeaseClearsActiveWindowAndPreventsLongTermUnlock() {
        var now = 20_000L
        val access = MobilePasswordAccess(clockMs = { now }, initialLeaseEnabled = true)

        assertTrue(access.markVerified(access.generation()))
        assertTrue(access.isActive())

        access.setLeaseEnabled(false)
        assertFalse(access.isActive())
        assertFalse(access.isLeaseEnabled())

        val gen = access.generation()
        assertTrue(access.markVerified(gen))
        // 关闭 1 小时免验时，单次验证放行但不保留长租期
        assertFalse(access.isActive())
        assertEquals(0L, access.remainingMs())
    }
}
