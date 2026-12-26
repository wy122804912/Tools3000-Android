package com.tools3000.android.sync

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Test

class OpenUrlProtocolTest {
    @Test
    fun buildOpenUrlMessagePlain_containsExpectedEnvelopeFields() {
        val raw = buildOpenUrlMessagePlain(
            url = "https://example.com/hello?x=1",
            msgId = "msg-123",
            originDeviceId = "android-abc",
            originName = "Pixel 9",
            sentAtMs = 1766670000000L,
        )
        val obj = Json.parseToJsonElement(raw).jsonObject
        assertEquals("url.open", obj["type"]?.jsonPrimitive?.content)
        assertEquals("msg-123", obj["msgId"]?.jsonPrimitive?.content)
        assertEquals("android-abc", obj["originDeviceId"]?.jsonPrimitive?.content)
        assertEquals("Pixel 9", obj["originName"]?.jsonPrimitive?.content)
        assertEquals(1766670000000L, obj["sentAtMs"]?.jsonPrimitive?.long)
        assertEquals(
            "https://example.com/hello?x=1",
            obj["payload"]?.jsonObject?.get("url")?.jsonPrimitive?.content,
        )
    }
}
