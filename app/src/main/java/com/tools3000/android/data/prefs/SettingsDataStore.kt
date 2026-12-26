package com.tools3000.android.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.tools3000.android.theme.AccentPreset
import com.tools3000.android.theme.SurfaceMaterial
import com.tools3000.android.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.toolsDataStore by preferencesDataStore(name = "tools3000_settings")

data class UserSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val material: SurfaceMaterial = SurfaceMaterial.SOLID,
    val accentPreset: AccentPreset = AccentPreset.BLUE,
    val lanSyncEnabled: Boolean = true,
    val defaultPort: Int = 18300,
    val autoQueueOnSend: Boolean = true,
    val notifyOnReceive: Boolean = true,
    val mobileDeviceId: String = "",
    val activeDeviceId: String = "",
    val vaultAutoBackupToPc: Boolean = false,
    val vaultLeaseOneHourEnabled: Boolean = true,
    val vaultLastBackupAtMs: Long = 0L,
    val vaultLastBackupRevision: Long = 0L,
    val vaultLastBackupDeviceName: String = "",
)

class SettingsDataStore(private val context: Context) {
    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val MATERIAL = stringPreferencesKey("material")
        val ACCENT = stringPreferencesKey("accent")
        val LAN_SYNC_ENABLED = booleanPreferencesKey("lan_sync_enabled")
        val DEFAULT_PORT = intPreferencesKey("default_port")
        val AUTO_QUEUE = booleanPreferencesKey("auto_queue_on_send")
        val NOTIFY_ON_RECEIVE = booleanPreferencesKey("notify_on_receive")
        val MOBILE_DEVICE_ID = stringPreferencesKey("mobile_device_id")
        val ACTIVE_DEVICE_ID = stringPreferencesKey("active_device_id")
        val VAULT_AUTO_BACKUP_TO_PC = booleanPreferencesKey("vault_auto_backup_to_pc")
        val VAULT_LEASE_ONE_HOUR = booleanPreferencesKey("vault_lease_one_hour_enabled")
        val VAULT_LAST_BACKUP_AT_MS = longPreferencesKey("vault_last_backup_at_ms")
        val VAULT_LAST_BACKUP_REVISION = longPreferencesKey("vault_last_backup_revision")
        val VAULT_LAST_BACKUP_DEVICE_NAME = stringPreferencesKey("vault_last_backup_device_name")
    }

    val settings: Flow<UserSettings> = context.toolsDataStore.data.map { prefs ->
        UserSettings(
            themeMode = ThemeMode.fromId(prefs[Keys.THEME_MODE]),
            material = SurfaceMaterial.fromId(prefs[Keys.MATERIAL]),
            accentPreset = AccentPreset.fromId(prefs[Keys.ACCENT]),
            lanSyncEnabled = prefs[Keys.LAN_SYNC_ENABLED] ?: true,
            defaultPort = prefs[Keys.DEFAULT_PORT] ?: 18300,
            autoQueueOnSend = prefs[Keys.AUTO_QUEUE] ?: true,
            notifyOnReceive = prefs[Keys.NOTIFY_ON_RECEIVE] ?: true,
            mobileDeviceId = prefs[Keys.MOBILE_DEVICE_ID].orEmpty(),
            activeDeviceId = prefs[Keys.ACTIVE_DEVICE_ID].orEmpty(),
            vaultAutoBackupToPc = prefs[Keys.VAULT_AUTO_BACKUP_TO_PC] ?: false,
            vaultLeaseOneHourEnabled = prefs[Keys.VAULT_LEASE_ONE_HOUR] ?: true,
            vaultLastBackupAtMs = prefs[Keys.VAULT_LAST_BACKUP_AT_MS] ?: 0L,
            vaultLastBackupRevision = prefs[Keys.VAULT_LAST_BACKUP_REVISION] ?: 0L,
            vaultLastBackupDeviceName = prefs[Keys.VAULT_LAST_BACKUP_DEVICE_NAME].orEmpty(),
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.toolsDataStore.edit { it[Keys.THEME_MODE] = mode.id }
    }

    suspend fun setMaterial(material: SurfaceMaterial) {
        context.toolsDataStore.edit { it[Keys.MATERIAL] = material.id }
    }

    suspend fun setAccent(accent: AccentPreset) {
        context.toolsDataStore.edit { it[Keys.ACCENT] = accent.id }
    }

    suspend fun setLanSyncEnabled(enabled: Boolean) {
        context.toolsDataStore.edit { it[Keys.LAN_SYNC_ENABLED] = enabled }
    }

    suspend fun setDefaultPort(port: Int) {
        context.toolsDataStore.edit { it[Keys.DEFAULT_PORT] = port.coerceIn(1024, 65535) }
    }

    suspend fun setNotifyOnReceive(enabled: Boolean) {
        context.toolsDataStore.edit { it[Keys.NOTIFY_ON_RECEIVE] = enabled }
    }

    suspend fun setActiveDeviceId(deviceId: String) {
        context.toolsDataStore.edit { it[Keys.ACTIVE_DEVICE_ID] = deviceId.trim() }
    }

    suspend fun setVaultAutoBackupToPc(enabled: Boolean) {
        context.toolsDataStore.edit { it[Keys.VAULT_AUTO_BACKUP_TO_PC] = enabled }
    }

    suspend fun setVaultLeaseOneHourEnabled(enabled: Boolean) {
        context.toolsDataStore.edit { it[Keys.VAULT_LEASE_ONE_HOUR] = enabled }
    }

    suspend fun setVaultLastBackupMeta(atMs: Long, revision: Long, deviceName: String) {
        context.toolsDataStore.edit {
            it[Keys.VAULT_LAST_BACKUP_AT_MS] = atMs
            it[Keys.VAULT_LAST_BACKUP_REVISION] = revision
            it[Keys.VAULT_LAST_BACKUP_DEVICE_NAME] = deviceName.trim()
        }
    }

    suspend fun getOrCreateMobileDeviceId(): String {
        var id = ""
        context.toolsDataStore.edit { prefs ->
            val existing = prefs[Keys.MOBILE_DEVICE_ID].orEmpty()
            if (existing.isNotBlank()) {
                id = existing
            } else {
                id = "android-${java.util.UUID.randomUUID().toString().replace("-", "").take(16)}"
                prefs[Keys.MOBILE_DEVICE_ID] = id
            }
        }
        return id
    }
}
