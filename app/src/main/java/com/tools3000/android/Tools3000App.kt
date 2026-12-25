package com.tools3000.android

import android.app.Application
import com.tools3000.android.data.AppRepository
import com.tools3000.android.data.db.ToolsDatabase
import com.tools3000.android.data.prefs.SettingsDataStore

class Tools3000App : Application() {
    lateinit var repository: AppRepository
        private set

    override fun onCreate() {
        super.onCreate()
        val db = ToolsDatabase.getInstance(this)
        val settingsStore = SettingsDataStore(this)
        repository = AppRepository(this, db, settingsStore)
    }
}
