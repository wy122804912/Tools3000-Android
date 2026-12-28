package com.tools3000.android.feature.vault

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.io.ByteArrayOutputStream
import java.util.UUID

internal data class PortableBackupStatus(
    val enabled: Boolean,
    val lastBackup: Long,
    val error: String? = null,
)

internal enum class PortableAction { SETUP, EXPORT, RESTORE, SAVE, DISABLE }

/** Process-wide: the last successfully written revision also acts as a durable retry marker. */
internal class PortableVaultBackup(context: Context, private val store: PasswordVaultStore) {
    private val resolver = context.contentResolver
    private val prefs = context.getSharedPreferences("vault-portable-v1", Context.MODE_PRIVATE)
    private val lock = Mutex()
    private val state = MutableStateFlow(status())
    val statusFlow = state.asStateFlow()

    private fun status(error: String? = null) = PortableBackupStatus(
        enabled = prefs.contains("tree"),
        lastBackup = prefs.getLong("time", 0L),
        error = error,
    )

    init {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            store.revisionFlow.collect {
                lock.withLock {
                    if (prefs.contains("tree") && store.currentRevision() != prefs.getLong("revision", -1L)) {
                        runCatching { save() }
                            .onFailure { state.value = status("自动备份失败，请检查文件夹权限或重新设置") }
                    }
                }
            }
        }
    }

    suspend fun run(action: PortableAction, uri: Uri?, password: CharArray): String = try {
        withContext(Dispatchers.IO) {
            lock.withLock {
                when (action) {
                    PortableAction.DISABLE -> {
                        val source = prefs.getString("source", null)
                        check(prefs.edit().clear().putString("source", source).commit())
                        state.value = status()
                        "已关闭自动备份，原备份文件仍保留"
                    }
                    PortableAction.SETUP -> {
                        val tree = requireNotNull(uri)
                        resolver.takePersistableUriPermission(
                            tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                        )
                        withNewKey(password) { salt, key ->
                            val material = salt + key
                            val sealed = try {
                                KeystoreVaultSealCipher.seal(material)
                            } finally {
                                material.fill(0)
                            }
                            saveToTree(tree, salt, key, sealed)
                        }
                        "已开启自动备份并写入首份备份"
                    }
                    PortableAction.EXPORT -> {
                        withNewKey(password) { salt, key ->
                            write(requireNotNull(uri), snapshot(salt, key).first)
                        }
                        "已导出加密文件"
                    }
                    PortableAction.RESTORE -> {
                        val plain = PortableVaultFormat.decrypt(read(requireNotNull(uri)), password)
                        val result = try {
                            val text = plain.decodeToString(throwOnInvalidSequence = true)
                            val doc = Json.parseToJsonElement(text).jsonObject
                            require("entries" in doc && "version" in doc)
                            store.importBackupPlainJson(text, VaultRestoreMode.ADD_ONLY).getOrThrow()
                        } finally {
                            plain.fill(0)
                        }
                        "已新增 ${result.addedCount} 条，共 ${result.totalCount} 条。已有记录未覆盖"
                    }
                    PortableAction.SAVE -> {
                        save()
                        "已写入加密备份"
                    }
                }
            }
        }
    } finally {
        password.fill('\u0000')
    }

    private fun withNewKey(password: CharArray, block: (ByteArray, ByteArray) -> Unit) {
        require(Character.codePointCount(password, 0, password.size) >= 12 && password.any { !it.isWhitespace() })
        val salt = PortableVaultFormat.newSalt()
        val key = PortableVaultFormat.derive(password, salt)
        try {
            block(salt, key)
        } finally {
            key.fill(0)
        }
    }

    private fun save() {
        val tree = Uri.parse(requireNotNull(prefs.getString("tree", null)))
        val sealed = requireNotNull(prefs.getString("sealed", null))
        val material = checkNotNull(KeystoreVaultSealCipher.unseal(sealed))
        try {
            require(material.size == 48)
            val key = material.copyOfRange(16, 48)
            try {
                saveToTree(tree, material.copyOfRange(0, 16), key, sealed)
            } finally {
                key.fill(0)
            }
        } finally {
            material.fill(0)
        }
    }

    private fun snapshot(salt: ByteArray, key: ByteArray): Pair<ByteArray, Long> {
        val (text, revision) = checkNotNull(store.exportBackupPlainJson("Android"))
        val data = text.toByteArray()
        return try {
            PortableVaultFormat.encrypt(data, salt, key) to revision
        } finally {
            data.fill(0)
        }
    }

    private fun saveToTree(tree: Uri, salt: ByteArray, key: ByteArray, sealed: String) {
        val (encrypted, revision) = snapshot(salt, key)
        val source = prefs.getString("source", null) ?: UUID.randomUUID().toString().replace("-", "")
        val parent = DocumentsContract.getTreeDocumentId(tree)
        val root = DocumentsContract.buildDocumentUriUsingTree(tree, parent)
        val files = mutableMapOf<String, String>()
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent)
        checkNotNull(resolver.query(
            children, arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE),
            null, null, null,
        )).use { cursor ->
            while (cursor.moveToNext()) {
                if (cursor.getString(2) != Document.MIME_TYPE_DIR) {
                    files[cursor.getString(0)] = cursor.getString(1) ?: continue
                }
            }
        }
        val time = maxOf(System.currentTimeMillis(), prefs.getLong("time", 0L) + 1L)
        val name = "t3kvault-$source-$time.t3kvault"
        require(name !in files.values)
        val uri = checkNotNull(DocumentsContract.createDocument(resolver, root, "application/octet-stream", name))
        val id = DocumentsContract.getDocumentId(uri)
        require(id !in files)
        try {
            write(uri, encrypted)
            check(read(uri).contentEquals(encrypted))
            check(checkNotNull(resolver.query(uri, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)).use {
                it.moveToFirst() && it.getString(0) == name
            })
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(resolver, uri) }
            throw e
        }
        check(prefs.edit().putString("source", source).putString("tree", tree.toString())
            .putString("sealed", sealed).putLong("revision", revision).putLong("time", time).commit())
        val purgeFailed = expiredPortableFiles(files, source).map {
            runCatching {
                DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, it))
            }.getOrDefault(false)
        }.contains(false)
        state.value = status(if (purgeFailed) "已备份，部分旧版本未能清理" else null)
    }

    private fun write(uri: Uri, bytes: ByteArray) {
        require(uri.scheme == "content")
        checkNotNull(resolver.openOutputStream(uri, "w")).use { it.write(bytes) }
    }

    private fun read(uri: Uri): ByteArray {
        require(uri.scheme == "content")
        return checkNotNull(resolver.openInputStream(uri)).use { input ->
            val bytes = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                require(n > 0 && bytes.size() + n <= PortableVaultFormat.MAX_FILE)
                bytes.write(buffer, 0, n)
            }
            bytes.toByteArray()
        }
    }
}

// Called only after the new file was written and read back. Retain 29 previous versions.
internal fun expiredPortableFiles(previous: Map<String, String>, source: String): List<String> {
    require(source.matches(Regex("[0-9a-f]{32}")))
    val pattern = Regex("t3kvault-$source-[0-9]{13}[.]t3kvault")
    return previous.filterValues { pattern.matches(it) }.entries.sortedByDescending { it.value }.drop(29).map { it.key }
}
