package com.tools3000.android.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.tools3000.android.data.db.ClipboardEntity
import com.tools3000.android.data.db.OutboxEntity
import com.tools3000.android.data.db.PairedDeviceEntity
import com.tools3000.android.data.db.ToolsDatabase
import com.tools3000.android.data.db.TransferEntity
import com.tools3000.android.data.prefs.SettingsDataStore
import com.tools3000.android.data.prefs.UserSettings
import com.tools3000.android.sync.DeltaClipInput
import com.tools3000.android.sync.mergeDeltaClipboardEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.security.MessageDigest
import java.util.Locale

class AppRepository(
    private val context: Context,
    private val db: ToolsDatabase,
    val settingsStore: SettingsDataStore,
) {
    val settings: Flow<UserSettings> = settingsStore.settings
    val clipboardItems: Flow<List<ClipboardEntity>> = db.clipboardDao().observeAll()
    val outboxItems: Flow<List<OutboxEntity>> = db.outboxDao().observeAll()
    val outboxCount: Flow<Int> = db.outboxDao().observeCount()
    val transfers: Flow<List<TransferEntity>> = db.transferDao().observeAll()
    val pairedDevices: Flow<List<PairedDeviceEntity>> = db.pairedDeviceDao().observeAll()

    suspend fun saveClipboardText(
        rawText: String,
        sourceDevice: String = "本机",
        enqueueSend: Boolean = false,
    ): ClipboardEntity? {
        val text = rawText.trimEnd()
        if (text.isBlank()) return null
        val now = System.currentTimeMillis()
        val hash = HashUtils.sha256Hex(text)
        val kind = if (HashUtils.isHexColor(text)) "color" else "text"
        val existing = db.clipboardDao().findByHash(hash)
        val entity = if (existing != null) {
            existing.copy(
                text = text,
                kind = kind,
                deleted = false,
                sourceDevice = sourceDevice,
                updatedAtMs = now,
            )
        } else {
            ClipboardEntity(
                kind = kind,
                text = text,
                contentHash = hash,
                sourceDevice = sourceDevice,
                updatedAtMs = now,
            )
        }
        val id = db.clipboardDao().upsert(entity)
        val saved = entity.copy(id = if (existing != null) existing.id else id)
        if (enqueueSend) {
            enqueueClipboard(saved)
        }
        return saved
    }

    suspend fun mergeRemoteDeltaClipboard(
        rawText: String,
        sourceDevice: String,
        remoteUpdatedAtMs: Long,
        remotePinned: Boolean = false,
        remoteNote: String = "",
    ): Boolean {
        val text = rawText.trimEnd()
        if (text.isBlank()) return false
        val hash = HashUtils.sha256Hex(text)
        val kind = if (HashUtils.isHexColor(text)) "color" else "text"
        val existing = db.clipboardDao().findByHash(hash)
        val merged = mergeDeltaClipboardEntity(
            existing = existing,
            input = DeltaClipInput(
                text = text,
                sourceDevice = sourceDevice,
                updatedAtMs = remoteUpdatedAtMs,
                pinned = remotePinned,
                note = remoteNote.trim(),
            ),
            contentHash = hash,
            kind = kind,
        ) ?: return false
        db.clipboardDao().upsert(merged)
        return true
    }

    suspend fun enqueueClipboard(item: ClipboardEntity) {
        val payload = buildJsonObject {
            put("id", item.id)
            put("kind", item.kind)
            put("text", item.text)
            put("contentHash", item.contentHash)
            put("pinned", item.pinned)
            put("note", item.note)
            put("deleted", item.deleted)
        }
        db.outboxDao().insert(
            OutboxEntity(
                type = "clipboard.upsert",
                payloadJson = Json.encodeToString(payload),
                contentHash = item.contentHash,
                createdAtMs = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun togglePin(item: ClipboardEntity) {
        db.clipboardDao().setPinned(item.id, !item.pinned, System.currentTimeMillis())
    }

    suspend fun updateNote(item: ClipboardEntity, note: String) {
        db.clipboardDao().setNote(item.id, note.trim(), System.currentTimeMillis())
    }

    suspend fun deleteClipboard(item: ClipboardEntity) {
        db.clipboardDao().softDelete(item.id, System.currentTimeMillis())
    }

    suspend fun clearUnpinnedClipboard() {
        db.clipboardDao().clearUnpinned()
    }

    suspend fun clearOutbox() {
        db.outboxDao().clearAll()
    }

    suspend fun getOutboxSnapshot(): List<OutboxEntity> = db.outboxDao().getAllSnapshot()

    suspend fun deleteOutboxById(id: Long) = db.outboxDao().deleteById(id)

    suspend fun getPairedDevicesSnapshot(): List<PairedDeviceEntity> = db.pairedDeviceDao().getAllSnapshot()

    suspend fun updateDeviceLanEndpoint(deviceId: String, lanHost: String, port: Int) {
        db.pairedDeviceDao().updateLanEndpoint(deviceId, lanHost, port, System.currentTimeMillis())
    }

    suspend fun updateDeviceVpnHost(deviceId: String, vpnHost: String) {
        db.pairedDeviceDao().updateVpnHost(deviceId, vpnHost.trim())
    }

    suspend fun updateDeviceEndpoints(deviceId: String, lanHost: String, vpnHost: String, port: Int) {
        db.pairedDeviceDao().updateEndpoints(
            deviceId = deviceId,
            lanHost = lanHost.trim(),
            vpnHost = vpnHost.trim(),
            port = port.coerceIn(1024, 65535),
        )
    }

    suspend fun queueOutgoingUri(uri: Uri): TransferEntity = withContext(Dispatchers.IO) {
        val cr = context.contentResolver
        var fileName = "file_${System.currentTimeMillis()}"
        var sizeBytes = 0L
        val mimeType = cr.getType(uri) ?: "application/octet-stream"

        cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        fileName = cursor.getString(nameIdx)
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        sizeBytes = cursor.getLong(sizeIdx)
                    }
                }
            }

        val sha256 = try {
            val md = MessageDigest.getInstance("SHA-256")
            var total = 0L
            cr.openInputStream(uri)?.use { stream ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = stream.read(buf)
                    if (n <= 0) break
                    md.update(buf, 0, n)
                    total += n
                }
            }
            if (sizeBytes <= 0L) sizeBytes = total
            md.digest().joinToString("") { String.format(Locale.US, "%02x", it) }
        } catch (_: Exception) {
            ""
        }

        val now = System.currentTimeMillis()
        val entity = TransferEntity(
            direction = "send",
            fileName = fileName,
            mimeType = mimeType,
            sizeBytes = sizeBytes,
            sha256 = sha256,
            localUri = uri.toString(),
            status = "queued",
            createdAtMs = now,
        )
        val id = db.transferDao().insert(entity)
        entity.copy(id = id)
    }

    suspend fun insertIncomingTransfer(
        fileName: String,
        mimeType: String,
        sizeBytes: Long,
        sha256: String,
        status: String = "downloading",
    ): Long = db.transferDao().insert(
        TransferEntity(
            direction = "receive",
            fileName = fileName,
            mimeType = mimeType,
            sizeBytes = sizeBytes,
            sha256 = sha256,
            localUri = "",
            status = status,
            createdAtMs = System.currentTimeMillis(),
        ),
    )

    suspend fun getPendingUploads(): List<TransferEntity> = db.transferDao().getPendingUploads()

    suspend fun updateTransferStatus(id: Long, status: String) = db.transferDao().updateStatus(id, status)

    suspend fun updateTransferDownloaded(id: Long, localUri: String, sha256: String, status: String) =
        db.transferDao().updateDownloaded(id, localUri, sha256, status)

    suspend fun deleteTransfer(id: Long) {
        db.transferDao().deleteById(id)
    }

    suspend fun deleteTransfer(item: TransferEntity, deleteLocalFile: Boolean): Boolean {
        val deletedFile = if (deleteLocalFile && StorageCleanupPolicy.canDeleteLocalFileForTransfer(item.direction, item.localUri)) {
            StorageManager.deleteSingleLocalUri(context, item.localUri)
        } else {
            false
        }
        db.transferDao().deleteById(item.id)
        return deletedFile
    }

    suspend fun scanStorage(): StorageSummary = StorageManager.scan(context)

    suspend fun clearReceivedFiles(olderThanDays: Int? = null): CleanupResult {
        val result = StorageManager.clearReceivedFiles(context, olderThanDays)
        if (olderThanDays == null) {
            db.transferDao().deleteAllReceived()
        } else {
            val cutoffMs = System.currentTimeMillis() - olderThanDays.toLong() * 86_400_000L
            db.transferDao().deleteReceivedBefore(cutoffMs)
        }
        return result
    }

    suspend fun clearAppCaches(): CleanupResult = StorageManager.clearAppCaches(context)

    suspend fun clearTransfers() {
        db.transferDao().clearAll()
    }

    suspend fun upsertDevice(device: PairedDeviceEntity) {
        db.pairedDeviceDao().upsert(device)
    }

    suspend fun removeDevice(deviceId: String) {
        db.pairedDeviceDao().deleteById(deviceId)
    }
}
