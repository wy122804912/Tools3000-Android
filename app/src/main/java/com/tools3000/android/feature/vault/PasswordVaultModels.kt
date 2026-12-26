package com.tools3000.android.feature.vault

import kotlinx.serialization.Serializable

data class VaultEntryMeta(
    val id: String,
    val description: String,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val pinned: Boolean = false,
    val hidden: Boolean = false,
)

@Serializable
data class VaultBackupEntry(
    val id: String,
    val description: String,
    val secret: String,
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
    val pinned: Boolean = false,
    val hidden: Boolean = false,
)

@Serializable
data class VaultBackupPayload(
    val version: Int = 1,
    val deviceName: String = "",
    val revision: Long = 0L,
    val updatedAtMs: Long = 0L,
    val entries: List<VaultBackupEntry> = emptyList(),
)

enum class VaultRestoreMode {
    MERGE,
    REPLACE,
}

data class VaultRestoreSummary(
    val addedCount: Int,
    val updatedCount: Int,
    val totalCount: Int,
)

object PasswordVaultValidator {
    const val MAX_DESCRIPTION_BYTES = 512
    const val MAX_SECRET_BYTES = 512 * 1024
    const val MAX_ENTRIES = 5000

    fun isValid(description: String, secret: String): Boolean {
        if (description.isBlank()) return false
        if (description.any { it == '\t' || it == '\r' || it == '\n' }) return false
        if (description.toByteArray(Charsets.UTF_8).size > MAX_DESCRIPTION_BYTES) return false
        if (secret.isEmpty() || secret.contains('\u0000')) return false
        if (secret.toByteArray(Charsets.UTF_8).size > MAX_SECRET_BYTES) return false
        if (description.contains(secret)) return false
        return true
    }
}
