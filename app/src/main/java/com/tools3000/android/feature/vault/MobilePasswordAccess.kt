package com.tools3000.android.feature.vault

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class VaultLockStatus(
    val unlocked: Boolean = false,
    val remainingMs: Long = 0L,
    val leaseEnabled: Boolean = true,
)

/**
 * 手机通行证 1 小时免重复验证租期控制器（对齐桌面端 PasswordAccess）：
 * - 基于单调时钟，绝对 60 分钟，读取租期绝不续期；
 * - generation 代际防过期认证回调竞态；
 * - leaseEnabled 关闭时每次敏感操作都需要重新验证手机通行证。
 */
class MobilePasswordAccess(
    private val clockMs: () -> Long = { SystemClock.elapsedRealtime() },
    initialLeaseEnabled: Boolean = true,
) {
    private val lock = Any()
    private var generation: Long = 1L
    private var expiresAtMs: Long = 0L
    private var leaseEnabled: Boolean = initialLeaseEnabled

    private val _status = MutableStateFlow(
        VaultLockStatus(unlocked = false, remainingMs = 0L, leaseEnabled = initialLeaseEnabled),
    )
    val status: StateFlow<VaultLockStatus> = _status.asStateFlow()

    fun generation(): Long = synchronized(lock) { generation }

    fun isLeaseEnabled(): Boolean = synchronized(lock) { leaseEnabled }

    fun isActive(): Boolean = synchronized(lock) {
        isActiveLocked(clockMs())
    }

    fun remainingMs(): Long = synchronized(lock) {
        remainingMsLocked(clockMs())
    }

    fun markVerified(requestGeneration: Long): Boolean {
        val next = synchronized(lock) {
            if (requestGeneration != generation) return false
            val now = clockMs()
            if (leaseEnabled) {
                expiresAtMs = now + LIFETIME_MS
            } else {
                expiresAtMs = 0L
            }
            snapshotLocked(now)
        }
        _status.value = next
        return true
    }

    fun lock() {
        val next = synchronized(lock) {
            generation += 1L
            expiresAtMs = 0L
            snapshotLocked(clockMs())
        }
        _status.value = next
    }

    fun setLeaseEnabled(enabled: Boolean) {
        val next = synchronized(lock) {
            leaseEnabled = enabled
            if (!enabled) {
                generation += 1L
                expiresAtMs = 0L
            }
            snapshotLocked(clockMs())
        }
        _status.value = next
    }

    fun refreshStatus(): VaultLockStatus {
        val next = synchronized(lock) { snapshotLocked(clockMs()) }
        _status.value = next
        return next
    }

    private fun isActiveLocked(now: Long): Boolean {
        if (!leaseEnabled) return false
        return now < expiresAtMs && (expiresAtMs - now) <= LIFETIME_MS
    }

    private fun remainingMsLocked(now: Long): Long {
        if (!isActiveLocked(now)) return 0L
        return (expiresAtMs - now).coerceAtLeast(0L)
    }

    private fun snapshotLocked(now: Long): VaultLockStatus {
        val active = isActiveLocked(now)
        return VaultLockStatus(
            unlocked = active,
            remainingMs = if (active) (expiresAtMs - now).coerceAtLeast(0L) else 0L,
            leaseEnabled = leaseEnabled,
        )
    }

    companion object {
        const val LIFETIME_MS: Long = 60L * 60L * 1000L
    }
}
