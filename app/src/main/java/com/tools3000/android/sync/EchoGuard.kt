package com.tools3000.android.sync

import java.util.concurrent.ConcurrentHashMap

class EchoGuard(private val ttlMs: Long = 3000L) {
    private val map = ConcurrentHashMap<String, Long>()

    fun mark(contentHash: String, nowMs: Long = System.currentTimeMillis()) {
        map[contentHash] = nowMs + ttlMs
    }

    fun shouldIgnore(contentHash: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val iter = map.entries.iterator()
        while (iter.hasNext()) {
            val e = iter.next()
            if (e.value <= nowMs) iter.remove()
        }
        val expire = map[contentHash] ?: return false
        return expire > nowMs
    }

    fun clear() {
        map.clear()
    }
}
