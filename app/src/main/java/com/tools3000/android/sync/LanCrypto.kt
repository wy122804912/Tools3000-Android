package com.tools3000.android.sync

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

object LanCrypto {
    private const val SESSION_PREFIX = "tools3000-lan-v1|"
    private const val GCM_IV_LEN = 12
    private const val GCM_TAG_LEN = 16
    private val rng = SecureRandom()
    private val json = Json { ignoreUnknownKeys = true }

    fun deriveSessionKey(secretBytes: ByteArray): ByteArray {
        val prefix = SESSION_PREFIX.toByteArray(Charsets.US_ASCII)
        val buf = ByteArray(prefix.size + secretBytes.size)
        System.arraycopy(prefix, 0, buf, 0, prefix.size)
        System.arraycopy(secretBytes, 0, buf, prefix.size, secretBytes.size)
        return MessageDigest.getInstance("SHA-256").digest(buf)
    }

    fun encryptEnvelope(plaintextUtf8: String, sessionKey: ByteArray): String {
        require(sessionKey.size == 32) { "invalid_key_size" }
        val iv = ByteArray(GCM_IV_LEN).also { rng.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(sessionKey, "AES"),
            GCMParameterSpec(GCM_TAG_LEN * 8, iv),
        )
        val combined = cipher.doFinal(plaintextUtf8.toByteArray(Charsets.UTF_8))
        val ctLen = combined.size - GCM_TAG_LEN
        val ct = combined.copyOfRange(0, ctLen)
        val tag = combined.copyOfRange(ctLen, combined.size)
        val env = buildJsonObject {
            put("v", 1)
            put("iv", Base64.getEncoder().encodeToString(iv))
            put("ct", Base64.getEncoder().encodeToString(ct))
            put("tag", Base64.getEncoder().encodeToString(tag))
        }
        return env.toString()
    }

    fun decryptEnvelope(envelopeJson: String, sessionKey: ByteArray): Result<String> = runCatching {
        require(sessionKey.size == 32) { "invalid_key_size" }
        val obj = json.parseToJsonElement(envelopeJson) as? JsonObject
            ?: throw IllegalArgumentException("invalid_envelope")
        require(obj["v"]?.jsonPrimitive?.intOrNull == 1) { "invalid_version" }
        val iv = Base64.getDecoder().decode(obj["iv"]!!.jsonPrimitive.content)
        val ct = Base64.getDecoder().decode(obj["ct"]!!.jsonPrimitive.content)
        val tag = Base64.getDecoder().decode(obj["tag"]!!.jsonPrimitive.content)
        require(iv.size == GCM_IV_LEN && tag.size == GCM_TAG_LEN) { "invalid_envelope_fields" }

        val combined = ByteArray(ct.size + tag.size)
        System.arraycopy(ct, 0, combined, 0, ct.size)
        System.arraycopy(tag, 0, combined, ct.size, tag.size)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(sessionKey, "AES"),
            GCMParameterSpec(GCM_TAG_LEN * 8, iv),
        )
        String(cipher.doFinal(combined), Charsets.UTF_8)
    }

    fun hmacSha256Hex(key: ByteArray, message: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        val raw = mac.doFinal(message.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(raw.size * 2)
        for (b in raw) {
            sb.append(String.format(Locale.US, "%02x", b))
        }
        return sb.toString()
    }

    fun signRequest(sessionKey: ByteArray, method: String, path: String, tsMs: String): String =
        hmacSha256Hex(sessionKey, "$method\n$path\n$tsMs")

    fun signPairRequest(sessionKey: ByteArray, pairCode: String, deviceId: String, tsMs: String): String =
        hmacSha256Hex(sessionKey, "$pairCode|$deviceId|$tsMs")
}
