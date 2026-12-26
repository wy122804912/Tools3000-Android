package com.tools3000.android.sync

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Test

class RemoteActionProtocolTest {
    @Test
    fun remoteActions_matchExpectedWhitelistAndDangerFlag() {
        val wireIds = RemoteAction.entries.map { it.wireId }
        assertEquals(wireIds.size, wireIds.toSet().size)
        assertEquals(
            setOf(
                "media_prev",
                "media_play_pause",
                "media_next",
                "volume_down",
                "volume_mute",
                "volume_up",
                "slide_prev",
                "slide_next",
                "esc",
                "screenshot_to_phone",
                "lock_screen",
            ),
            wireIds.toSet(),
        )
        assertEquals(listOf(RemoteAction.LOCK_SCREEN), RemoteAction.entries.filter { it.dangerous })
    }

    @Test
    fun buildRemoteActionMessagePlain_containsExpectedEnvelopeFields() {
        val raw = buildRemoteActionMessagePlain(
            action = RemoteAction.SCREENSHOT_TO_PHONE.wireId,
            msgId = "msg-remote-1",
            originDeviceId = "android-xyz",
            originName = "Pixel 9",
            sentAtMs = 1766730000000L,
        )
        val obj = Json.parseToJsonElement(raw).jsonObject
        assertEquals("remote.action", obj["type"]?.jsonPrimitive?.content)
        assertEquals("msg-remote-1", obj["msgId"]?.jsonPrimitive?.content)
        assertEquals("android-xyz", obj["originDeviceId"]?.jsonPrimitive?.content)
        assertEquals("Pixel 9", obj["originName"]?.jsonPrimitive?.content)
        assertEquals(1766730000000L, obj["sentAtMs"]?.jsonPrimitive?.long)
        assertEquals(
            "screenshot_to_phone",
            obj["payload"]?.jsonObject?.get("action")?.jsonPrimitive?.content,
        )
    }
}
