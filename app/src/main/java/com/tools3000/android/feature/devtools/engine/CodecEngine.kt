package com.tools3000.android.feature.devtools.engine

import com.tools3000.android.data.HashUtils
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Base64

data class JwtDecodeResult(
    val headerJson: String,
    val payloadJson: String,
    val signature: String,
    val issuedAt: String? = null,
    val notBefore: String? = null,
    val expiresAt: String? = null,
    val isExpired: Boolean? = null,
)

data class HashBundle(
    val md5: String,
    val sha1: String,
    val sha256: String,
)

object CodecEngine {
    private val dateTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    fun encodeBase64(input: String, urlSafe: Boolean = false): String {
        val bytes = input.toByteArray(StandardCharsets.UTF_8)
        return if (urlSafe) {
            Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        } else {
            Base64.getEncoder().encodeToString(bytes)
        }
    }

    fun decodeBase64(input: String, urlSafe: Boolean = false): Result<String> = runCatching {
        val cleaned = input.trim().replace("\n", "").replace("\r", "")
        val bytes = if (urlSafe) {
            val padded = cleaned + "=".repeat((4 - cleaned.length % 4) % 4)
            Base64.getUrlDecoder().decode(padded)
        } else {
            Base64.getDecoder().decode(cleaned)
        }
        String(bytes, StandardCharsets.UTF_8)
    }

    fun encodeUrl(input: String): String =
        URLEncoder.encode(input, StandardCharsets.UTF_8.name()).replace("+", "%20")

    fun decodeUrl(input: String): Result<String> = runCatching {
        URLDecoder.decode(input, StandardCharsets.UTF_8.name())
    }

    fun encodeUnicode(input: String): String = buildString {
        for (ch in input) {
            if (ch.code > 0x7F) {
                append(String.format("\\u%04x", ch.code))
            } else {
                append(ch)
            }
        }
    }

    fun decodeUnicode(input: String): Result<String> = runCatching {
        val regex = Regex("\\\\u([0-9a-fA-F]{4})")
        regex.replace(input) { match ->
            match.groupValues[1].toInt(16).toChar().toString()
        }
    }

    fun decodeJwt(
        token: String,
        nowEpochSec: Long = Instant.now().epochSecond,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Result<JwtDecodeResult> = runCatching {
        val cleaned = token.trim().removePrefix("Bearer ").trim()
        val parts = cleaned.split(".")
        require(parts.size == 3) { "JWT 应包含 3 段（header.payload.signature）" }

        val headerRaw = decodeBase64(parts[0], urlSafe = true).getOrThrow()
        val payloadRaw = decodeBase64(parts[1], urlSafe = true).getOrThrow()

        val headerFormatted = formatOrRaw(headerRaw)
        val payloadParsed = JsonEngine.parse(payloadRaw)
        val payloadFormatted = when (val res = JsonEngine.format(payloadRaw, 2)) {
            is JsonResult.Success -> res.output
            is JsonResult.Failure -> payloadRaw
        }

        val obj = (payloadParsed as? JsonResult.Success)?.root as? JsonObject
        val iatSec = obj.longClaim("iat")
        val nbfSec = obj.longClaim("nbf")
        val expSec = obj.longClaim("exp")

        JwtDecodeResult(
            headerJson = headerFormatted,
            payloadJson = payloadFormatted,
            signature = parts[2],
            issuedAt = iatSec?.let { formatEpoch(it, zoneId) },
            notBefore = nbfSec?.let { formatEpoch(it, zoneId) },
            expiresAt = expSec?.let { formatEpoch(it, zoneId) },
            isExpired = expSec?.let { nowEpochSec >= it },
        )
    }

    fun computeHashes(input: String): HashBundle {
        val bytes = input.toByteArray(StandardCharsets.UTF_8)
        return HashBundle(
            md5 = HashUtils.digestHex("MD5", bytes),
            sha1 = HashUtils.digestHex("SHA-1", bytes),
            sha256 = HashUtils.digestHex("SHA-256", bytes),
        )
    }

    private fun JsonObject?.longClaim(name: String): Long? {
        val el: JsonElement = this?.get(name) ?: return null
        return (el as? JsonPrimitive)?.longOrNull
    }

    private fun formatEpoch(sec: Long, zoneId: ZoneId): String =
        Instant.ofEpochSecond(sec).atZone(zoneId).format(dateTimeFormatter)

    private fun formatOrRaw(raw: String): String = when (val res = JsonEngine.format(raw, 2)) {
        is JsonResult.Success -> res.output
        is JsonResult.Failure -> raw
    }
}
