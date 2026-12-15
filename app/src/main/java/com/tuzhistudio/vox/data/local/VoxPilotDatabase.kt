package com.tuzhistudio.vox.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        AiProviderEntity::class,
        DisabledAppEntity::class,
        CommandLogEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class VoxPilotDatabase : RoomDatabase() {
    abstract fun aiProviderDao(): AiProviderDao
    abstract fun disabledAppDao(): DisabledAppDao
    abstract fun commandLogDao(): CommandLogDao

    companion object {
        @Volatile
        private var INSTANCE: VoxPilotDatabase? = null

        fun getInstance(context: Context): VoxPilotDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    VoxPilotDatabase::class.java,
                    "voxpilot.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
