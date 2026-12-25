package com.tools3000.android.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ClipboardEntity::class,
        OutboxEntity::class,
        TransferEntity::class,
        PairedDeviceEntity::class,
    ],
    version = 2,
    exportSchema = false,
)
abstract class ToolsDatabase : RoomDatabase() {
    abstract fun clipboardDao(): ClipboardDao
    abstract fun outboxDao(): OutboxDao
    abstract fun transferDao(): TransferDao
    abstract fun pairedDeviceDao(): PairedDeviceDao

    companion object {
        @Volatile
        private var instance: ToolsDatabase? = null

        fun getInstance(context: Context): ToolsDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    ToolsDatabase::class.java,
                    "tools3000.db",
                ).fallbackToDestructiveMigration().build().also { instance = it }
            }
    }
}
