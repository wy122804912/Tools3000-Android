package com.tools3000.android.data

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class StorageSummary(
    val receivedImageCount: Int = 0,
    val receivedImageBytes: Long = 0L,
    val receivedFileCount: Int = 0,
    val receivedFileBytes: Long = 0L,
    val updateCacheBytes: Long = 0L,
    val tempCacheBytes: Long = 0L,
) {
    val receivedTotalCount: Int get() = receivedImageCount + receivedFileCount
    val receivedTotalBytes: Long get() = receivedImageBytes + receivedFileBytes
    val cacheTotalBytes: Long get() = updateCacheBytes + tempCacheBytes
    val totalBytes: Long get() = receivedTotalBytes + cacheTotalBytes
}

data class CleanupResult(
    val deletedCount: Int,
    val freedBytes: Long,
)

internal object StorageCleanupPolicy {
    private const val DAY_MS = 86_400_000L

    fun isOlderThanDays(timestampMs: Long, nowMs: Long, days: Int): Boolean {
        if (days <= 0 || timestampMs <= 0L) return false
        return (nowMs - timestampMs) >= days.toLong() * DAY_MS
    }

    fun canDeleteLocalFileForTransfer(direction: String, localUri: String): Boolean =
        direction == "receive" && localUri.isNotBlank()

    fun isTools3000RelativePath(relativePath: String?): Boolean {
        if (relativePath.isNullOrBlank()) return false
        val norm = relativePath.replace('\\', '/').trim('/').lowercase()
        return norm == "pictures/tools3000" ||
            norm.startsWith("pictures/tools3000/") ||
            norm == "download/tools3000" ||
            norm.startsWith("download/tools3000/")
    }
}

object StorageManager {
    private data class DirStats(val count: Int, val bytes: Long)

    suspend fun scan(context: Context): StorageSummary = withContext(Dispatchers.IO) {
        val images = scanReceivedBucket(
            context = context,
            isImage = true,
        )
        val files = scanReceivedBucket(
            context = context,
            isImage = false,
        )
        val updateBytes = dirSizeBytes(File(context.cacheDir, "updates"))
        val tempBytes = (listTempDownloadFiles(context.cacheDir) + listSharedCopyTempFiles(context.cacheDir))
            .sumOf { it.length().coerceAtLeast(0L) }
        StorageSummary(
            receivedImageCount = images.count,
            receivedImageBytes = images.bytes,
            receivedFileCount = files.count,
            receivedFileBytes = files.bytes,
            updateCacheBytes = updateBytes,
            tempCacheBytes = tempBytes,
        )
    }

    suspend fun deleteSingleLocalUri(context: Context, localUri: String): Boolean = withContext(Dispatchers.IO) {
        val uri = runCatching { Uri.parse(localUri) }.getOrNull() ?: return@withContext false
        when (uri.scheme?.lowercase()) {
            "content" -> runCatching { context.contentResolver.delete(uri, null, null) > 0 }.getOrDefault(false)
            "file" -> runCatching {
                val path = uri.path ?: return@runCatching false
                val file = File(path)
                file.exists() && file.delete()
            }.getOrDefault(false)
            else -> false
        }
    }

    suspend fun clearReceivedFiles(
        context: Context,
        olderThanDays: Int? = null,
    ): CleanupResult = withContext(Dispatchers.IO) {
        val nowMs = System.currentTimeMillis()
        val imgRes = clearReceivedBucket(context, isImage = true, olderThanDays = olderThanDays, nowMs = nowMs)
        val fileRes = clearReceivedBucket(context, isImage = false, olderThanDays = olderThanDays, nowMs = nowMs)
        CleanupResult(
            deletedCount = imgRes.deletedCount + fileRes.deletedCount,
            freedBytes = imgRes.freedBytes + fileRes.freedBytes,
        )
    }

    suspend fun clearAppCaches(context: Context): CleanupResult = withContext(Dispatchers.IO) {
        var deleted = 0
        var freed = 0L

        val updatesDir = File(context.cacheDir, "updates")
        if (updatesDir.exists()) {
            updatesDir.walkBottomUp().forEach { f ->
                if (f.isFile) {
                    val len = f.length().coerceAtLeast(0L)
                    if (runCatching { f.delete() }.getOrDefault(false)) {
                        deleted += 1
                        freed += len
                    }
                }
            }
        }

        (listTempDownloadFiles(context.cacheDir) + listSharedCopyTempFiles(context.cacheDir)).forEach { f ->
            val len = f.length().coerceAtLeast(0L)
            if (runCatching { f.delete() }.getOrDefault(false)) {
                deleted += 1
                freed += len
            }
        }

        CleanupResult(deletedCount = deleted, freedBytes = freed)
    }

