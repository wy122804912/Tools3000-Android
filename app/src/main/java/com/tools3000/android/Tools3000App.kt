package com.tools3000.android

import android.app.Application
import com.tools3000.android.data.AppRepository
import com.tools3000.android.data.db.ToolsDatabase
import com.tools3000.android.data.prefs.SettingsDataStore
import com.tools3000.android.feature.update.AppUpdater
import com.tools3000.android.sync.SyncEngine

class Tools3000App : Application() {
    lateinit var repository: AppRepository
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
        syncEngine = SyncEngine(this, repository)
        appUpdater = AppUpdater(this)
    }
}
