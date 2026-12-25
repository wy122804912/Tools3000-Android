package com.tools3000.android.feature.devtools.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class CodecEngineTest {
    @Test
    fun base64StandardAndUrlSafe() {
        val text = "Tools3000 中文+/="
        val std = CodecEngine.encodeBase64(text, urlSafe = false)
        assertEquals(text, CodecEngine.decodeBase64(std, urlSafe = false).getOrThrow())

        val safe = CodecEngine.encodeBase64(text, urlSafe = true)
        assertFalse(safe.contains("+") || safe.contains("/") || safe.contains("="))
        assertEquals(text, CodecEngine.decodeBase64(safe, urlSafe = true).getOrThrow())
    }

    @Test
    fun urlAndUnicodeRoundTrip() {
        val src = "关键词=测试 & a=1"
        val encoded = CodecEngine.encodeUrl(src)
        assertEquals(src, CodecEngine.decodeUrl(encoded).getOrThrow())

        val uni = CodecEngine.encodeUnicode("中文A")
        assertTrue(uni.contains("\\u4e2d"))
        assertEquals("中文A", CodecEngine.decodeUnicode(uni).getOrThrow())
    }

    @Test
    fun jwtDecodeChecksExpiry() {
        val header = CodecEngine.encodeBase64("""{"alg":"HS256","typ":"JWT"}""", urlSafe = true)
        val payload = CodecEngine.encodeBase64("""{"sub":"u1","exp":2000}""", urlSafe = true)
        val token = "$header.$payload.sig"

        val expired = CodecEngine.decodeJwt(token, nowEpochSec = 3000, zoneId = ZoneOffset.UTC).getOrThrow()
        assertEquals(true, expired.isExpired)
        assertTrue(expired.payloadJson.contains("\"sub\": \"u1\""))

        val active = CodecEngine.decodeJwt(token, nowEpochSec = 1000, zoneId = ZoneOffset.UTC).getOrThrow()
        assertEquals(false, active.isExpired)
    }

    @Test
    fun hashesMatchKnownVectors() {
        val bundle = CodecEngine.computeHashes("hello")
        assertEquals("5d41402abc4b2a76b9719d911017c592", bundle.md5)
        assertEquals("2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824", bundle.sha256)
    }
}