    private fun listTempDownloadFiles(cacheDir: File): List<File> =
        cacheDir.listFiles { f ->
            f.isFile && f.name.startsWith("dl_") && f.name.endsWith(".tmp")
        }?.toList().orEmpty()

    private fun listSharedCopyTempFiles(cacheDir: File): List<File> {
        val sharedDir = File(cacheDir, "shared")
        if (!sharedDir.exists()) return emptyList()
        return sharedDir.listFiles { f ->
            f.isFile && f.name.startsWith("clip_copy_")
        }?.toList().orEmpty()
    }

    private fun dirSizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown()
            .filter { it.isFile }
            .sumOf { it.length().coerceAtLeast(0L) }
    }

    private fun legacyBucketDir(context: Context, isImage: Boolean): File {
        val base = context.getExternalFilesDir(
            if (isImage) Environment.DIRECTORY_PICTURES else Environment.DIRECTORY_DOWNLOADS,
        ) ?: context.filesDir
        return File(base, "Tools3000")
    }

    private fun scanReceivedBucket(context: Context, isImage: Boolean): DirStats {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = if (isImage) {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Downloads.EXTERNAL_CONTENT_URI
            }
            val relPrefix = if (isImage) "Pictures/Tools3000%" else "Download/Tools3000%"
            val projection = arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.RELATIVE_PATH,
            )
            var count = 0
            var bytes = 0L
            runCatching {
                context.contentResolver.query(
                    collection,
                    projection,
                    "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
                    arrayOf(relPrefix),
                    null,
                )?.use { cursor ->
                    val sizeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                    val relIdx = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                    while (cursor.moveToNext()) {
                        val rel = if (relIdx >= 0 && !cursor.isNull(relIdx)) cursor.getString(relIdx) else null
                        if (!StorageCleanupPolicy.isTools3000RelativePath(rel)) continue
                        val sz = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx).coerceAtLeast(0L) else 0L
                        count += 1
                        bytes += sz
                    }
                }
            }
            return DirStats(count, bytes)
        }

        val dir = legacyBucketDir(context, isImage)
        if (!dir.exists()) return DirStats(0, 0L)
        var count = 0
        var bytes = 0L
        dir.walkTopDown().filter { it.isFile }.forEach { f ->
            count += 1
            bytes += f.length().coerceAtLeast(0L)
        }
        return DirStats(count, bytes)
    }

    private fun clearReceivedBucket(
        context: Context,
        isImage: Boolean,
        olderThanDays: Int?,
        nowMs: Long,
    ): CleanupResult {
        var deleted = 0
        var freed = 0L

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = if (isImage) {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Downloads.EXTERNAL_CONTENT_URI
            }
            val relPrefix = if (isImage) "Pictures/Tools3000%" else "Download/Tools3000%"
            val projection = arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.DATE_MODIFIED,
                MediaStore.MediaColumns.RELATIVE_PATH,
            )
            val targets = ArrayList<Pair<Uri, Long>>()
            runCatching {
                context.contentResolver.query(
                    collection,
                    projection,
                    "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
                    arrayOf(relPrefix),
                    null,
                )?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                    val sizeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                    val modIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                    val relIdx = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                    while (cursor.moveToNext()) {
                        if (idIdx < 0 || cursor.isNull(idIdx)) continue
                        val rel = if (relIdx >= 0 && !cursor.isNull(relIdx)) cursor.getString(relIdx) else null
                        if (!StorageCleanupPolicy.isTools3000RelativePath(rel)) continue
                        if (olderThanDays != null) {
                            val modSec = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                            if (!StorageCleanupPolicy.isOlderThanDays(modSec * 1000L, nowMs, olderThanDays)) {
                                continue
                            }
                        }
                        val id = cursor.getLong(idIdx)
                        val sz = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx).coerceAtLeast(0L) else 0L
                        targets.add(ContentUris.withAppendedId(collection, id) to sz)
                    }
                }
            }
            for ((uri, sz) in targets) {
                val ok = try {
                    context.contentResolver.delete(uri, null, null) > 0
                } catch (_: SecurityException) {
                    false
                } catch (_: Exception) {
                    false
                }
                if (ok) {
                    deleted += 1
                    freed += sz
                }
            }
            return CleanupResult(deleted, freed)
        }

        val dir = legacyBucketDir(context, isImage)
        if (!dir.exists()) return CleanupResult(0, 0L)
        dir.walkTopDown().filter { it.isFile }.toList().forEach { f ->
            if (olderThanDays != null && !StorageCleanupPolicy.isOlderThanDays(f.lastModified(), nowMs, olderThanDays)) {
                return@forEach
            }
            val len = f.length().coerceAtLeast(0L)
            if (runCatching { f.delete() }.getOrDefault(false)) {
                deleted += 1
                freed += len
            }
        }
        return CleanupResult(deleted, freed)
    }
}
