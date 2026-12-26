package com.tools3000.android.sync

import com.tools3000.android.data.db.PairedDeviceEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

enum class RemoteAction(
    val wireId: String,
    val label: String,
    val dangerous: Boolean = false,
) {
    MEDIA_PREV("media_prev", "上一曲"),
    MEDIA_PLAY_PAUSE("media_play_pause", "播放 / 暂停"),
    MEDIA_NEXT("media_next", "下一曲"),
    VOLUME_DOWN("volume_down", "音量 -"),
    VOLUME_MUTE("volume_mute", "静音"),
    VOLUME_UP("volume_up", "音量 +"),
    SLIDE_PREV("slide_prev", "上一页"),
    SLIDE_NEXT("slide_next", "下一页"),
    ESC("esc", "退出全屏"),
    SCREENSHOT_TO_PHONE("screenshot_to_phone", "截取电脑屏幕"),
    LOCK_SCREEN("lock_screen", "锁定电脑", dangerous = true),
}

internal fun buildRemoteActionMessagePlain(
    action: String,
    msgId: String,
    originDeviceId: String,
    originName: String,
    sentAtMs: Long,
): String = buildJsonObject {
    put("type", "remote.action")
    put("msgId", msgId)
    put("originDeviceId", originDeviceId)
    put("originName", originName)
    put("sentAtMs", sentAtMs)
    put(
        "payload",
        buildJsonObject {
            put("action", action)
        },
    )
}.toString()

internal fun buildOpenUrlMessagePlain(
    url: String,
    msgId: String,
    originDeviceId: String,
    originName: String,
    sentAtMs: Long,
): String = buildJsonObject {
    put("type", "url.open")
    put("msgId", msgId)
    put("originDeviceId", originDeviceId)
    put("originName", originName)
    put("sentAtMs", sentAtMs)
    put(
        "payload",
        buildJsonObject {
            put("url", url)
        },
    )
}.toString()

internal fun selectTargetDevice(
    devices: List<PairedDeviceEntity>,
    activeDeviceId: String,
): PairedDeviceEntity? {
    val valid = devices.filter { it.protectedSecret.isNotBlank() }
    if (valid.isEmpty()) return null
    if (activeDeviceId.isNotBlank()) {
        valid.firstOrNull { it.deviceId == activeDeviceId }?.let { return it }
    }
    return valid.first()
}

enum class ChannelKind(val label: String) {
    LAN("局域网"),
    VPN("OpenVPN"),
}

sealed class ConnectionState {
    data object Unpaired : ConnectionState()
    data class Disconnected(val deviceName: String) : ConnectionState()
    data class Connecting(val deviceName: String) : ConnectionState()
    data class Connected(
        val deviceId: String,
        val deviceName: String,
        val host: String,
        val port: Int,
        val channel: ChannelKind,
    ) : ConnectionState()
}

data class DiscoveredHost(
    val deviceId: String,
    val name: String,
    val port: Int,
    val hosts: List<String>,
)

data class ResolvedEndpoint(
    val host: String,
    val port: Int,
    val channel: ChannelKind,
)

@Serializable
data class ClipboardSyncPayload(
    val kind: String = "text",
    val text: String,
    val contentHash: String = "",
    val pinned: Boolean = false,
    val note: String = "",
    val updatedAtMs: Long = 0L,
)
