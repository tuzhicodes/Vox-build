package com.tuzhistudio.vox.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface AiProviderDao {
    @Query("SELECT * FROM ai_providers ORDER BY isActive DESC, createdAt DESC")
    fun observeAll(): Flow<List<AiProviderEntity>>

    @Query("SELECT * FROM ai_providers WHERE isActive = 1 LIMIT 1")
    fun observeActive(): Flow<AiProviderEntity?>

    @Query("SELECT * FROM ai_providers WHERE isActive = 1 LIMIT 1")
    suspend fun getActiveSync(): AiProviderEntity?

    @Query("SELECT COUNT(*) FROM ai_providers")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(provider: AiProviderEntity): Long

    @Update
    suspend fun update(provider: AiProviderEntity)

    @Query("DELETE FROM ai_providers WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE ai_providers SET isActive = 0")
    suspend fun clearActive()

    @Query("UPDATE ai_providers SET isActive = 1 WHERE id = :id")
    suspend fun markActive(id: Long)

    @Transaction
    suspend fun setActive(id: Long) {
        clearActive()
        markActive(id)
    }
}

@Dao
interface DisabledAppDao {
    @Query("SELECT * FROM disabled_apps ORDER BY appName ASC")
    fun observeAll(): Flow<List<DisabledAppEntity>>

    @Query("SELECT packageName FROM disabled_apps")
    suspend fun getDisabledPackageNamesSync(): List<String>

    @Query("SELECT EXISTS(SELECT 1 FROM disabled_apps WHERE packageName = :packageName)")
    suspend fun isAppDisabledSync(packageName: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun disableApp(entity: DisabledAppEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun disableApps(entities: List<DisabledAppEntity>)

    @Query("DELETE FROM disabled_apps WHERE packageName = :packageName")
    suspend fun enableApp(packageName: String)

    @Query("DELETE FROM disabled_apps")
    suspend fun enableAll()
}

@Dao
interface CommandLogDao {
    @Query("SELECT * FROM command_logs ORDER BY timestamp DESC LIMIT 150")
    fun observeRecent(): Flow<List<CommandLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: CommandLogEntity)

    @Query("DELETE FROM command_logs")
    suspend fun clearAll()
}
