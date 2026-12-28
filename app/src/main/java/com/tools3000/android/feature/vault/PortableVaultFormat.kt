package com.tools3000.android.feature.vault

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Windows/Android v1: magic + version + salt + nonce (authenticated), ciphertext + tag. */
internal object PortableVaultFormat {
    const val MAX_PLAIN = 16 * 1024 * 1024
    private const val HEADER = 37
    const val MAX_FILE = MAX_PLAIN + HEADER + 16
    private val prefix = "T3KVAULT".toByteArray() + byteArrayOf(1)
    private val random = SecureRandom()

    fun newSalt() = ByteArray(16).also(random::nextBytes)

    fun derive(password: CharArray, salt: ByteArray): ByteArray {
        require(salt.size == 16)
        val spec = PBEKeySpec(password, salt, 600_000, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    fun encrypt(data: ByteArray, salt: ByteArray, key: ByteArray): ByteArray {
        require(data.size in 1..MAX_PLAIN && salt.size == 16 && key.size == 32)
        val nonce = ByteArray(12).also(random::nextBytes)
        val header = prefix + salt + nonce
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD(header)
        return header + cipher.doFinal(data)
    }

    fun decrypt(file: ByteArray, password: CharArray): ByteArray {
        require(file.size in (HEADER + 17)..MAX_FILE && file.copyOfRange(0, 9).contentEquals(prefix))
        val key = derive(password, file.copyOfRange(9, 25))
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, file, 25, 12))
            cipher.updateAAD(file, 0, HEADER)
            cipher.doFinal(file, HEADER, file.size - HEADER)
        } finally {
            key.fill(0)
        }
    }
}
