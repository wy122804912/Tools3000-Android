package com.tools3000.android.feature.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Base64

class PasswordVaultStoreTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private class MemoryTestCipher : VaultSealCipher {
        override fun seal(plain: ByteArray): String {
            val xor = ByteArray(plain.size) { i -> (plain[i].toInt() xor 0x5A).toByte() }
            return "test:v1:" + Base64.getEncoder().encodeToString(xor)
        }

        override fun unseal(sealed: String): ByteArray? {
            if (!sealed.startsWith("test:v1:")) return null
            val raw = runCatching { Base64.getDecoder().decode(sealed.removePrefix("test:v1:")) }.getOrNull()
                ?: return null
            return ByteArray(raw.size) { i -> (raw[i].toInt() xor 0x5A).toByte() }
        }
    }

    @Test
    fun crudPersistenceAndMetaExcludesSecret() {
        var now = 1_000L
        val dir = tempFolder.newFolder("vault1")
        val cipher = MemoryTestCipher()
        val store = PasswordVaultStore(dir, cipher = cipher, nowMs = { now })
        assertTrue(store.loadIndex())

        val secret = "Synthetic-Pass-123!"
        val meta = store.add("Bank Account", secret).getOrThrow()
        assertEquals("Bank Account", meta.description)
        assertEquals(1, store.size())
        assertEquals(1L, store.currentRevision())

        // 磁盘文件不包含明文密码与描述
        val rawFile = File(dir, "passwords.vault").readText(Charsets.UTF_8)
        assertFalse(rawFile.contains(secret))
        assertFalse(rawFile.contains("Bank Account"))

        // 重新打开后能正确读元数据与解密明文
        val reopened = PasswordVaultStore(dir, cipher = cipher, nowMs = { now })
        assertTrue(reopened.loadIndex())
        assertEquals(1, reopened.size())
        assertEquals("Bank Account", reopened.listEntriesMeta().first().description)
        assertEquals(secret, reopened.revealSecret(meta.id))

        // 更新
        now = 2_000L
        val newSecret = "Synthetic-Pass-456!"
        reopened.update(meta.id, "Bank Main", newSecret).getOrThrow()
        assertEquals(2L, reopened.currentRevision())
        assertEquals("Bank Main", reopened.listEntriesMeta().first().description)
        assertEquals(newSecret, reopened.revealSecret(meta.id))
        assertFalse(reopened.isProtectedText(secret))
        assertTrue(reopened.isProtectedText(newSecret))

        // 删除
        assertTrue(reopened.remove(meta.id))
        assertEquals(0, reopened.size())
        assertFalse(reopened.isProtectedText(newSecret))
    }

    @Test
    fun validatorRejectsInvalidInputs() {
        assertFalse(PasswordVaultValidator.isValid("   ", "secret"))
        assertFalse(PasswordVaultValidator.isValid("line1\nline2", "secret"))
        assertFalse(PasswordVaultValidator.isValid("tab\tlabel", "secret"))
        assertFalse(PasswordVaultValidator.isValid("Label", ""))
        assertFalse(PasswordVaultValidator.isValid("Label", "abc\u0000def"))
        assertFalse(PasswordVaultValidator.isValid("Label with mypass inside", "mypass"))
        assertTrue(PasswordVaultValidator.isValid("Normal Label", " 0 "))
    }

    @Test
    fun protectedTextMatchesNormalizedLineEndingsAndLastDuplicateRemoval() {
        val dir = tempFolder.newFolder("vault2")
        val store = PasswordVaultStore(dir, cipher = MemoryTestCipher(), nowMs = { 100L })
        assertTrue(store.loadIndex())

        val multiLine = "line1\nline2"
        val first = store.add("One", multiLine).getOrThrow()
        val second = store.add("Two", multiLine).getOrThrow()

        assertTrue(store.isProtectedText("line1\r\nline2"))
        assertFalse(store.isProtectedText("LINE1\nLINE2"))

        // 删除第一条后仍有重复密码，过滤保持生效
        assertTrue(store.remove(first.id))
        assertTrue(store.isProtectedText("line1\r\nline2"))

        // 删除最后一条后才解除过滤
        assertTrue(store.remove(second.id))
        assertFalse(store.isProtectedText("line1\r\nline2"))
    }

    @Test
    fun corruptedFileFailsClosedAndIsNeverOverwritten() {
        val dir = tempFolder.newFolder("vault3")
        val file = File(dir, "passwords.vault")
        file.writeText("corrupted-bytes")

        val store = PasswordVaultStore(dir, cipher = MemoryTestCipher(), nowMs = { 100L })
        assertFalse(store.loadIndex())
        assertTrue(store.isCorrupted())
        assertTrue(store.isProtectedText("any-text"))
        assertTrue(store.add("New", "Secret").isFailure)
        assertEquals("corrupted-bytes", file.readText(Charsets.UTF_8))
    }

    @Test
    fun exportImportMergeAndReplaceAndPendingBackupStage() {
        var now = 1_000L
        val srcDir = tempFolder.newFolder("vault_src")
        val src = PasswordVaultStore(srcDir, cipher = MemoryTestCipher(), nowMs = { now })
        assertTrue(src.loadIndex())
        // 空库导出也必须显式包含 version、revision、entries 默认字段，兼容桌面端校验
        val emptyExport = src.exportBackupPlainJson("Phone A")
        assertNotNull(emptyExport)
        assertTrue(emptyExport!!.first.contains("\"version\":1"))
        assertTrue(emptyExport.first.contains("\"revision\":0"))
        assertTrue(emptyExport.first.contains("\"entries\":[]"))

        src.add("Site A", "Secret-A").getOrThrow()
        now = 2_000L
        src.add("Site B", "Secret-B").getOrThrow()

        val exported = src.exportBackupPlainJson("Phone A")
        assertNotNull(exported)
        val (plainJson, rev) = exported!!
        assertEquals(2L, rev)
        assertTrue(plainJson.contains("\"version\":1"))
        assertTrue(plainJson.contains("\"revision\":2"))
        assertTrue(plainJson.contains("\"entries\":["))

        // 暂存离线待传备份
        assertTrue(src.stagePendingBackup(plainJson, rev))
        assertTrue(src.hasPendingBackup())
        val staged = src.readPendingBackup()
        assertNotNull(staged)
        assertEquals(rev, staged!!.second)
        src.clearPendingBackup()
        assertFalse(src.hasPendingBackup())
        assertNull(src.readPendingBackup())

        // MERGE 模式：保留本地独有条目并导入备份
        val dstDir = tempFolder.newFolder("vault_dst")
        val dst = PasswordVaultStore(dstDir, cipher = MemoryTestCipher(), nowMs = { 3_000L })
        assertTrue(dst.loadIndex())
        dst.add("Local C", "Secret-C").getOrThrow()

        val mergeSummary = dst.importBackupPlainJson(plainJson, VaultRestoreMode.MERGE).getOrThrow()
        assertEquals(2, mergeSummary.addedCount)
        assertEquals(3, mergeSummary.totalCount)

        // 再次 MERGE 应去重不再新增
        val mergeAgain = dst.importBackupPlainJson(plainJson, VaultRestoreMode.MERGE).getOrThrow()
        assertEquals(0, mergeAgain.addedCount)
        assertEquals(3, mergeAgain.totalCount)

        // REPLACE 模式：仅保留备份条目
        val replaceSummary = dst.importBackupPlainJson(plainJson, VaultRestoreMode.REPLACE).getOrThrow()
        assertEquals(2, replaceSummary.totalCount)
        assertTrue(dst.isProtectedText("Secret-A"))
        assertTrue(dst.isProtectedText("Secret-B"))
        assertFalse(dst.isProtectedText("Secret-C"))
    }
}
