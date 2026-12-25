package com.tools3000.android.sync

import com.tools3000.android.data.db.PairedDeviceEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TargetDeviceSelectionTest {
    private fun device(id: String, name: String, secret: String = "enc-secret") = PairedDeviceEntity(
        deviceId = id,
        name = name,
        lanHost = "192.168.3.10",
        protectedSecret = secret,
    )

    @Test
    fun selectTargetDevice_emptyListReturnsNull() {
        assertNull(selectTargetDevice(emptyList(), "pc-1"))
    }

    @Test
    fun selectTargetDevice_filtersUnpairedPlaceholders() {
        val list = listOf(
            device("pc-empty", "Placeholder", secret = ""),
            device("pc-real", "WorkPC", secret = "secret-real"),
        )
        assertEquals("pc-real", selectTargetDevice(list, "pc-empty")?.deviceId)
    }

    @Test
    fun selectTargetDevice_prefersActiveDeviceId() {
        val list = listOf(
            device("pc-1", "Office"),
            device("pc-2", "Home"),
        )
        assertEquals("pc-2", selectTargetDevice(list, "pc-2")?.deviceId)
    }

    @Test
    fun selectTargetDevice_fallsBackToFirstValidWhenActiveMissing() {
        val list = listOf(
            device("pc-1", "Office"),
            device("pc-2", "Home"),
        )
        assertEquals("pc-1", selectTargetDevice(list, "pc-removed")?.deviceId)
        assertEquals("pc-1", selectTargetDevice(list, "")?.deviceId)
    }
}
