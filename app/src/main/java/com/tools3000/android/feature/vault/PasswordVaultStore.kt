package com.tools3000.android.feature.vault

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/**
 * 手机版独立加密密码库存储：
 * - 外层信封加密索引、描述、排序、matchKey 与 matchTag；
 * - 每条密码本体独立加密保存，锁定态浏览绝不解密任何明文；
 * - 损坏文件 fail-closed（禁止覆盖且 isProtectedText 返回 true）。
 */
class PasswordVaultStore(
    private val vaultDir: File,
    private val cipher: VaultSealCipher = KeystoreVaultSealCipher,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    @Serializable
    private data class StoredEntry(
        val id: String,
        val description: String,
        val encryptedSecret: String,
        val matchTag: String,
        val createdAtMs: Long,
        val updatedAtMs: Long,
        val pinned: Boolean = false,
        val hidden: Boolean = false,
        val category: String = "",
    )

    @Serializable
    private data class StoredEnvelope(
        val version: Int = 1,
        val revision: Long = 0L,
        val updatedAtMs: Long = 0L,
        val matchKey: String = "",
        val entries: List<StoredEntry> = emptyList(),
    )

    @Serializable
    private data class PendingBackupRecord(
        val revision: Long,
        val backupPlainJson: String,
        val stagedAtMs: Long,
    )

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val lock = Any()
    private val vaultFile = File(vaultDir, "passwords.vault")
    private val pendingBackupFile = File(vaultDir, "pending_backup.seal")

    private var loaded: Boolean = false
    private var corrupted: Boolean = false
    private var revision: Long = 0L
    private var lastUpdatedAtMs: Long = 0L
    private var matchKey: String = ""
    private var storedEntries: MutableList<StoredEntry> = mutableListOf()
    private var tagSet: Set<String> = emptySet()

    private val _entriesMeta = MutableStateFlow<List<VaultEntryMeta>>(emptyList())
    val entriesMeta: StateFlow<List<VaultEntryMeta>> = _entriesMeta.asStateFlow()

    private val _revisionFlow = MutableStateFlow(0L)
    val revisionFlow: StateFlow<Long> = _revisionFlow.asStateFlow()

    private val _corruptedFlow = MutableStateFlow(false)
    val corruptedFlow: StateFlow<Boolean> = _corruptedFlow.asStateFlow()

    private val _hasPendingBackup = MutableStateFlow(pendingBackupFile.exists())
    val hasPendingBackupFlow: StateFlow<Boolean> = _hasPendingBackup.asStateFlow()

    fun loadIndex(): Boolean {
        return synchronized(lock) {
            loadIndexLocked()
        }
    }

    fun isCorrupted(): Boolean = synchronized(lock) { corrupted }

    fun currentRevision(): Long = synchronized(lock) { revision }

    fun size(): Int = synchronized(lock) { storedEntries.size }

    fun listEntriesMeta(): List<VaultEntryMeta> = synchronized(lock) {
        storedEntries.map { toMeta(it) }
    }

    fun isProtectedText(value: String): Boolean {
        if (value.isEmpty()) return false
        return synchronized(lock) {
            if (!loaded) loadIndexLocked()
            if (corrupted) return@synchronized true
            if (tagSet.isEmpty() || matchKey.isBlank()) return@synchronized false
            val tag = VaultContentMatcher.contentTag(matchKey, value)
            tag.isEmpty() || tag in tagSet
        }
    }

    fun add(description: String, secret: String, category: String = ""): Result<VaultEntryMeta> = synchronized(lock) {
        if (!ensureLoadedForWriteLocked()) {
            return@synchronized Result.failure(IllegalStateException("密码库文件异常，已阻止写入以防数据覆盖"))
        }
        val cleanDesc = description.trim()
        val cleanCategory = PasswordVaultValidator.normalizeCategory(category)
        if (!PasswordVaultValidator.isValid(cleanDesc, secret)) {
            return@synchronized Result.failure(IllegalArgumentException("描述或密码格式无效，且描述中不能包含密码明文"))
        }
        if (!PasswordVaultValidator.isValidCategory(cleanCategory, secret)) {
            return@synchronized Result.failure(IllegalArgumentException("分类格式无效（最多 64 字节、不可换行且不能包含密码明文）"))
        }
        if (storedEntries.size >= PasswordVaultValidator.MAX_ENTRIES) {
            return@synchronized Result.failure(IllegalStateException("密码库条目已达上限"))
        }
        val key = ensureMatchKeyLocked()
        val sealedSecret = runCatching { cipher.seal(secret.toByteArray(Charsets.UTF_8)) }
            .getOrElse { return@synchronized Result.failure(it) }
        val tag = VaultContentMatcher.contentTag(key, secret)
        if (tag.isEmpty()) {
            return@synchronized Result.failure(IllegalStateException("无法生成防泄露指纹"))
        }
        val ts = nowMs()
        val entry = StoredEntry(
            id = "mv-${UUID.randomUUID().toString().replace("-", "")}",
            description = cleanDesc,
            encryptedSecret = sealedSecret,
            matchTag = tag,
            createdAtMs = ts,
            updatedAtMs = ts,
            category = cleanCategory,
        )
        val next = ArrayList<StoredEntry>(storedEntries.size + 1).apply {
            add(entry)
            addAll(storedEntries)
        }
        if (!commitLocked(next, revision + 1L, ts)) {
            return@synchronized Result.failure(IllegalStateException("保存密码库失败"))
        }
        Result.success(toMeta(entry))
    }

    fun updateMetadata(id: String, description: String, category: String): Result<VaultEntryMeta> = synchronized(lock) {
        if (!ensureLoadedForWriteLocked()) {
            return@synchronized Result.failure(IllegalStateException("密码库文件异常，已阻止写入以防数据覆盖"))
        }
        val idx = storedEntries.indexOfFirst { it.id == id }
        if (idx < 0) return@synchronized Result.failure(IllegalArgumentException("未找到对应条目"))
        val existing = storedEntries[idx]
        val clean = description.trim()
        val cleanCategory = PasswordVaultValidator.normalizeCategory(category)
        if (clean == existing.description && cleanCategory == existing.category) {
            return@synchronized Result.success(toMeta(existing))
        }

        // 仅在库内校验描述和分类，不把密码交给界面，也不重新加密原条目。
        val secret = revealSecret(id)
            ?: return@synchronized Result.failure(IllegalStateException("无法验证条目，未保存修改"))
        if ('\u0000' in clean || !PasswordVaultValidator.isValid(clean, secret)) {
            return@synchronized Result.failure(IllegalArgumentException("描述不能为空、换行或包含密码，最多 512 字节"))
        }
        if (!PasswordVaultValidator.isValidCategory(cleanCategory, secret)) {
            return@synchronized Result.failure(IllegalArgumentException("分类不可换行或包含密码，最多 64 字节"))
        }
        if (clean != existing.description && storedEntries.any {
                it.id != id && it.description == clean && it.matchTag == existing.matchTag
            }
        ) {
            return@synchronized Result.failure(IllegalArgumentException("相同描述和密码的条目已存在"))
        }
        val ts = nowMs()
        val updated = existing.copy(description = clean, category = cleanCategory, updatedAtMs = ts)
        val next = storedEntries.toMutableList()
        next[idx] = updated
        if (!commitLocked(next, revision + 1L, ts)) {
            return@synchronized Result.failure(IllegalStateException("修改条目失败"))
        }
        Result.success(toMeta(updated))
    }

    fun update(id: String, description: String, secret: String, category: String = ""): Result<VaultEntryMeta> = synchronized(lock) {
        if (!ensureLoadedForWriteLocked()) {
            return@synchronized Result.failure(IllegalStateException("密码库文件异常，已阻止写入以防数据覆盖"))
        }
        val idx = storedEntries.indexOfFirst { it.id == id }
        if (idx < 0) {
            return@synchronized Result.failure(IllegalArgumentException("未找到对应条目"))
        }
        val cleanDesc = description.trim()
        val cleanCategory = PasswordVaultValidator.normalizeCategory(category)
        if (!PasswordVaultValidator.isValid(cleanDesc, secret)) {
            return@synchronized Result.failure(IllegalArgumentException("描述或密码格式无效，且描述中不能包含密码明文"))
        }
        if (!PasswordVaultValidator.isValidCategory(cleanCategory, secret)) {
            return@synchronized Result.failure(IllegalArgumentException("分类格式无效（最多 64 字节、不可换行且不能包含密码明文）"))
        }
        val key = ensureMatchKeyLocked()
        val sealedSecret = runCatching { cipher.seal(secret.toByteArray(Charsets.UTF_8)) }
            .getOrElse { return@synchronized Result.failure(it) }
        val tag = VaultContentMatcher.contentTag(key, secret)
        if (tag.isEmpty()) {
            return@synchronized Result.failure(IllegalStateException("无法生成防泄露指纹"))
        }
        val existing = storedEntries[idx]
        val ts = nowMs()
        val updated = existing.copy(
            description = cleanDesc,
            encryptedSecret = sealedSecret,
            matchTag = tag,
            updatedAtMs = ts,
            category = cleanCategory,
        )
        val next = storedEntries.toMutableList()
        next[idx] = updated
        next.removeAt(idx)
        next.add(0, updated)
        if (!commitLocked(next, revision + 1L, ts)) {
            return@synchronized Result.failure(IllegalStateException("更新密码库失败"))
        }
        Result.success(toMeta(updated))
    }

    fun importCandidates(
        candidates: List<ImportedPasswordCandidate>,
        defaultCategory: String = "",
    ): Result<VaultBatchImportSummary> = synchronized(lock) {
        if (!ensureLoadedForWriteLocked()) {
            return@synchronized Result.failure(IllegalStateException("密码库文件异常，已阻止写入以防数据覆盖"))
        }
        val cleanDefaultCat = PasswordVaultValidator.normalizeCategory(defaultCategory)
        if (!PasswordVaultValidator.isValidCategory(cleanDefaultCat)) {
            return@synchronized Result.failure(IllegalArgumentException("默认分类格式无效（最多 64 字节且不可换行）"))
        }
        if (candidates.isEmpty()) {
            return@synchronized Result.success(VaultBatchImportSummary(0, 0, 0, storedEntries.size))
        }

        val key = ensureMatchKeyLocked()
        val nextEntries = storedEntries.toMutableList()
        val dedupeKeys = HashSet<String>(nextEntries.size + candidates.size)
        for (e in nextEntries) {
            dedupeKeys.add("${e.description}\u0000${e.matchTag}")
        }

        var added = 0
        var duplicates = 0
        var invalid = 0
        val ts = nowMs()

        for (raw in candidates) {
            if (nextEntries.size >= PasswordVaultValidator.MAX_ENTRIES) {
                invalid += 1
                continue
            }
            val desc = raw.description.trim()
            val secret = raw.secret
            val cat = PasswordVaultValidator.normalizeCategory(raw.category).ifEmpty { cleanDefaultCat }
            if (!PasswordVaultValidator.isValid(desc, secret) || !PasswordVaultValidator.isValidCategory(cat, secret)) {
                invalid += 1
                continue
            }
            val tag = VaultContentMatcher.contentTag(key, secret)
            if (tag.isEmpty()) {
                invalid += 1
                continue
            }
            val dk = "$desc\u0000$tag"
            if (!dedupeKeys.add(dk)) {
                duplicates += 1
                continue
            }
            val sealedSecret = runCatching { cipher.seal(secret.toByteArray(Charsets.UTF_8)) }.getOrNull()
            if (sealedSecret == null) {
                dedupeKeys.remove(dk)
                invalid += 1
                continue
            }
            val normalizedHidden = raw.hidden
            val normalizedPinned = if (normalizedHidden) false else raw.pinned
            nextEntries.add(
                StoredEntry(
                    id = "mv-${UUID.randomUUID().toString().replace("-", "")}",
                    description = desc,
                    encryptedSecret = sealedSecret,
                    matchTag = tag,
                    createdAtMs = ts,
                    updatedAtMs = ts,
                    pinned = normalizedPinned,
                    hidden = normalizedHidden,
                    category = cat,
                ),
            )
            added += 1
        }

        if (added > 0 && !commitLocked(nextEntries, revision + 1L, ts)) {
            return@synchronized Result.failure(IllegalStateException("写入导入数据失败"))
        }
        Result.success(
            VaultBatchImportSummary(
                addedCount = added,
                duplicateCount = duplicates,
                invalidCount = invalid,
                totalCount = if (added > 0) storedEntries.size else nextEntries.size,
            ),
        )
    }

    fun togglePin(id: String): Result<VaultEntryMeta> = synchronized(lock) {
        if (!ensureLoadedForWriteLocked()) {
            return@synchronized Result.failure(IllegalStateException("密码库文件异常，已阻止写入以防数据覆盖"))
        }
        val idx = storedEntries.indexOfFirst { it.id == id }
        if (idx < 0) {
            return@synchronized Result.failure(IllegalArgumentException("未找到对应条目"))
        }
        val existing = storedEntries[idx]
        val nextPinned = !existing.pinned
        val ts = nowMs()
        val updated = existing.copy(
            pinned = nextPinned,
            hidden = if (nextPinned) false else existing.hidden,
            updatedAtMs = ts,
        )
        val next = storedEntries.toMutableList()
        next[idx] = updated
        val sorted = sortEntries(next)
        if (!commitLocked(sorted, revision + 1L, ts)) {
            return@synchronized Result.failure(IllegalStateException("更新置顶状态失败"))
        }
        Result.success(toMeta(updated))
    }

    fun toggleHidden(id: String): Result<VaultEntryMeta> = synchronized(lock) {
        if (!ensureLoadedForWriteLocked()) {
            return@synchronized Result.failure(IllegalStateException("密码库文件异常，已阻止写入以防数据覆盖"))
        }
        val idx = storedEntries.indexOfFirst { it.id == id }
        if (idx < 0) {
            return@synchronized Result.failure(IllegalArgumentException("未找到对应条目"))
        }
        val existing = storedEntries[idx]
        val nextHidden = !existing.hidden
        val ts = nowMs()
        val updated = existing.copy(
            hidden = nextHidden,
            pinned = if (nextHidden) false else existing.pinned,
            updatedAtMs = ts,
        )
        val next = storedEntries.toMutableList()
        next[idx] = updated
        val sorted = sortEntries(next)
        if (!commitLocked(sorted, revision + 1L, ts)) {
            return@synchronized Result.failure(IllegalStateException("更新隐藏状态失败"))
        }
        Result.success(toMeta(updated))
    }

    fun remove(id: String): Boolean = synchronized(lock) {
        if (!ensureLoadedForWriteLocked()) return@synchronized false
        val next = storedEntries.filterNot { it.id == id }
        if (next.size == storedEntries.size) return@synchronized false
        commitLocked(next, revision + 1L, nowMs())
    }

    fun revealSecret(id: String): String? = synchronized(lock) {
        if (!loaded && !loadIndexLocked()) return@synchronized null
        if (corrupted) return@synchronized null
        val entry = storedEntries.firstOrNull { it.id == id } ?: return@synchronized null
        val bytes = cipher.unseal(entry.encryptedSecret) ?: return@synchronized null
        try {
            String(bytes, Charsets.UTF_8)
        } finally {
            bytes.fill(0)
        }
    }

    fun exportBackupPlainJson(deviceName: String): Pair<String, Long>? = synchronized(lock) {
        if (!loaded && !loadIndexLocked()) return@synchronized null
        if (corrupted) return@synchronized null
        val backupEntries = ArrayList<VaultBackupEntry>(storedEntries.size)
        for (entry in storedEntries) {
            val bytes = cipher.unseal(entry.encryptedSecret) ?: return@synchronized null
            val secret = try {
                String(bytes, Charsets.UTF_8)
            } finally {
                bytes.fill(0)
            }
            backupEntries.add(
                VaultBackupEntry(
                    id = entry.id,
                    description = entry.description,
                    secret = secret,
                    createdAtMs = entry.createdAtMs,
                    updatedAtMs = entry.updatedAtMs,
                    pinned = entry.pinned,
                    hidden = entry.hidden,
                    category = entry.category,
                ),
            )
        }
        val payload = VaultBackupPayload(
            version = 1,
            deviceName = deviceName.trim().ifBlank { "Android" },
            revision = revision,
            updatedAtMs = if (lastUpdatedAtMs > 0L) lastUpdatedAtMs else nowMs(),
            entries = backupEntries,
        )
        json.encodeToString(payload) to revision
    }

    fun importBackupPlainJson(
        backupPlainJson: String,
        mode: VaultRestoreMode,
    ): Result<VaultRestoreSummary> = synchronized(lock) {
        if (!ensureLoadedForWriteLocked()) {
            return@synchronized Result.failure(IllegalStateException("本地密码库文件异常，无法恢复"))
        }
        val payload = runCatching { json.decodeFromString<VaultBackupPayload>(backupPlainJson) }
            .getOrElse { return@synchronized Result.failure(IllegalArgumentException("备份数据格式无效")) }
        if (payload.version != 1 || payload.entries.size > PasswordVaultValidator.MAX_ENTRIES) {
            return@synchronized Result.failure(IllegalArgumentException("备份版本不支持或条目超限"))
        }

        val key = ensureMatchKeyLocked()
        val incomingStored = ArrayList<StoredEntry>(payload.entries.size)
        val incomingSecrets = HashMap<String, String>(payload.entries.size)
        for (raw in payload.entries) {
            val desc = raw.description.trim()
            val cleanCat = PasswordVaultValidator.normalizeCategory(raw.category)
            if (raw.id.isBlank() ||
                !PasswordVaultValidator.isValid(desc, raw.secret) ||
                !PasswordVaultValidator.isValidCategory(cleanCat, raw.secret)
            ) {
                return@synchronized Result.failure(IllegalArgumentException("备份包含非法条目，已取消恢复"))
            }
            val sealedSecret = runCatching { cipher.seal(raw.secret.toByteArray(Charsets.UTF_8)) }
                .getOrElse { return@synchronized Result.failure(it) }
            val tag = VaultContentMatcher.contentTag(key, raw.secret)
            if (tag.isEmpty()) {
                return@synchronized Result.failure(IllegalStateException("无法生成防泄露指纹"))
            }
            val ts = if (raw.updatedAtMs > 0L) raw.updatedAtMs else nowMs()
            val created = if (raw.createdAtMs > 0L) raw.createdAtMs else ts
            val normalizedHidden = raw.hidden
            val normalizedPinned = if (normalizedHidden) false else raw.pinned
            incomingStored.add(
                StoredEntry(
                    id = raw.id,
                    description = desc,
                    encryptedSecret = sealedSecret,
                    matchTag = tag,
                    createdAtMs = created,
                    updatedAtMs = ts,
                    pinned = normalizedPinned,
                    hidden = normalizedHidden,
                    category = cleanCat,
                ),
            )
            incomingSecrets[raw.id] = raw.secret
        }

        val nextEntries: MutableList<StoredEntry>
        var added = 0
        var updated = 0
        if (mode == VaultRestoreMode.ADD_ONLY) {
            nextEntries = storedEntries.toMutableList()
            val ids = storedEntries.mapTo(HashSet()) { it.id }
            val seen = storedEntries.mapTo(HashSet()) { Triple(it.description, it.matchTag, it.category) }
            for (entry in incomingStored) {
                if (!seen.add(Triple(entry.description, entry.matchTag, entry.category))) continue
                val id = if (ids.add(entry.id)) entry.id else UUID.randomUUID().toString().also { ids.add(it) }
                nextEntries.add(entry.copy(id = id))
                added++
            }
            if (added == 0) {
                return@synchronized Result.success(VaultRestoreSummary(0, 0, storedEntries.size))
            }
            if (nextEntries.size > PasswordVaultValidator.MAX_ENTRIES) {
                return@synchronized Result.failure(IllegalArgumentException("合并后条目超限"))
            }
        } else if (mode == VaultRestoreMode.REPLACE) {
            nextEntries = incomingStored
            added = incomingStored.size
        } else {
            nextEntries = storedEntries.toMutableList()
            val idIndex = HashMap<String, Int>()
            val contentKeys = HashSet<String>()
            nextEntries.forEachIndexed { i, e ->
                idIndex[e.id] = i
                contentKeys.add("${e.description}\u0000${e.matchTag}")
            }
            for (inc in incomingStored) {
                val existingIdx = idIndex[inc.id]
                val ck = "${inc.description}\u0000${inc.matchTag}"
                if (existingIdx != null) {
                    val cur = nextEntries[existingIdx]
                    if (inc.updatedAtMs > cur.updatedAtMs) {
                        nextEntries[existingIdx] = inc
                        contentKeys.add(ck)
                        updated += 1
                    }
                } else if (!contentKeys.contains(ck)) {
                    nextEntries.add(inc)
                    idIndex[inc.id] = nextEntries.lastIndex
                    contentKeys.add(ck)
                    added += 1
                }
            }
            nextEntries.sortByDescending { it.updatedAtMs }
        }

        val nextRev = if (mode == VaultRestoreMode.ADD_ONLY) revision + 1L else maxOf(revision, payload.revision) + 1L
        val ts = nowMs()
        if (!commitLocked(nextEntries, nextRev, ts)) {
            return@synchronized Result.failure(IllegalStateException("写入恢复数据失败"))
        }
        incomingSecrets.clear()
        Result.success(VaultRestoreSummary(addedCount = added, updatedCount = updated, totalCount = nextEntries.size))
    }

    fun stagePendingBackup(backupPlainJson: String, revision: Long): Boolean = synchronized(lock) {
        if (backupPlainJson.isBlank()) return@synchronized false
        val record = PendingBackupRecord(revision = revision, backupPlainJson = backupPlainJson, stagedAtMs = nowMs())
        val raw = json.encodeToString(record).toByteArray(Charsets.UTF_8)
        val ok = runCatching {
            val sealed = cipher.seal(raw)
            atomicWriteText(pendingBackupFile, sealed)
        }.getOrDefault(false)
        raw.fill(0)
        _hasPendingBackup.value = ok || pendingBackupFile.exists()
        ok
    }

    fun readPendingBackup(): Pair<String, Long>? = synchronized(lock) {
        if (!pendingBackupFile.exists()) return@synchronized null
        val sealed = runCatching { pendingBackupFile.readText(Charsets.UTF_8) }.getOrNull() ?: return@synchronized null
        val bytes = cipher.unseal(sealed) ?: return@synchronized null
        try {
            val record = json.decodeFromString<PendingBackupRecord>(String(bytes, Charsets.UTF_8))
            record.backupPlainJson to record.revision
        } catch (_: Exception) {
            null
        } finally {
            bytes.fill(0)
        }
    }

    fun clearPendingBackup() {
        synchronized(lock) {
            runCatching { pendingBackupFile.delete() }
            _hasPendingBackup.value = false
        }
    }

    fun hasPendingBackup(): Boolean = synchronized(lock) { pendingBackupFile.exists() }

    private fun loadIndexLocked(): Boolean {
        loaded = false
        corrupted = false
        if (!vaultFile.exists()) {
            storedEntries = mutableListOf()
            tagSet = emptySet()
            revision = 0L
            lastUpdatedAtMs = 0L
            matchKey = ""
            loaded = true
            publishStateLocked()
            return true
        }
        return runCatching {
            val sealed = vaultFile.readText(Charsets.UTF_8)
            val bytes = cipher.unseal(sealed) ?: throw IllegalStateException("unseal_failed")
            val envText = try {
                String(bytes, Charsets.UTF_8)
            } finally {
                bytes.fill(0)
            }
            val env = json.decodeFromString<StoredEnvelope>(envText)
            if (env.version != 1) throw IllegalStateException("bad_version")
            revision = env.revision.coerceAtLeast(0L)
            lastUpdatedAtMs = env.updatedAtMs.coerceAtLeast(0L)
            matchKey = env.matchKey
            storedEntries = sortEntries(env.entries).toMutableList()
            tagSet = storedEntries.map { it.matchTag }.filter { it.isNotEmpty() }.toSet()
            loaded = true
            corrupted = false
            publishStateLocked()
            true
        }.getOrElse {
            storedEntries = mutableListOf()
            tagSet = emptySet()
            loaded = true
            corrupted = true
            publishStateLocked()
            false
        }
    }

    private fun ensureLoadedForWriteLocked(): Boolean {
        if (!loaded) loadIndexLocked()
        return !corrupted
    }

    private fun ensureMatchKeyLocked(): String {
        if (matchKey.isBlank()) {
            matchKey = VaultContentMatcher.generateMatchKeyBase64()
        }
        return matchKey
    }

    private fun commitLocked(nextEntries: List<StoredEntry>, nextRevision: Long, ts: Long): Boolean {
        val sortedEntries = sortEntries(nextEntries)
        val env = StoredEnvelope(
            version = 1,
            revision = nextRevision,
            updatedAtMs = ts,
            matchKey = ensureMatchKeyLocked(),
            entries = sortedEntries,
        )
        val plain = json.encodeToString(env).toByteArray(Charsets.UTF_8)
        val ok = runCatching {
            val sealed = cipher.seal(plain)
            atomicWriteText(vaultFile, sealed)
        }.getOrDefault(false)
        plain.fill(0)
        if (!ok) return false
        storedEntries = sortedEntries.toMutableList()
        revision = nextRevision
        lastUpdatedAtMs = ts
        tagSet = storedEntries.map { it.matchTag }.filter { it.isNotEmpty() }.toSet()
        publishStateLocked()
        return true
    }

    private fun atomicWriteText(target: File, content: String): Boolean {
        val parent = target.parentFile ?: return false
        if (!parent.exists() && !parent.mkdirs()) return false
        val tmp = File(parent, "${target.name}.tmp")
        FileOutputStream(tmp).use { fos ->
            fos.write(content.toByteArray(Charsets.UTF_8))
            fos.fd.sync()
        }
        if (tmp.renameTo(target)) return true
        // Windows/部分文件系统 renameTo 不可覆盖已存在文件
        if (target.exists() && !target.delete()) {
            tmp.delete()
            return false
        }
        val moved = tmp.renameTo(target)
        if (!moved) tmp.delete()
        return moved
    }

    private fun publishStateLocked() {
        _entriesMeta.value = storedEntries.map { toMeta(it) }
        _revisionFlow.value = revision
        _corruptedFlow.value = corrupted
        _hasPendingBackup.value = pendingBackupFile.exists()
    }

    private fun sortEntries(entries: List<StoredEntry>): List<StoredEntry> =
        entries.sortedWith(
            compareBy<StoredEntry> { it.hidden }
                .thenByDescending { it.pinned }
                .thenByDescending { it.updatedAtMs },
        )

    private fun toMeta(entry: StoredEntry) = VaultEntryMeta(
        id = entry.id,
        description = entry.description,
        createdAtMs = entry.createdAtMs,
        updatedAtMs = entry.updatedAtMs,
        pinned = entry.pinned,
        hidden = entry.hidden,
        category = entry.category,
    )
}
