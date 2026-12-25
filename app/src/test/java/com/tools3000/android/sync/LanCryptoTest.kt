package com.tools3000.android.sync

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LanCryptoTest {
    @Test
    fun deriveSessionKeyAndAesGcmRoundTrip() {
        val secret = ByteArray(32) { it.toByte() }
        val key = LanCrypto.deriveSessionKey(secret)
        assertEquals(32, key.size)

        val plaintext = """{"type":"clipboard.upsert","text":"Tools3000 中文同步测试"}"""
        val env = LanCrypto.encryptEnvelope(plaintext, key)
        val decrypted = LanCrypto.decryptEnvelope(env, key).getOrThrow()
        assertEquals(plaintext, decrypted)

        // Wrong key must fail authentication
        val wrongKey = key.copyOf().also { it[0] = (it[0].toInt() xor 0xFF).toByte() }
        assertTrue(LanCrypto.decryptEnvelope(env, wrongKey).isFailure)
    }

    @Test
    fun hmacSignaturesAreDeterministic() {
        val secret = ByteArray(32) { 0x11 }
        val key = LanCrypto.deriveSessionKey(secret)
        assertArrayEquals(key, LanCrypto.deriveSessionKey(secret))

        val sig1 = LanCrypto.signRequest(key, "GET", "/ws/v1", "1700000000000")
        val sig2 = LanCrypto.signRequest(key, "GET", "/ws/v1", "1700000000000")
        assertEquals(64, sig1.length)
        assertEquals(sig1, sig2)
        assertFalse(sig1 == LanCrypto.signRequest(key, "POST", "/ws/v1", "1700000000000"))
    }
}
