package com.tools3000.android

import android.app.Application
import com.tools3000.android.data.AppRepository
import com.tools3000.android.data.db.ToolsDatabase
import com.tools3000.android.data.prefs.SettingsDataStore
import com.tools3000.android.feature.update.AppUpdater
import com.tools3000.android.feature.vault.MobilePasswordAccess
import com.tools3000.android.feature.vault.PasswordVaultStore
import com.tools3000.android.feature.vault.PortableVaultBackup
import com.tools3000.android.sync.SyncEngine
import java.io.File

class Tools3000App : Application() {
    lateinit var repository: AppRepository
        private set
    lateinit var vaultStore: PasswordVaultStore
        private set
    internal lateinit var portableBackup: PortableVaultBackup
        private set
    lateinit var vaultAccess: MobilePasswordAccess
        private set
    lateinit var syncEngine: SyncEngine
        private set
    lateinit var appUpdater: AppUpdater
        private set

    override fun onCreate() {
        super.onCreate()
        val db = ToolsDatabase.getInstance(this)
        val settingsStore = SettingsDataStore(this)
        repository = AppRepository(this, db, settingsStore)
        vaultStore = PasswordVaultStore(File(filesDir, "vault")).also { it.loadIndex() }
        portableBackup = PortableVaultBackup(this, vaultStore)
        vaultAccess = MobilePasswordAccess()
        syncEngine = SyncEngine(this, repository, vaultStore)
        appUpdater = AppUpdater(this)
    }
}
