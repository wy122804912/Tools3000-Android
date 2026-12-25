package com.tools3000.android.data

import java.security.MessageDigest
import java.util.Locale

object HashUtils {
    private val HEX_COLOR_REGEX = Regex("^#(?:[0-9a-fA-F]{3}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8})$")

    fun sha256Hex(text: String): String = digestHex("SHA-256", text.toByteArray(Charsets.UTF_8))

    fun sha256Hex(bytes: ByteArray): String = digestHex("SHA-256", bytes)

    fun digestHex(algorithm: String, bytes: ByteArray): String {
        val digest = MessageDigest.getInstance(algorithm).digest(bytes)
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            sb.append(String.format(Locale.US, "%02x", b))
        }
        return sb.toString()
    }

    fun isHexColor(raw: String): Boolean = HEX_COLOR_REGEX.matches(raw.trim())

    fun parseColorArgb(raw: String): Int? {
        val s = raw.trim()
        if (!isHexColor(s)) return null
        val hex = s.substring(1)
        val normalized = when (hex.length) {
            3 -> "FF${hex[0]}${hex[0]}${hex[1]}${hex[1]}${hex[2]}${hex[2]}"
            6 -> "FF$hex"
            8 -> hex
            else -> return null
        }
        return normalized.toLongOrNull(16)?.toInt()
    }

    fun formatBytes(sizeBytes: Long): String {
        if (sizeBytes < 1024L) return "$sizeBytes B"
        val kb = sizeBytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
        return String.format(Locale.US, "%.2f GB", mb / 1024.0)
    }
}
