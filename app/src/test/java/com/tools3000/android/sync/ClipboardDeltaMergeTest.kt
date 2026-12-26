package com.tools3000.android.sync

import com.tools3000.android.data.db.ClipboardEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardDeltaMergeTest {
    private fun baseEntity(
        updatedAtMs: Long = 1_766_754_180_000L,
        pinned: Boolean = false,
        note: String = "",
        deleted: Boolean = false,
    ) = ClipboardEntity(
        id = 10L,
        kind = "text",
        text = "2136067446422601729",
        contentHash = "hash-1",
        pinned = pinned,
        note = note,
        sourceDevice = "METAMECHBOOK",
        updatedAtMs = updatedAtMs,
        deleted = deleted,
    )

    @Test
    fun normalizeRemoteTimestampMs_handlesSecondsMillisAndFallback() {
        val fallback = 1_766_754_300_000L
        assertEquals(fallback, normalizeRemoteTimestampMs(null, fallback))
        assertEquals(fallback, normalizeRemoteTimestampMs(0L, fallback))
        assertEquals(fallback, normalizeRemoteTimestampMs(-5L, fallback))
        assertEquals(1_766_754_180_000L, normalizeRemoteTimestampMs(1_766_754_180L, fallback))
        assertEquals(1_766_754_180_456L, normalizeRemoteTimestampMs(1_766_754_180_456L, fallback))
    }

    @Test
    fun mergeDelta_newItemPreservesRemoteMetadata() {
        val merged = mergeDeltaClipboardEntity(
            existing = null,
            input = DeltaClipInput(
                text = "hello",
                sourceDevice = "METAMECHBOOK",
                updatedAtMs = 1_766_754_180_000L,
                pinned = true,
                note = "memo",
            ),
            contentHash = "hash-new",
            kind = "text",
        )
        assertNotNull(merged)
        assertEquals(1_766_754_180_000L, merged!!.updatedAtMs)
        assertTrue(merged.pinned)
        assertEquals("memo", merged.note)
        assertFalse(merged.deleted)
    }

    @Test
    fun mergeDelta_skipsUnchangedOrOlderRemoteItem() {
        val existing = baseEntity(updatedAtMs = 1_766_754_180_000L)
        assertNull(
            mergeDeltaClipboardEntity(
                existing = existing,
                input = DeltaClipInput("2136067446422601729", "METAMECHBOOK", 1_766_754_180_000L, false, ""),
                contentHash = "hash-1",
                kind = "text",
            ),
        )
        assertNull(
            mergeDeltaClipboardEntity(
                existing = existing,
                input = DeltaClipInput("2136067446422601729", "METAMECHBOOK", 1_766_754_100_000L, false, ""),
                contentHash = "hash-1",
                kind = "text",
            ),
        )
    }

    @Test
    fun mergeDelta_deletedItemDoesNotResurrectForOldOrEqualTimestamp() {
        val deleted = baseEntity(updatedAtMs = 1_766_754_180_000L, deleted = true)
        assertNull(
            mergeDeltaClipboardEntity(
                existing = deleted,
                input = DeltaClipInput("2136067446422601729", "METAMECHBOOK", 1_766_754_180_000L, false, ""),
                contentHash = "hash-1",
                kind = "text",
            ),
        )
        assertNull(
            mergeDeltaClipboardEntity(
                existing = deleted,
                input = DeltaClipInput("2136067446422601729", "METAMECHBOOK", 1_766_754_100_000L, false, ""),
                contentHash = "hash-1",
                kind = "text",
            ),
        )
    }

    @Test
    fun mergeDelta_deletedItemRestoresWhenRemoteIsNewer() {
        val deleted = baseEntity(updatedAtMs = 1_766_754_180_000L, deleted = true)
        val restored = mergeDeltaClipboardEntity(
            existing = deleted,
            input = DeltaClipInput("2136067446422601729", "METAMECHBOOK", 1_766_754_240_000L, false, ""),
            contentHash = "hash-1",
            kind = "text",
        )
        assertNotNull(restored)
        assertFalse(restored!!.deleted)
        assertEquals(1_766_754_240_000L, restored.updatedAtMs)
    }

    @Test
    fun mergeDelta_mergesPinAndNoteWithoutBumpingOlderTimestamp() {
        val existing = baseEntity(updatedAtMs = 1_766_754_200_000L, pinned = false, note = "")
        val merged = mergeDeltaClipboardEntity(
            existing = existing,
            input = DeltaClipInput("2136067446422601729", "METAMECHBOOK", 1_766_754_180_000L, true, "important"),
            contentHash = "hash-1",
            kind = "text",
        )
        assertNotNull(merged)
        assertTrue(merged!!.pinned)
        assertEquals("important", merged.note)
        assertEquals(1_766_754_200_000L, merged.updatedAtMs)
    }
}
