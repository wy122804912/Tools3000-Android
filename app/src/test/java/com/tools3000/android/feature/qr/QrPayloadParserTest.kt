package com.tools3000.android.feature.qr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QrPayloadParserTest {
    @Test
    fun parsesTools3000PairPayload() {
        val raw = """{"v":1,"deviceId":"pc-1","name":"WORK-PC","hosts":["192.168.3.52","10.8.0.10"],"port":18300,"pairCode":"ABCD1234","pubKey":"pk","fp":"fp123"}"""
        val parsed = QrPayloadParser.parse(raw)
        assertTrue(parsed is ParsedQrPayload.Tools3000Pair)
        val pair = parsed as ParsedQrPayload.Tools3000Pair
        assertEquals("pc-1", pair.deviceId)
        assertEquals("192.168.3.52", pair.hosts.first())
        assertEquals(18300, pair.port)
    }

    @Test
    fun parsesUrlWifiAndPlainText() {
        assertTrue(QrPayloadParser.parse("https://tools3000.org") is ParsedQrPayload.Url)

        val wifi = QrPayloadParser.parse("WIFI:T:WPA;S:OfficeNet;P:secret123;;")
        assertTrue(wifi is ParsedQrPayload.Wifi)
        assertEquals("OfficeNet", (wifi as ParsedQrPayload.Wifi).ssid)
        assertEquals("secret123", wifi.password)

        assertTrue(QrPayloadParser.parse("hello world") is ParsedQrPayload.PlainText)
    }
}
