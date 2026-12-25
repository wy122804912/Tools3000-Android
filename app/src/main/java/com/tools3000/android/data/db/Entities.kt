package com.tools3000.android.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "clipboard_items",
    indices = [Index(value = ["contentHash"], unique = true)],
)
data class ClipboardEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: String, // "text" | "color"
    val text: String,
    val contentHash: String,
    val pinned: Boolean = false,
    val note: String = "",
    val sourceDevice: String = "本机",
    val updatedAtMs: Long,
    val deleted: Boolean = false,
)

@Entity(tableName = "outbox")
data class OutboxEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: String, // "clipboard.upsert" | "file.send"
    val payloadJson: String,
    val contentHash: String,
    val createdAtMs: Long,
    val status: String = "pending", // "pending" | "failed"
)

@Entity(tableName = "transfers")
data class TransferEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val direction: String, // "send" | "receive"
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val sha256: String,
    val localUri: String,
    val status: String, // "queued" | "done" | "failed"
    val createdAtMs: Long,
)

@Entity(tableName = "paired_devices")
data class PairedDeviceEntity(
    @PrimaryKey val deviceId: String,
    val name: String,
    val lanHost: String,
    val vpnHost: String = "",
    val port: Int = 18300,
    val pubKey: String = "",
    val fingerprint: String = "",
    val protectedSecret: String = "",
    val lastSeenMs: Long = 0L,
)
