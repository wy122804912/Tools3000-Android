package com.tools3000.android.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ClipboardDao {
    @Query(
        "SELECT * FROM clipboard_items WHERE deleted = 0 ORDER BY pinned DESC, updatedAtMs DESC",
    )
    fun observeAll(): Flow<List<ClipboardEntity>>

    @Query("SELECT * FROM clipboard_items WHERE contentHash = :hash LIMIT 1")
    suspend fun findByHash(hash: String): ClipboardEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: ClipboardEntity): Long

    @Query("UPDATE clipboard_items SET pinned = :pinned, updatedAtMs = :now WHERE id = :id")
    suspend fun setPinned(id: Long, pinned: Boolean, now: Long)

    @Query("UPDATE clipboard_items SET note = :note, updatedAtMs = :now WHERE id = :id")
    suspend fun setNote(id: Long, note: String, now: Long)

    @Query("UPDATE clipboard_items SET deleted = 1, updatedAtMs = :now WHERE id = :id")
    suspend fun softDelete(id: Long, now: Long)

    @Query("DELETE FROM clipboard_items WHERE deleted = 0 AND pinned = 0")
    suspend fun clearUnpinned()
}

@Dao
interface OutboxDao {
    @Query("SELECT * FROM outbox ORDER BY createdAtMs ASC")
    fun observeAll(): Flow<List<OutboxEntity>>

    @Query("SELECT * FROM outbox ORDER BY createdAtMs ASC")
    suspend fun getAllSnapshot(): List<OutboxEntity>

    @Query("SELECT COUNT(*) FROM outbox WHERE type = 'clipboard.upsert'")
    fun observeCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: OutboxEntity): Long

    @Query("DELETE FROM outbox WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM outbox")
    suspend fun clearAll()
}

@Dao
interface TransferDao {
    @Query("SELECT * FROM transfers ORDER BY createdAtMs DESC")
    fun observeAll(): Flow<List<TransferEntity>>

    @Query("SELECT * FROM transfers WHERE direction = 'send' AND status IN ('queued', 'failed') ORDER BY createdAtMs ASC")
    suspend fun getPendingUploads(): List<TransferEntity>

    @Query("UPDATE transfers SET status = :status WHERE id = :id")
    suspend fun updateStatus(id: Long, status: String)

    @Query("UPDATE transfers SET localUri = :localUri, sha256 = :sha256, status = :status WHERE id = :id")
    suspend fun updateDownloaded(id: Long, localUri: String, sha256: String, status: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: TransferEntity): Long

    @Query("DELETE FROM transfers WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM transfers WHERE direction = 'receive' AND createdAtMs <= :cutoffMs")
    suspend fun deleteReceivedBefore(cutoffMs: Long)

    @Query("DELETE FROM transfers WHERE direction = 'receive'")
    suspend fun deleteAllReceived()

    @Query("DELETE FROM transfers")
    suspend fun clearAll()
}

@Dao
interface PairedDeviceDao {
    @Query("SELECT * FROM paired_devices ORDER BY lastSeenMs DESC")
    fun observeAll(): Flow<List<PairedDeviceEntity>>

    @Query("SELECT * FROM paired_devices ORDER BY lastSeenMs DESC")
    suspend fun getAllSnapshot(): List<PairedDeviceEntity>

    @Query("UPDATE paired_devices SET lanHost = :lanHost, port = :port, lastSeenMs = :now WHERE deviceId = :deviceId")
    suspend fun updateLanEndpoint(deviceId: String, lanHost: String, port: Int, now: Long)

    @Query("UPDATE paired_devices SET vpnHost = :vpnHost WHERE deviceId = :deviceId")
    suspend fun updateVpnHost(deviceId: String, vpnHost: String)

    @Query("UPDATE paired_devices SET lanHost = :lanHost, vpnHost = :vpnHost, port = :port WHERE deviceId = :deviceId")
    suspend fun updateEndpoints(deviceId: String, lanHost: String, vpnHost: String, port: Int)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(device: PairedDeviceEntity)

    @Query("DELETE FROM paired_devices WHERE deviceId = :deviceId")
    suspend fun deleteById(deviceId: String)
}
