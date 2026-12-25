package com.tools3000.android.feature.clipboard

import com.tools3000.android.feature.devtools.engine.CodecEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardSmartDetectorTest {
    @Test
    fun extractFirstHttpUrl_stripsTrailingChinesePunctuation() {
        val url = ClipboardSmartDetector.extractFirstHttpUrl("请查看 https://example.com/path?a=1&b=2。）")
        assertEquals("https://example.com/path?a=1&b=2", url)
    }

    @Test
    fun extractFirstHttpUrl_rejectsNonHttpSchemes() {
        assertNull(ClipboardSmartDetector.extractFirstHttpUrl("javascript:alert(1)"))
        assertNull(ClipboardSmartDetector.extractFirstHttpUrl("file:///etc/passwd"))
        assertNull(ClipboardSmartDetector.extractFirstHttpUrl("intent://scan/#Intent;end"))
    }

    @Test
    fun detect_colorHex() {
        val insight = ClipboardSmartDetector.detect("#2563eb")
        assertNotNull(insight)
        assertEquals(SmartClipType.COLOR, insight!!.type)
        assertEquals("RGB(37, 99, 235)", insight.summary)
        assertEquals("#2563EB", insight.actionValue)
    }

    @Test
    fun detect_jsonObject() {
        val insight = ClipboardSmartDetector.detect("""{"name":"Tools3000","ok":true}""")
        assertNotNull(insight)
        assertEquals(SmartClipType.JSON, insight!!.type)
        assertTrue(insight.summary.contains("2 个字段"))
    }

    @Test
    fun detect_jwtToken() {
        val header = CodecEngine.encodeBase64("""{"alg":"HS256","typ":"JWT"}""", urlSafe = true)
        val payload = CodecEngine.encodeBase64("""{"sub":"u1","exp":4102444800}""", urlSafe = true)
        val token = "$header.$payload.sig123"
        val insight = ClipboardSmartDetector.detect("Bearer $token")
        assertNotNull(insight)
        assertEquals(SmartClipType.JWT, insight!!.type)
        assertEquals(token, insight.actionValue)
        assertTrue(insight.summary.contains("有效"))
    }

    @Test
    fun detect_timestampsAndOutOfRangeDigits() {
        val sec = ClipboardSmartDetector.detect("1700000000")
        assertNotNull(sec)
        assertEquals(SmartClipType.TIMESTAMP, sec!!.type)
        assertTrue(sec.summary.contains("秒"))

        val ms = ClipboardSmartDetector.detect("1700000000000")
        assertNotNull(ms)
        assertEquals(SmartClipType.TIMESTAMP, ms!!.type)
        assertTrue(ms.summary.contains("毫秒"))

        assertNull(ClipboardSmartDetector.detect("13800138000"))
        assertNull(ClipboardSmartDetector.detect("0000000001"))
    }

    @Test
    fun detect_otpAndAvoidsPhoneFalsePositive() {
        val pure = ClipboardSmartDetector.detect("482910")
        assertNotNull(pure)
        assertEquals(SmartClipType.OTP, pure!!.type)
        assertEquals("482910", pure.actionValue)

        val sms = ClipboardSmartDetector.detect("您的登录验证码为 618204，5分钟内有效。")
        assertNotNull(sms)
        assertEquals(SmartClipType.OTP, sms!!.type)
        assertEquals("618204", sms.actionValue)

        assertNull(ClipboardSmartDetector.detect("联系电话：13800138000"))
    }

    @Test
    fun detect_plainUrl() {
        val insight = ClipboardSmartDetector.detect("打开 https://github.com/wy122804912/Tools3000-Android，谢谢")
        assertNotNull(insight)
        assertEquals(SmartClipType.URL, insight!!.type)
        assertEquals("https://github.com/wy122804912/Tools3000-Android", insight.actionValue)
        assertEquals("github.com", insight.summary)
    }
}
