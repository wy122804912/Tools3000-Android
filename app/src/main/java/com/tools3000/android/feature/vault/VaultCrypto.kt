package com.tools3000.android.feature.vault

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Base64
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

interface VaultSealCipher {
    fun seal(plain: ByteArray): String
    fun unseal(sealed: String): ByteArray?
}

object KeystoreVaultSealCipher : VaultSealCipher {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "tools3000_mobile_vault_key"
    private const val PREFIX = "ks-vault:v1:"

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        gen.init(spec)
        return gen.generateKey()
    }

    override fun seal(plain: ByteArray): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ct = cipher.doFinal(plain)
        val ivB64 = Base64.getEncoder().encodeToString(iv)
        val ctB64 = Base64.getEncoder().encodeToString(ct)
        return "$PREFIX$ivB64:$ctB64"
    }

    override fun unseal(sealed: String): ByteArray? {
        if (!sealed.startsWith(PREFIX)) return null
        val body = sealed.removePrefix(PREFIX)
        val idx = body.indexOf(':')
        if (idx <= 0) return null
        return runCatching {
            val iv = Base64.getDecoder().decode(body.substring(0, idx))
            val ct = Base64.getDecoder().decode(body.substring(idx + 1))
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            cipher.doFinal(ct)
        }.getOrNull()
    }
}

object VaultContentMatcher {
    private val rng = SecureRandom()

    fun generateMatchKeyBase64(): String {
        val bytes = ByteArray(32)
        rng.nextBytes(bytes)
        return Base64.getEncoder().encodeToString(bytes)
    }

    fun normalizeLineEndings(text: String): String {
        if (!text.contains("\r\n")) return text
        val sb = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            if (text[i] == '\r' && i + 1 < text.length && text[i + 1] == '\n') {
                i += 1
                continue
            }
            sb.append(text[i])
            i += 1
        }
        return sb.toString()
    }

    fun contentTag(matchKeyBase64: String, text: String): String {
        if (matchKeyBase64.isBlank() || text.isEmpty()) return ""
        val keyBytes = runCatching { Base64.getDecoder().decode(matchKeyBase64) }.getOrNull() ?: return ""
        if (keyBytes.isEmpty()) return ""
        val normalized = normalizeLineEndings(text)
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(keyBytes, "HmacSHA256"))
        val digest = mac.doFinal(normalized.toByteArray(Charsets.UTF_8))
        val out = StringBuilder(digest.size * 2)
        for (b in digest) {
            out.append(String.format(Locale.US, "%02x", b))
        }
        return out.toString()
    }
}
