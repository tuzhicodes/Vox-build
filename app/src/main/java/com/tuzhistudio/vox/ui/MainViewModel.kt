package com.tuzhistudio.vox.ui

import android.app.Application
import android.content.Intent
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tuzhistudio.vox.VoxPilotApplication
import com.tuzhistudio.vox.accessibility.DeviceControlAccessibilityService
import com.tuzhistudio.vox.ai.AiDecision
import com.tuzhistudio.vox.data.local.AssistantPreferences
import com.tuzhistudio.vox.data.local.CommandLogEntity
import com.tuzhistudio.vox.data.local.CommandOutcome
import com.tuzhistudio.vox.data.local.ProviderFormat
import com.tuzhistudio.vox.data.repository.AiProviderConfig
import com.tuzhistudio.vox.device.InstalledAppInfo
import com.tuzhistudio.vox.voice.VoiceUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap

@Immutable
data class LastCommandFeedback(
    val transcript: String,
    val outcome: CommandOutcome,
    val reason: String,
    val spokenReply: String,
    val stepsSummary: List<String>,
    val providerLabel: String
)

data class PendingCommandConfirmation(
    val transcript: String,
    val decision: AiDecision,
    val providerLabel: String
)

sealed class ProviderTestState {
    data object Idle : ProviderTestState()
    data class Testing(val providerId: Long) : ProviderTestState()
    data class Success(val providerId: Long, val message: String) : ProviderTestState()
    data class Error(val providerId: Long, val message: String) : ProviderTestState()
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as VoxPilotApplication
    private val repository = app.repository
    private val aiClient = app.aiClient
    private val agentController = app.agentController
    private val appsManager = app.installedAppsManager

    val providers: StateFlow<List<AiProviderConfig>> = repository.providersFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeProvider: StateFlow<AiProviderConfig?> = repository.activeProviderFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val disabledPackages: StateFlow<Set<String>> = repository.disabledPackagesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val commandLogs: StateFlow<List<CommandLogEntity>> = repository.commandLogsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val preferences: StateFlow<AssistantPreferences> = repository.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AssistantPreferences())

    val isAccessibilityEnabled: StateFlow<Boolean> = DeviceControlAccessibilityService.isConnected
    val installedApps: StateFlow<List<InstalledAppInfo>> = agentController.installedApps
    val isLoadingApps: StateFlow<Boolean> = agentController.isLoadingApps
    val isProcessing: StateFlow<Boolean> = agentController.isProcessing
    val liveStepText: StateFlow<String> = agentController.liveStepText
    val backgroundModeEnabled: StateFlow<Boolean> = agentController.backgroundModeEnabled
    val lastFeedback: StateFlow<LastCommandFeedback?> = agentController.lastFeedback
    val pendingConfirmation: StateFlow<PendingCommandConfirmation?> = agentController.pendingConfirmation
    val voiceState: StateFlow<VoiceUiState> = agentController.voiceState

    private val _providerTestState = MutableStateFlow<ProviderTestState>(ProviderTestState.Idle)
    val providerTestState: StateFlow<ProviderTestState> = _providerTestState.asStateFlow()

    suspend fun loadAppIcon(packageName: String): ImageBitmap? = appsManager.loadAppIcon(packageName)

    fun refreshInstalledApps() = agentController.refreshInstalledApps()
    fun toggleVoiceListening(continuous: Boolean) = agentController.toggleVoiceListening(continuous)
    fun toggleBackgroundVoiceMode() {
        if (backgroundModeEnabled.value) {
            agentController.stopBackgroundVoiceMode()
        } else {
            agentController.startBackgroundVoiceMode()
        }
    }
    fun stopAllActivity() = agentController.stopAllActivity()
    fun submitTranscript(rawText: String, fromVoice: Boolean) =
        agentController.submitTranscript(rawText, fromVoice)

    fun approvePendingConfirmation() = agentController.approvePendingConfirmation()
    fun rejectPendingConfirmation() = agentController.rejectPendingConfirmation()

    fun openAccessibilitySettings() {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        app.startActivity(intent)
    }

    fun saveProvider(
        id: Long = 0,
        name: String,
        format: ProviderFormat,
        baseUrl: String,
        apiKey: String,
        modelId: String,
        makeActive: Boolean
    ) {
        viewModelScope.launch {
            repository.saveProvider(id, name, format, baseUrl, apiKey, modelId, makeActive)
            _providerTestState.value = ProviderTestState.Idle
        }
    }

    fun activateProvider(id: Long) {
        viewModelScope.launch { repository.activateProvider(id) }
    }

    fun deleteProvider(id: Long) {
        viewModelScope.launch { repository.deleteProvider(id) }
    }

    suspend fun fetchModels(config: AiProviderConfig): Result<List<String>> =
        aiClient.fetchModels(config)

    fun testProvider(config: AiProviderConfig) {
        viewModelScope.launch {
            _providerTestState.value = ProviderTestState.Testing(config.id)
            val result = aiClient.testConnection(config)
            _providerTestState.value = result.fold(
                onSuccess = { ProviderTestState.Success(config.id, it.ifBlank { "Connected!" }) },
                onFailure = { ProviderTestState.Error(config.id, it.localizedMessage ?: "Connection failed") }
            )
        }
    }

    fun setAppDisabled(appInfo: InstalledAppInfo, disabled: Boolean) {
        viewModelScope.launch {
            repository.setAppDisabled(appInfo.packageName, appInfo.appName, disabled)
        }
    }

    fun protectSensitiveApps() {
        viewModelScope.launch {
            val sensitive = installedApps.value
                .filter { it.isSensitiveHint }
                .map { it.packageName to it.appName }
            if (sensitive.isNotEmpty()) {
                repository.disableMultipleApps(sensitive)
            }
        }
    }

    fun allowAllApps() {
        viewModelScope.launch { repository.enableAllApps() }
    }

    fun clearLogs() {
        viewModelScope.launch { repository.clearLogs() }
    }

    fun clearAiMemory() {
        viewModelScope.launch { repository.clearAiMemory() }
    }

    fun setSmartFilter(enabled: Boolean) {
        viewModelScope.launch { repository.updateSmartFilter(enabled) }
    }

    fun setRequireWakeWord(enabled: Boolean) {
        viewModelScope.launch { repository.updateRequireWakeWord(enabled) }
    }

    fun setWakeWord(word: String) {
        viewModelScope.launch { repository.updateWakeWord(word) }
    }

    fun setConfirmBeforeAction(enabled: Boolean) {
        viewModelScope.launch { repository.updateConfirmBeforeAction(enabled) }
    }

    fun setSpeakResponses(enabled: Boolean) {
        viewModelScope.launch { repository.updateSpeakResponses(enabled) }
    }

    fun setVoiceLocale(locale: String) {
        viewModelScope.launch { repository.updateVoiceLocale(locale) }
    }
}
