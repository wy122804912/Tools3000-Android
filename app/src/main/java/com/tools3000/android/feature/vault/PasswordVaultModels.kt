package com.tools3000.android.feature.vault

import kotlinx.serialization.Serializable

data class VaultEntryMeta(
    val id: String,
    val description: String,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val pinned: Boolean = false,
    val hidden: Boolean = false,
    val category: String = "",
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
    val category: String = "",
)

@Serializable
data class VaultBackupPayload(
    val version: Int = 1,
    val deviceName: String = "",
    val revision: Long = 0L,
    val updatedAtMs: Long = 0L,
    val entries: List<VaultBackupEntry> = emptyList(),
)

data class ImportedPasswordCandidate(
    val description: String,
    val secret: String,
    val category: String = "",
    val pinned: Boolean = false,
    val hidden: Boolean = false,
)

data class VaultBatchImportSummary(
    val addedCount: Int,
    val duplicateCount: Int,
    val invalidCount: Int,
    val totalCount: Int,
)

enum class VaultRestoreMode {
    ADD_ONLY,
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
    const val MAX_CATEGORY_BYTES = 64
    const val MAX_SECRET_BYTES = 512 * 1024
    const val MAX_ENTRIES = 5000

    val PRESET_CATEGORIES = listOf("工作", "生活", "金融", "社交", "服务器", "游戏")

    fun normalizeCategory(raw: String): String = raw.trim()

    fun isValidCategory(category: String, secret: String = ""): Boolean {
        if (category.isEmpty()) return true
        if (category.any { it == '\t' || it == '\r' || it == '\n' || it == '\u0000' }) return false
        if (category.toByteArray(Charsets.UTF_8).size > MAX_CATEGORY_BYTES) return false
        if (secret.isNotEmpty() && category.contains(secret)) return false
        return true
    }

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
