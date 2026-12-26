package com.tools3000.android.feature.vault

import com.tools3000.android.sync.LanCrypto
import com.tools3000.android.sync.parseRemoteVaultBackupsList
import com.tools3000.android.sync.parseVaultBackupUploadResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultBackupProtocolTest {
    @Test
    fun parseUploadResponseSuccessAndError() {
        val okRaw = """
            {
              "ok": true,
              "backupId": "android-abc123",
              "revision": 5,
              "entryCount": 12,
              "backedUpAtMs": 1766730000123,
              "payloadSha256": "deadbeef"
            }
        """.trimIndent()
        val parsed = parseVaultBackupUploadResponse(okRaw).getOrThrow()
        assertEquals("android-abc123", parsed.backupId)
        assertEquals(5L, parsed.revision)
        assertEquals(12, parsed.entryCount)
        assertEquals(1766730000123L, parsed.backedUpAtMs)
        assertEquals("deadbeef", parsed.payloadSha256)

        val errRaw = """{"ok":false,"error":"invalid_revision"}"""
        val err = parseVaultBackupUploadResponse(errRaw)
        assertTrue(err.isFailure)
        assertTrue(err.exceptionOrNull()?.message?.contains("invalid_revision") == true)
    }

    @Test
    fun parseBackupsListAndEnvelopeRoundTrip() {
        val plain = """
            {
              "ok": true,
              "backups": [
                {
                  "backupId": "android-phone1",
                  "deviceName": "Pixel 9",
                  "revision": 4,
                  "entryCount": 8,
                  "updatedAtMs": 1766730000000,
                  "backedUpAtMs": 1766730005000,
                  "payloadSha256": "abc",
                  "isCurrentDevice": true
                },
                {
                  "backupId": "android-old",
                  "deviceName": "Old Phone",
                  "revision": 2,
                  "entryCount": 3,
                  "updatedAtMs": 1766720000000,
                  "backedUpAtMs": 1766720005000,
                  "payloadSha256": "def",
                  "isCurrentDevice": false
                }
              ]
            }
        """.trimIndent()

        val key = LanCrypto.deriveSessionKey(ByteArray(32) { it.toByte() })
        val env = LanCrypto.encryptEnvelope(plain, key)
        val decrypted = LanCrypto.decryptEnvelope(env, key).getOrThrow()
        val list = parseRemoteVaultBackupsList(decrypted).getOrThrow()
        assertEquals(2, list.size)
        assertEquals("android-phone1", list[0].backupId)
        assertEquals("Pixel 9", list[0].deviceName)
        assertTrue(list[0].isCurrentDevice)
        assertEquals(3, list[1].entryCount)
    }

    @Test
    fun parseInvalidBackupsListFailsCleanly() {
        assertTrue(parseRemoteVaultBackupsList("not-json").isFailure)
        assertTrue(parseRemoteVaultBackupsList("""{"ok":false}""").isFailure)
    }
}
