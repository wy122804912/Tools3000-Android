package com.tools3000.android.feature.vault

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test


class PortableVaultFormatTest {
    @Test fun portableRoundTrip() {
        val password = "Test-only-测试😀-123".toCharArray()
        val source = VaultBackupPayload(
            deviceName = "Android", revision = 4,
            entries = listOf(VaultBackupEntry("fixture-1", "跨端兼容", "synthetic-😀-secret", category = "工作")),
        )
        val plain = Json { encodeDefaults = true }.encodeToString(source).toByteArray()
        val salt = PortableVaultFormat.newSalt()
        val key = PortableVaultFormat.derive(password, salt)
        val file = PortableVaultFormat.encrypt(plain, salt, key)
        assertArrayEquals(plain, PortableVaultFormat.decrypt(file, password))
        assertFalse(file.contentEquals(PortableVaultFormat.encrypt(plain, salt, key)))
        assertTrue(runCatching { PortableVaultFormat.decrypt(file, "wrong".toCharArray()) }.isFailure)
        for (offset in listOf(8, 12, 26, 37, file.lastIndex)) {
            val tampered = file.clone()
            tampered[offset] = (tampered[offset].toInt() xor 1).toByte()
            assertTrue(runCatching { PortableVaultFormat.decrypt(tampered, password) }.isFailure)
        }
    }

    @Test fun rotatesOnlyRecognizedFilesForThisSource() {
        val source = "a".repeat(32)
        val prior = (0..34).associate { it.toString() to "t3kvault-$source-${1_700_000_000_000L+it}.t3kvault" }
        val unrelated = mapOf("z" to "t3kvault-${"b".repeat(32)}-1000000000000.t3kvault",
            "y" to "t3kvault-$source-1000000000000.t3kvault.bak")
        assertEquals((0..5).map(Int::toString).toSet(), expiredPortableFiles(prior + unrelated, source).toSet())
        assertTrue(expiredPortableFiles(prior.filterKeys { it.toInt() < 29 }, source).isEmpty())
    }

    @Test fun portableRestoreNeverReplacesAnExistingId() {
        val cipher = object : VaultSealCipher {
            override fun seal(plain: ByteArray) = java.util.Base64.getEncoder().encodeToString(plain)
            override fun unseal(sealed: String) = java.util.Base64.getDecoder().decode(sealed)
        }
        val vault = PasswordVaultStore(temp.newFolder(), cipher)
        val id = vault.add("existing", "synthetic-old").getOrThrow().id
        val payload = VaultBackupPayload(
            entries = listOf(VaultBackupEntry(id, "existing", "synthetic-new", category = "工作", hidden = true)),
        )
        val backup = Json.encodeToString(payload)
        assertEquals(1, vault.importBackupPlainJson(backup, VaultRestoreMode.ADD_ONLY).getOrThrow().addedCount)
        assertEquals("synthetic-old", vault.revealSecret(id))
        assertEquals(0, vault.importBackupPlainJson(backup, VaultRestoreMode.ADD_ONLY).getOrThrow().addedCount)
        val added = vault.listEntriesMeta().single { it.id != id }
        assertTrue(added.hidden)
        assertEquals("工作", added.category)
        assertEquals("synthetic-new", vault.revealSecret(added.id))
    }

    @get:org.junit.Rule val temp = org.junit.rules.TemporaryFolder()

    @Test fun restoresWindowsCngFixture() {
        // Synthetic Windows v1 fixture with a non-ASCII passphrase.
        val fixture = java.util.Base64.getDecoder().decode(
            "VDNLVkFVTFQBuCXEDjN1EQt09woTENvDMa4SZb7T/6EBILi3BX5FgonUIpfCsqPZrVd/kdUyjHoWNSqLNQphmWVT" +
            "PeLwNE/i2V4obz/YcDkpkFfTsvUaGQOcO8jP1pubcQ+ttazjy9uREqXGY7M/whL1zcACA5VCQsHJrg/dX4RmyN+i" +
            "XUi9jkJk1PClwHdQZh5fCPwKYk0wGuKOdya0k5pjQN7kKLXoBC200eq4cJmy8WPRxqXjBHnbLefTLNJya+1BuS5+" +
            "t+RazstQkqPyDsCXkk/Exc+bzn1epOcB9GaBKMSUeK8Q98+to7VCO38TpJwWm5aI8suOS3aAQIQNV8E8F3/geayc" +
            "kkZ6B3qm1lluqRXgpEtizhcT94nG",
        )
        val plain = PortableVaultFormat.decrypt(fixture, "Test-only-测试😀-123".toCharArray())
        val payload = Json.decodeFromString<VaultBackupPayload>(plain.decodeToString())
        val row = payload.entries.single()
        assertEquals("Desktop test", row.description)
        assertEquals("synthetic-😀-secret", row.secret)
        assertEquals("工作", row.category)
    }
}
