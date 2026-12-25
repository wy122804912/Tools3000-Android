package com.tools3000.android.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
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
)

class SettingsDataStore(private val context: Context) {
    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val MATERIAL = stringPreferencesKey("material")
        val ACCENT = stringPreferencesKey("accent")
        val LAN_SYNC_ENABLED = booleanPreferencesKey("lan_sync_enabled")
        val DEFAULT_PORT = intPreferencesKey("default_port")
        val AUTO_QUEUE = booleanPreferencesKey("auto_queue_on_send")
    }

    val settings: Flow<UserSettings> = context.toolsDataStore.data.map { prefs ->
        UserSettings(
            themeMode = ThemeMode.fromId(prefs[Keys.THEME_MODE]),
            material = SurfaceMaterial.fromId(prefs[Keys.MATERIAL]),
            accentPreset = AccentPreset.fromId(prefs[Keys.ACCENT]),
            lanSyncEnabled = prefs[Keys.LAN_SYNC_ENABLED] ?: true,
            defaultPort = prefs[Keys.DEFAULT_PORT] ?: 18300,
            autoQueueOnSend = prefs[Keys.AUTO_QUEUE] ?: true,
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
}
