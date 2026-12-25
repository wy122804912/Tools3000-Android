package com.tools3000.android.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageCleanupPolicyTest {
    @Test
    fun canDeleteLocalFileOnlyForReceivedItemsWithUri() {
        assertTrue(StorageCleanupPolicy.canDeleteLocalFileForTransfer("receive", "content://media/external/images/media/42"))
        assertTrue(StorageCleanupPolicy.canDeleteLocalFileForTransfer("receive", "file:///storage/emulated/0/a.png"))
        assertFalse(StorageCleanupPolicy.canDeleteLocalFileForTransfer("receive", ""))
        assertFalse(StorageCleanupPolicy.canDeleteLocalFileForTransfer("receive", "   "))
        assertFalse(StorageCleanupPolicy.canDeleteLocalFileForTransfer("send", "content://media/external/images/media/42"))
    }

    @Test
    fun isOlderThanDaysChecksExactThresholdAndInvalidInputs() {
        val dayMs = 86_400_000L
        val now = 100L * dayMs
        assertTrue(StorageCleanupPolicy.isOlderThanDays(now - 7L * dayMs, now, 7))
        assertTrue(StorageCleanupPolicy.isOlderThanDays(now - 8L * dayMs, now, 7))
        assertFalse(StorageCleanupPolicy.isOlderThanDays(now - 7L * dayMs + 1L, now, 7))
        assertFalse(StorageCleanupPolicy.isOlderThanDays(0L, now, 7))
        assertFalse(StorageCleanupPolicy.isOlderThanDays(now - 10L * dayMs, now, 0))
    }

    @Test
    fun isTools3000RelativePathMatchesOnlyOwnedBuckets() {
        assertTrue(StorageCleanupPolicy.isTools3000RelativePath("Pictures/Tools3000/"))
        assertTrue(StorageCleanupPolicy.isTools3000RelativePath("Download/Tools3000"))
        assertTrue(StorageCleanupPolicy.isTools3000RelativePath("pictures/tools3000/sub/"))
        assertTrue(StorageCleanupPolicy.isTools3000RelativePath("Download\\Tools3000\\"))
        assertFalse(StorageCleanupPolicy.isTools3000RelativePath("Pictures/Camera/"))
        assertFalse(StorageCleanupPolicy.isTools3000RelativePath("Download/"))
        assertFalse(StorageCleanupPolicy.isTools3000RelativePath("Pictures/Tools3000Extra/"))
        assertFalse(StorageCleanupPolicy.isTools3000RelativePath(null))
        assertFalse(StorageCleanupPolicy.isTools3000RelativePath(""))
    }
}
