package com.tuzhistudio.vox

import android.app.Application
import com.tuzhistudio.vox.agent.VoxPilotAgentController
import com.tuzhistudio.vox.ai.MultiProviderAiClient
import com.tuzhistudio.vox.data.local.SettingsDataStore
import com.tuzhistudio.vox.data.local.VoxPilotDatabase
import com.tuzhistudio.vox.data.repository.VoxPilotRepository
import com.tuzhistudio.vox.device.DeviceActionExecutor
import com.tuzhistudio.vox.device.InstalledAppsManager
import com.tuzhistudio.vox.web.WebTools

class VoxPilotApplication : Application() {

    val database: VoxPilotDatabase by lazy { VoxPilotDatabase.getInstance(this) }
    val settingsDataStore: SettingsDataStore by lazy { SettingsDataStore(this) }

    val repository: VoxPilotRepository by lazy {
        VoxPilotRepository(
            providerDao = database.aiProviderDao(),
            disabledAppDao = database.disabledAppDao(),
            commandLogDao = database.commandLogDao(),
            settingsDataStore = settingsDataStore
        )
    }

    val installedAppsManager: InstalledAppsManager by lazy { InstalledAppsManager(this) }
    val aiClient: MultiProviderAiClient by lazy { MultiProviderAiClient() }
    val deviceActionExecutor: DeviceActionExecutor by lazy { DeviceActionExecutor(this) }
    val webTools: WebTools by lazy { WebTools() }

    val agentController: VoxPilotAgentController by lazy {
        VoxPilotAgentController(
            appContext = this,
            repository = repository,
            aiClient = aiClient,
            executor = deviceActionExecutor,
            appsManager = installedAppsManager,
            webTools = webTools
        )
    }
}
