package com.tools3000.android.sync

import com.tools3000.android.data.db.PairedDeviceEntity
import kotlinx.serialization.Serializable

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
