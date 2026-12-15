package com.example

import android.app.Application
import com.example.agent.VoxPilotAgentController
import com.example.ai.MultiProviderAiClient
import com.example.data.local.SettingsDataStore
import com.example.data.local.VoxPilotDatabase
import com.example.data.repository.VoxPilotRepository
import com.example.device.DeviceActionExecutor
import com.example.device.InstalledAppsManager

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

    val agentController: VoxPilotAgentController by lazy {
        VoxPilotAgentController(
            appContext = this,
            repository = repository,
            aiClient = aiClient,
            executor = deviceActionExecutor,
            appsManager = installedAppsManager
        )
    }
}
