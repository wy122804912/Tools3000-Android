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
    fun metadataEditPreservesStateProtectionAndBackup() {
        var now = 1000L
        val dir = tempFolder.newFolder("rename")
        val cipher = MemoryTestCipher()
        val store = PasswordVaultStore(dir, cipher, nowMs = { now })
        val secret = "synthetic-example-a"
        val first = store.add("邮件", secret, "工作").getOrThrow()
        val pinned = store.togglePin(first.id).getOrThrow()
        val second = store.add("相同密码", secret).getOrThrow()
        val hidden = store.toggleHidden(second.id).getOrThrow()
        store.add("新邮件", "synthetic-example-b").getOrThrow()
        val before = store.currentRevision()
        val file = File(dir, "passwords.vault")
        val original = file.readBytes()
        now += 1000L
        for (invalid in listOf(" ", "含有$secret", "a\nb", "a\tb", "a\u0000b", "汉".repeat(171), "相同密码")) {
            assertTrue(store.updateMetadata(first.id, invalid, "工作").isFailure)
        }
        for (invalid in listOf("含有$secret", "a\nb", "a\tb", "汉".repeat(22))) {
            assertTrue(store.updateMetadata(first.id, "新名称", invalid).isFailure)
        }
        assertTrue(store.updateMetadata("missing", "新描述", "").isFailure)
        assertEquals(pinned, store.updateMetadata(first.id, "  邮件  ", " 工作 ").getOrThrow())
        assertEquals(before, store.currentRevision())
        assertTrue(original.contentEquals(file.readBytes()))

        val updated = store.updateMetadata(first.id, "  新邮件  ", " 自定义 ").getOrThrow()
        assertEquals(pinned.copy(description = "新邮件", category = "自定义", updatedAtMs = now), updated)
        val renamedHidden = store.updateMetadata(second.id, "隐藏邮件", "").getOrThrow()
        assertEquals(hidden.copy(description = "隐藏邮件", updatedAtMs = now), renamedHidden)
        assertEquals(before + 2, store.revisionFlow.value)
        assertTrue(store.isProtectedText(secret))
        val reopened = PasswordVaultStore(dir, cipher)
        assertTrue(reopened.loadIndex())
        assertEquals(updated, reopened.listEntriesMeta().first())
        assertEquals(renamedHidden, reopened.listEntriesMeta().last())
        assertEquals(secret, reopened.revealSecret(first.id))
        val (payload, revision) = reopened.exportBackupPlainJson("test")!!
        assertEquals(before + 2, revision)
        val restored = PasswordVaultStore(tempFolder.newFolder("restored"), cipher)
        restored.importBackupPlainJson(payload, VaultRestoreMode.ADD_ONLY).getOrThrow()
        assertEquals(updated, restored.listEntriesMeta().first())
        assertEquals(renamedHidden, restored.listEntriesMeta().last())
        assertEquals(secret, restored.revealSecret(second.id))
        assertTrue(restored.updateMetadata(first.id, updated.description, "").getOrThrow().category.isEmpty())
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

    @Test
    fun pinAndHiddenOrderingMutuallyExclusiveAndProtectionKept() {
        var now = 1_000L
        val dir = tempFolder.newFolder("vault_pin_hide")
        val cipher = MemoryTestCipher()
        val store = PasswordVaultStore(dir, cipher = cipher, nowMs = { now })
        assertTrue(store.loadIndex())

        val e1 = store.add("Old Common", "Secret-1").getOrThrow()
        now = 2_000L
        val e2 = store.add("Mid Common", "Secret-2").getOrThrow()
        now = 3_000L
        val e3 = store.add("New Common", "Secret-3").getOrThrow()
        assertEquals(listOf(e3.id, e2.id, e1.id), store.listEntriesMeta().map { it.id })

        // 置顶旧条目应排到最前
        now = 4_000L
        val pinned = store.togglePin(e1.id).getOrThrow()
        assertTrue(pinned.pinned)
        assertFalse(pinned.hidden)
        assertEquals(listOf(e1.id, e3.id, e2.id), store.listEntriesMeta().map { it.id })

        // 隐藏已置顶条目会自动取消置顶、排到最后，且防泄露过滤依然生效
        now = 5_000L
        val hidden = store.toggleHidden(e1.id).getOrThrow()
        assertTrue(hidden.hidden)
        assertFalse(hidden.pinned)
        assertEquals(listOf(e3.id, e2.id, e1.id), store.listEntriesMeta().map { it.id })
        assertTrue(store.isProtectedText("Secret-1"))

        // 对已隐藏条目置顶会自动取消隐藏并排回最前
        now = 6_000L
        val repinned = store.togglePin(e1.id).getOrThrow()
        assertTrue(repinned.pinned)
        assertFalse(repinned.hidden)
        assertEquals(listOf(e1.id, e3.id, e2.id), store.listEntriesMeta().map { it.id })

        // 再次隐藏 e2 并验证重启持久化保留状态
        now = 7_000L
        store.toggleHidden(e2.id).getOrThrow()
        val reopened = PasswordVaultStore(dir, cipher = cipher, nowMs = { now })
        assertTrue(reopened.loadIndex())
        val metas = reopened.listEntriesMeta()
        assertEquals(listOf(e1.id, e3.id, e2.id), metas.map { it.id })
        assertTrue(metas[0].pinned && !metas[0].hidden)
        assertTrue(!metas[1].pinned && !metas[1].hidden)
        assertTrue(!metas[2].pinned && metas[2].hidden)
        assertTrue(reopened.isProtectedText("Secret-2"))
    }

    @Test
    fun backupExportAndRestorePreservesPinnedHiddenAndLegacyCompat() {
        var now = 1_000L
        val srcDir = tempFolder.newFolder("vault_bak_flags_src")
        val src = PasswordVaultStore(srcDir, cipher = MemoryTestCipher(), nowMs = { now })
        assertTrue(src.loadIndex())

        val ePin = src.add("Pinned Item", "Sec-Pin").getOrThrow()
        now = 2_000L
        val eHide = src.add("Hidden Item", "Sec-Hide").getOrThrow()
        now = 3_000L
        src.togglePin(ePin.id).getOrThrow()
        now = 4_000L
        src.toggleHidden(eHide.id).getOrThrow()

        val (plainJson, _) = src.exportBackupPlainJson("Phone Flag")!!
        assertTrue(plainJson.contains("\"pinned\":true"))
        assertTrue(plainJson.contains("\"hidden\":true"))

        // MERGE 恢复保留 pinned / hidden
        val mergeDir = tempFolder.newFolder("vault_bak_flags_merge")
        val mergeStore = PasswordVaultStore(mergeDir, cipher = MemoryTestCipher(), nowMs = { 5_000L })
        assertTrue(mergeStore.loadIndex())
        mergeStore.importBackupPlainJson(plainJson, VaultRestoreMode.MERGE).getOrThrow()
        val mergedByDesc = mergeStore.listEntriesMeta().associateBy { it.description }
        assertTrue(mergedByDesc["Pinned Item"]!!.pinned)
        assertTrue(mergedByDesc["Hidden Item"]!!.hidden)

        // REPLACE 恢复保留 pinned / hidden 且旧版无 pinned/hidden 字段的备份 JSON 可兼容导入
        val legacyJson = """
            {
              "version": 1,
              "deviceName": "Legacy Phone",
              "revision": 10,
              "updatedAtMs": 6000,
              "entries": [
                {"id": "old-1", "description": "Legacy Entry", "secret": "Old-Sec", "createdAtMs": 1000, "updatedAtMs": 2000}
              ]
            }
        """.trimIndent()
        val replaceDir = tempFolder.newFolder("vault_bak_flags_replace")
        val replaceStore = PasswordVaultStore(replaceDir, cipher = MemoryTestCipher(), nowMs = { 7_000L })
        assertTrue(replaceStore.loadIndex())
        replaceStore.importBackupPlainJson(plainJson, VaultRestoreMode.REPLACE).getOrThrow()
        val replacedByDesc = replaceStore.listEntriesMeta().associateBy { it.description }
        assertTrue(replacedByDesc["Pinned Item"]!!.pinned)
        assertTrue(replacedByDesc["Hidden Item"]!!.hidden)

        replaceStore.importBackupPlainJson(legacyJson, VaultRestoreMode.MERGE).getOrThrow()
        val legacyMeta = replaceStore.listEntriesMeta().first { it.id == "old-1" }
        assertFalse(legacyMeta.pinned)
        assertFalse(legacyMeta.hidden)
        assertEquals("", legacyMeta.category)
    }

    @Test
    fun categoryCrudValidationAndBackupRoundTrip() {
        var now = 1_000L
        val dir = tempFolder.newFolder("vault_cat")
        val cipher = MemoryTestCipher()
        val store = PasswordVaultStore(dir, cipher = cipher, nowMs = { now })
        assertTrue(store.loadIndex())

        // 分类不可包含密码明文或换行
        assertTrue(store.add("Bad Cat", "MySecret1!", category = "cat-MySecret1!").isFailure)
        assertTrue(store.add("Bad Cat", "MySecret1!", category = "line1\nline2").isFailure)
        assertTrue(store.add("Bad Cat", "MySecret1!", category = "a".repeat(65)).isFailure)

        val added = store.add("Corp Mail", "MailSecret1!", category = "  工作  ").getOrThrow()
        assertEquals("工作", added.category)

        now = 2_000L
        val updated = store.update(added.id, "Corp Mail", "MailSecret1!", category = "金融").getOrThrow()
        assertEquals("金融", updated.category)

        val reopened = PasswordVaultStore(dir, cipher = cipher, nowMs = { now })
        assertTrue(reopened.loadIndex())
        assertEquals("金融", reopened.listEntriesMeta().first().category)

        val (plainJson, _) = reopened.exportBackupPlainJson("Phone Cat")!!
        assertTrue(plainJson.contains("\"category\":\"金融\""))

        val restoreDir = tempFolder.newFolder("vault_cat_restore")
        val restored = PasswordVaultStore(restoreDir, cipher = cipher, nowMs = { 3_000L })
        assertTrue(restored.loadIndex())
        restored.importBackupPlainJson(plainJson, VaultRestoreMode.MERGE).getOrThrow()
        assertEquals("金融", restored.listEntriesMeta().first().category)
    }

    @Test
    fun batchImportDeduplicatesAppliesDefaultCategoryAndProtectsSecrets() {
        val dir = tempFolder.newFolder("vault_batch_import")
        val store = PasswordVaultStore(dir, cipher = MemoryTestCipher(), nowMs = { 1_000L })
        assertTrue(store.loadIndex())
        store.add("Existing", "ExistPass1!", category = "工作").getOrThrow()

        val candidates = listOf(
            ImportedPasswordCandidate("Existing", "ExistPass1!", category = "工作"), // 重复
            ImportedPasswordCandidate("New One", "NewPass1!", category = ""), // 补齐默认分类
            ImportedPasswordCandidate("New Two", "NewPass2!", category = "服务器", pinned = true), // 保留原分类和置顶
            ImportedPasswordCandidate("Bad", "BadPass!", category = "BadPass!"), // 非法
        )
        val summary = store.importCandidates(candidates, defaultCategory = "生活").getOrThrow()
        assertEquals(2, summary.addedCount)
        assertEquals(1, summary.duplicateCount)
        assertEquals(1, summary.invalidCount)
        assertEquals(3, summary.totalCount)

        val byDesc = store.listEntriesMeta().associateBy { it.description }
        assertEquals("生活", byDesc["New One"]!!.category)
        assertEquals("服务器", byDesc["New Two"]!!.category)
        assertTrue(byDesc["New Two"]!!.pinned)
        assertTrue(store.isProtectedText("NewPass1!"))
        assertTrue(store.isProtectedText("NewPass2!"))

        // 全部重复再次导入不应递增 revision
        val revBefore = store.currentRevision()
        val second = store.importCandidates(listOf(candidates[0], candidates[1]), defaultCategory = "生活").getOrThrow()
        assertEquals(0, second.addedCount)
        assertEquals(2, second.duplicateCount)
        assertEquals(revBefore, store.currentRevision())
    }
}
