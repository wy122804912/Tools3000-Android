package com.tools3000.android.sync

import com.tools3000.android.data.db.ClipboardEntity
import com.tools3000.android.data.db.PairedDeviceEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal data class DeltaClipInput(
    val text: String,
    val sourceDevice: String,
    val updatedAtMs: Long,
    val pinned: Boolean,
    val note: String,
)

internal fun normalizeRemoteTimestampMs(rawTs: Long?, fallbackMs: Long): Long {
    if (rawTs == null || rawTs <= 0L) return fallbackMs
    // 兼容 10~11 位秒级 Unix 时间戳，统一归一化为毫秒
    return if (rawTs in 1_000_000_000L..99_999_999_999L) rawTs * 1000L else rawTs
}

internal fun mergeDeltaClipboardEntity(
    existing: ClipboardEntity?,
    input: DeltaClipInput,
    contentHash: String,
    kind: String,
): ClipboardEntity? {
    if (existing == null) {
        return ClipboardEntity(
            kind = kind,
            text = input.text,
            contentHash = contentHash,
            pinned = input.pinned,
            note = input.note,
            sourceDevice = input.sourceDevice,
            updatedAtMs = input.updatedAtMs,
            deleted = false,
        )
    }

    if (existing.deleted) {
        // 本地已删除条目仅在远端存在更新的复制时间时才允许恢复，防止重连复活旧数据
        if (input.updatedAtMs <= existing.updatedAtMs) return null
        return existing.copy(
            kind = kind,
            text = input.text,
            pinned = existing.pinned || input.pinned,
            note = if (existing.note.isBlank() && input.note.isNotBlank()) input.note else existing.note,
            sourceDevice = input.sourceDevice,
            updatedAtMs = input.updatedAtMs,
            deleted = false,
        )
    }

    val newerRemote = input.updatedAtMs > existing.updatedAtMs
    val mergedPinned = existing.pinned || input.pinned
    val mergedNote = if (existing.note.isBlank() && input.note.isNotBlank()) input.note else existing.note
    if (!newerRemote && mergedPinned == existing.pinned && mergedNote == existing.note) {
        return null
    }
    return existing.copy(
        kind = kind,
        pinned = mergedPinned,
        note = mergedNote,
        updatedAtMs = if (newerRemote) input.updatedAtMs else existing.updatedAtMs,
    )
}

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
