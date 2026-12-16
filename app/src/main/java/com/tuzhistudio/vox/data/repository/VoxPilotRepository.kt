package com.tuzhistudio.vox.data.repository

import com.tuzhistudio.vox.data.crypto.KeyVault
import com.tuzhistudio.vox.data.local.AiProviderDao
import com.tuzhistudio.vox.data.local.AiProviderEntity
import com.tuzhistudio.vox.data.local.AssistantPreferences
import com.tuzhistudio.vox.data.local.CommandLogDao
import com.tuzhistudio.vox.data.local.CommandLogEntity
import com.tuzhistudio.vox.data.local.CommandOutcome
import com.tuzhistudio.vox.data.local.DisabledAppDao
import com.tuzhistudio.vox.data.local.DisabledAppEntity
import com.tuzhistudio.vox.data.local.ProviderFormat
import com.tuzhistudio.vox.data.local.SettingsDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

import androidx.compose.runtime.Immutable

@Immutable
data class AiProviderConfig(
    val id: Long,
    val name: String,
    val format: ProviderFormat,
    val baseUrl: String,
    val apiKey: String,
    val maskedApiKey: String,
    val modelId: String,
    val isActive: Boolean
)

class VoxPilotRepository(
    private val providerDao: AiProviderDao,
    private val disabledAppDao: DisabledAppDao,
    private val commandLogDao: CommandLogDao,
    private val settingsDataStore: SettingsDataStore
) {
    val providersFlow: Flow<List<AiProviderConfig>> = providerDao.observeAll().map { list ->
        list.map { it.toDomain() }
    }

    val activeProviderFlow: Flow<AiProviderConfig?> = providerDao.observeActive().map {
        it?.toDomain()
    }

    val disabledPackagesFlow: Flow<Set<String>> = disabledAppDao.observeAll().map { list ->
        list.map { it.packageName }.toSet()
    }

    val commandLogsFlow: Flow<List<CommandLogEntity>> = commandLogDao.observeRecent()

    val preferencesFlow: Flow<AssistantPreferences> = settingsDataStore.preferencesFlow

    suspend fun getActiveProviderSync(): AiProviderConfig? {
        return providerDao.getActiveSync()?.toDomain()
    }

    suspend fun saveProvider(
        id: Long = 0,
        name: String,
        format: ProviderFormat,
        baseUrl: String,
        rawApiKey: String,
        modelId: String,
        makeActive: Boolean
    ): Long {
        val existingCount = providerDao.count()
        val shouldActivate = makeActive || existingCount == 0
        val encrypted = if (rawApiKey.isNotBlank()) KeyVault.encrypt(rawApiKey.trim()) else ""
        val entity = AiProviderEntity(
            id = id,
            name = name.trim(),
            format = format.name,
            baseUrl = baseUrl.trim().trimEnd('/'),
            encryptedApiKey = encrypted,
            modelId = modelId.trim(),
            isActive = shouldActivate
        )
        val savedId = providerDao.insert(entity)
        val resolvedId = if (id > 0) id else savedId
        if (shouldActivate) {
            providerDao.setActive(resolvedId)
        }
        return resolvedId
    }

    suspend fun activateProvider(id: Long) {
        providerDao.setActive(id)
    }

    suspend fun deleteProvider(id: Long) {
        providerDao.deleteById(id)
    }

    suspend fun isPackageDisabled(packageName: String): Boolean {
        return disabledAppDao.isAppDisabledSync(packageName)
    }

    suspend fun getDisabledPackagesSync(): Set<String> {
        return disabledAppDao.getDisabledPackageNamesSync().toSet()
    }

    suspend fun setAppDisabled(packageName: String, appName: String, disabled: Boolean) {
        if (disabled) {
            disabledAppDao.disableApp(DisabledAppEntity(packageName = packageName, appName = appName))
        } else {
            disabledAppDao.enableApp(packageName)
        }
    }

    suspend fun disableMultipleApps(apps: List<Pair<String, String>>) {
        disabledAppDao.disableApps(
            apps.map { (pkg, name) -> DisabledAppEntity(packageName = pkg, appName = name) }
        )
    }

    suspend fun enableAllApps() {
        disabledAppDao.enableAll()
    }

    suspend fun logCommand(
        transcript: String,
        outcome: CommandOutcome,
        summary: String,
        actionsDetail: String,
        providerLabel: String
    ) {
        commandLogDao.insert(
            CommandLogEntity(
                transcript = transcript,
                outcome = outcome.name,
                summary = summary,
                actionsDetail = actionsDetail,
                providerLabel = providerLabel
            )
        )
        if (outcome != CommandOutcome.IGNORED_CONVERSATION && summary.isNotBlank()) {
            settingsDataStore.appendAiMemory(
                "User: ${transcript.take(220)} | Vox: ${summary.take(280)} | ${outcome.name}"
            )
        }
    }

    suspend fun clearLogs() {
        commandLogDao.clearAll()
    }

    suspend fun clearAiMemory() {
        settingsDataStore.clearAiMemory()
    }

    suspend fun updateSmartFilter(enabled: Boolean) = settingsDataStore.setSmartConversationFilter(enabled)
    suspend fun updateRequireWakeWord(enabled: Boolean) = settingsDataStore.setRequireWakeWord(enabled)
    suspend fun updateWakeWord(word: String) = settingsDataStore.setWakeWord(word)
    suspend fun updateConfirmBeforeAction(enabled: Boolean) = settingsDataStore.setConfirmBeforeAction(enabled)
    suspend fun updateSpeakResponses(enabled: Boolean) = settingsDataStore.setSpeakResponses(enabled)
    suspend fun updateContinuousHandsFree(enabled: Boolean) = settingsDataStore.setContinuousHandsFree(enabled)
    suspend fun updateVoiceLocale(locale: String) = settingsDataStore.setVoiceLocale(locale)

    private fun AiProviderEntity.toDomain(): AiProviderConfig {
        val decrypted = KeyVault.decrypt(encryptedApiKey)
        return AiProviderConfig(
            id = id,
            name = name,
            format = ProviderFormat.fromString(format),
            baseUrl = baseUrl,
            apiKey = decrypted,
            maskedApiKey = KeyVault.maskKey(decrypted),
            modelId = modelId,
            isActive = isActive
        )
    }
}
