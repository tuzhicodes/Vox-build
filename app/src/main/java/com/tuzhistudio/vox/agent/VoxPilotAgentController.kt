package com.tuzhistudio.vox.agent

import android.content.Context
import com.tuzhistudio.vox.accessibility.DeviceControlAccessibilityService
import com.tuzhistudio.vox.accessibility.HudTone
import com.tuzhistudio.vox.ai.AiDecision
import com.tuzhistudio.vox.ai.AiIntentType
import com.tuzhistudio.vox.ai.AiPromptBuilder
import com.tuzhistudio.vox.ai.DeviceUiContext
import com.tuzhistudio.vox.ai.MultiProviderAiClient
import com.tuzhistudio.vox.data.local.CommandOutcome
import com.tuzhistudio.vox.data.repository.VoxPilotRepository
import com.tuzhistudio.vox.device.DeviceActionExecutor
import com.tuzhistudio.vox.device.ExecutionStepResult
import com.tuzhistudio.vox.device.InstalledAppInfo
import com.tuzhistudio.vox.device.InstalledAppsManager
import com.tuzhistudio.vox.service.VoiceControlForegroundService
import com.tuzhistudio.vox.ui.LastCommandFeedback
import com.tuzhistudio.vox.ui.PendingCommandConfirmation
import com.tuzhistudio.vox.voice.VoiceEngine
import com.tuzhistudio.vox.voice.VoiceUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class VoxPilotAgentController(
    private val appContext: Context,
    private val repository: VoxPilotRepository,
    private val aiClient: MultiProviderAiClient,
    private val executor: DeviceActionExecutor,
    private val appsManager: InstalledAppsManager
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var activeCommandJob: Job? = null

    private val _installedApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppInfo>> = _installedApps.asStateFlow()

    private val _isLoadingApps = MutableStateFlow(true)
    val isLoadingApps: StateFlow<Boolean> = _isLoadingApps.asStateFlow()

    private val _isProcessing = MutableStateFlow(false)
    val isProcessing: StateFlow<Boolean> = _isProcessing.asStateFlow()

    private val _liveStepText = MutableStateFlow("")
    val liveStepText: StateFlow<String> = _liveStepText.asStateFlow()

    private val _backgroundModeEnabled = MutableStateFlow(false)
    val backgroundModeEnabled: StateFlow<Boolean> = _backgroundModeEnabled.asStateFlow()

    private val _lastFeedback = MutableStateFlow<LastCommandFeedback?>(null)
    val lastFeedback: StateFlow<LastCommandFeedback?> = _lastFeedback.asStateFlow()

    private val _pendingConfirmation = MutableStateFlow<PendingCommandConfirmation?>(null)
    val pendingConfirmation: StateFlow<PendingCommandConfirmation?> = _pendingConfirmation.asStateFlow()

    val voiceEngine = VoiceEngine(appContext) { transcript ->
        submitTranscript(rawText = transcript, fromVoice = true)
    }

    val voiceState: StateFlow<VoiceUiState> = voiceEngine.state

    init {
        refreshInstalledApps()
        observeVoiceForHud()
    }

    private fun observeVoiceForHud() {
        scope.launch {
            voiceState.collect { vs ->
                if (_isProcessing.value) return@collect
                val service = DeviceControlAccessibilityService.instance ?: return@collect
                when {
                    vs.isListening && vs.partialTranscript.isNotBlank() -> {
                        service.updateLiveHud(
                            title = "VoxPilot • Listening",
                            subtitle = "\"${vs.partialTranscript}\"",
                            tone = HudTone.LISTENING,
                            showStop = true
                        )
                    }
                    vs.isListening || _backgroundModeEnabled.value -> {
                        service.updateLiveHud(
                            title = if (_backgroundModeEnabled.value) "VoxPilot • Background Ready" else "VoxPilot • Listening",
                            subtitle = if (vs.isContinuousMode) "Hands-free + Smart Filter ON" else "Speak a command...",
                            tone = HudTone.LISTENING,
                            showStop = true
                        )
                    }
                    else -> Unit
                }
            }
        }
    }

    fun refreshInstalledApps() {
        scope.launch {
            _isLoadingApps.value = true
            _installedApps.value = appsManager.getLaunchableApps()
            _isLoadingApps.value = false
        }
    }

    fun toggleVoiceListening(continuous: Boolean) {
        val current = voiceState.value
        if (current.isListening || current.isContinuousMode) {
            stopAllActivity()
        } else {
            scope.launch {
                val prefs = repository.preferencesFlow.first()
                voiceEngine.startListening(continuous = continuous, localeTag = prefs.voiceLocale)
            }
        }
    }

    fun startBackgroundVoiceMode() {
        scope.launch {
            val prefs = repository.preferencesFlow.first()
            _backgroundModeEnabled.value = true
            VoiceControlForegroundService.start(appContext)
            voiceEngine.startListening(continuous = true, localeTag = prefs.voiceLocale)
            DeviceControlAccessibilityService.instance?.updateLiveHud(
                title = "VoxPilot • Background Active",
                subtitle = "You can close the app & speak commands",
                tone = HudTone.LISTENING,
                showStop = true
            )
        }
    }

    fun stopBackgroundVoiceMode() {
        _backgroundModeEnabled.value = false
        VoiceControlForegroundService.stop(appContext)
        stopAllActivity()
    }

    fun stopAllActivity() {
        activeCommandJob?.cancel()
        activeCommandJob = null
        _isProcessing.value = false
        _liveStepText.value = ""
        _pendingConfirmation.value = null
        voiceEngine.stopListening()
        voiceEngine.stopSpeaking()
        if (_backgroundModeEnabled.value) {
            _backgroundModeEnabled.value = false
            VoiceControlForegroundService.stop(appContext)
        }
        DeviceControlAccessibilityService.instance?.hideLiveHud()
    }

    fun submitTranscript(rawText: String, fromVoice: Boolean) {
        val text = rawText.trim()
        if (text.isEmpty()) return

        activeCommandJob?.cancel()
        activeCommandJob = scope.launch {
            val prefs = repository.preferencesFlow.first()
            val provider = repository.getActiveProviderSync()
            if (provider == null) {
                val msg = "No AI provider configured. Open Providers tab to add your API key & model."
                _lastFeedback.value = LastCommandFeedback(
                    transcript = text,
                    outcome = CommandOutcome.ERROR,
                    reason = msg,
                    spokenReply = msg,
                    stepsSummary = emptyList(),
                    providerLabel = "Not configured"
                )
                updateHudIdleOrRestore("No AI Provider", msg, HudTone.BLOCKED, 3000L)
                return@launch
            }

            val providerLabel = "${provider.name} • ${provider.modelId}"

            val processedText = if (fromVoice && prefs.requireWakeWord) {
                val wake = prefs.wakeWord.trim()
                val stripped = stripWakeWordIfPresent(text, wake)
                if (stripped == null) {
                    val reason = "Ignored speech because wake word \"$wake\" was not spoken."
                    repository.logCommand(
                        transcript = text,
                        outcome = CommandOutcome.IGNORED_CONVERSATION,
                        summary = reason,
                        actionsDetail = "No actions executed",
                        providerLabel = "Wake-Word Gate"
                    )
                    _lastFeedback.value = LastCommandFeedback(
                        transcript = text,
                        outcome = CommandOutcome.IGNORED_CONVERSATION,
                        reason = reason,
                        spokenReply = "",
                        stepsSummary = emptyList(),
                        providerLabel = "Wake-Word Gate"
                    )
                    updateHudIdleOrRestore("Ignored Speech", "Wake word missing", HudTone.IGNORED, 1800L)
                    return@launch
                }
                stripped
            } else {
                text
            }

            _isProcessing.value = true
            _liveStepText.value = "Understanding: \"$processedText\""
            DeviceControlAccessibilityService.instance?.updateLiveHud(
                title = "VoxPilot • Thinking",
                subtitle = "\"$processedText\"",
                tone = HudTone.THINKING,
                showStop = true
            )

            try {
                val disabled = repository.getDisabledPackagesSync()
                val apps = _installedApps.value.ifEmpty {
                    appsManager.getLaunchableApps().also { _installedApps.value = it }
                }

                val allowedApps = apps.filter { it.packageName !in disabled }
                    .map { it.appName to it.packageName }
                val disabledNames = apps.filter { it.packageName in disabled }
                    .map { it.appName }

                val snapshot = DeviceControlAccessibilityService.instance?.captureScreenSnapshot(disabled)
                val deviceContext = DeviceUiContext(
                    foregroundPackage = snapshot?.packageName,
                    foregroundAppProtected = snapshot?.isProtected == true,
                    screenSummary = snapshot?.summary.orEmpty(),
                    allowedAppsList = allowedApps,
                    disabledAppNames = disabledNames
                )

                val systemPrompt = AiPromptBuilder.buildSystemPrompt(
                    smartConversationFilter = prefs.smartConversationFilter,
                    deviceContext = deviceContext
                )

                val result = aiClient.evaluateCommand(provider, processedText, systemPrompt)
                result.onSuccess { decision ->
                    when (decision.intent) {
                        AiIntentType.IGNORE_CONVERSATION -> {
                            val reason = decision.reason.ifBlank {
                                "Detected conversation with someone else — ignored."
                            }
                            repository.logCommand(
                                transcript = text,
                                outcome = CommandOutcome.IGNORED_CONVERSATION,
                                summary = reason,
                                actionsDetail = "No actions taken",
                                providerLabel = providerLabel
                            )
                            _lastFeedback.value = LastCommandFeedback(
                                transcript = text,
                                outcome = CommandOutcome.IGNORED_CONVERSATION,
                                reason = reason,
                                spokenReply = "",
                                stepsSummary = emptyList(),
                                providerLabel = providerLabel
                            )
                            updateHudIdleOrRestore("Ignored Conversation", reason, HudTone.IGNORED, 2000L)
                        }

                        AiIntentType.CLARIFY -> {
                            val reply = decision.spokenReply.ifBlank {
                                decision.reason.ifBlank { "Please specify what you want me to do." }
                            }
                            repository.logCommand(
                                transcript = text,
                                outcome = CommandOutcome.CLARIFICATION,
                                summary = reply,
                                actionsDetail = "No actions taken",
                                providerLabel = providerLabel
                            )
                            _lastFeedback.value = LastCommandFeedback(
                                transcript = text,
                                outcome = CommandOutcome.CLARIFICATION,
                                reason = decision.reason,
                                spokenReply = reply,
                                stepsSummary = emptyList(),
                                providerLabel = providerLabel
                            )
                            updateHudIdleOrRestore("Clarification", reply, HudTone.THINKING, 3000L)
                            if (prefs.speakResponses) voiceEngine.speak(reply)
                        }

                        AiIntentType.COMMAND -> {
                            if (decision.actions.isEmpty()) {
                                val msg = decision.spokenReply.ifBlank {
                                    decision.reason.ifBlank { "No device actions needed." }
                                }
                                repository.logCommand(
                                    transcript = text,
                                    outcome = CommandOutcome.CLARIFICATION,
                                    summary = msg,
                                    actionsDetail = "0 actions",
                                    providerLabel = providerLabel
                                )
                                _lastFeedback.value = LastCommandFeedback(
                                    transcript = text,
                                    outcome = CommandOutcome.CLARIFICATION,
                                    reason = decision.reason,
                                    spokenReply = msg,
                                    stepsSummary = emptyList(),
                                    providerLabel = providerLabel
                                )
                                updateHudIdleOrRestore("VoxPilot", msg, HudTone.SUCCESS, 2500L)
                                if (prefs.speakResponses) voiceEngine.speak(msg)
                            } else if (prefs.confirmBeforeAction && !_backgroundModeEnabled.value) {
                                _pendingConfirmation.value = PendingCommandConfirmation(
                                    transcript = text,
                                    decision = decision,
                                    providerLabel = providerLabel
                                )
                            } else {
                                runMultiStepAgentLoop(
                                    originalTranscript = text,
                                    userCommandText = processedText,
                                    initialDecision = decision,
                                    provider = provider,
                                    providerLabel = providerLabel,
                                    apps = apps,
                                    speakResponses = prefs.speakResponses
                                )
                            }
                        }
                    }
                }.onFailure { err ->
                    val errMsg = err.localizedMessage ?: "AI provider request failed"
                    repository.logCommand(
                        transcript = text,
                        outcome = CommandOutcome.ERROR,
                        summary = errMsg,
                        actionsDetail = "Check API key, model ID, or endpoint URL",
                        providerLabel = providerLabel
                    )
                    _lastFeedback.value = LastCommandFeedback(
                        transcript = text,
                        outcome = CommandOutcome.ERROR,
                        reason = errMsg,
                        spokenReply = "",
                        stepsSummary = emptyList(),
                        providerLabel = providerLabel
                    )
                    updateHudIdleOrRestore("AI Error", errMsg, HudTone.BLOCKED, 3000L)
                }
            } finally {
                _isProcessing.value = false
                _liveStepText.value = ""
            }
        }
    }

    fun approvePendingConfirmation() {
        val pending = _pendingConfirmation.value ?: return
        _pendingConfirmation.value = null
        activeCommandJob = scope.launch {
            _isProcessing.value = true
            try {
                val prefs = repository.preferencesFlow.first()
                val provider = repository.getActiveProviderSync() ?: return@launch
                val apps = _installedApps.value
                runMultiStepAgentLoop(
                    originalTranscript = pending.transcript,
                    userCommandText = pending.transcript,
                    initialDecision = pending.decision,
                    provider = provider,
                    providerLabel = pending.providerLabel,
                    apps = apps,
                    speakResponses = prefs.speakResponses
                )
            } finally {
                _isProcessing.value = false
                _liveStepText.value = ""
            }
        }
    }

    fun rejectPendingConfirmation() {
        val pending = _pendingConfirmation.value ?: return
        _pendingConfirmation.value = null
        scope.launch {
            repository.logCommand(
                transcript = pending.transcript,
                outcome = CommandOutcome.CANCELLED,
                summary = "Cancelled by user confirmation gate",
                actionsDetail = pending.decision.actions.joinToString(" → ") { "${it.type}(${it.target})" },
                providerLabel = pending.providerLabel
            )
            _lastFeedback.value = LastCommandFeedback(
                transcript = pending.transcript,
                outcome = CommandOutcome.CANCELLED,
                reason = "Action cancelled by user",
                spokenReply = "",
                stepsSummary = emptyList(),
                providerLabel = pending.providerLabel
            )
        }
    }

    private suspend fun runMultiStepAgentLoop(
        originalTranscript: String,
        userCommandText: String,
        initialDecision: AiDecision,
        provider: com.tuzhistudio.vox.data.repository.AiProviderConfig,
        providerLabel: String,
        apps: List<InstalledAppInfo>,
        speakResponses: Boolean
    ) {
        val executedMessages = mutableListOf<String>()
        var currentDecision = initialDecision
        var finalOutcome = CommandOutcome.EXECUTED
        var finalReason = initialDecision.reason
        var spoken = initialDecision.spokenReply

        val maxRounds = 8
        for (round in 1..maxRounds) {
            val disabled = repository.getDisabledPackagesSync()

            for ((idx, step) in currentDecision.actions.withIndex()) {
                if (idx > 0) delay(420)
                val stepLabel = "Round $round: ${step.type.lowercase().replace('_', ' ')} ${step.target}".trim()
                _liveStepText.value = stepLabel
                DeviceControlAccessibilityService.instance?.updateLiveHud(
                    title = "VoxPilot • Executing",
                    subtitle = stepLabel,
                    tone = HudTone.EXECUTING,
                    showStop = true
                )

                when (val res = executor.executeStep(step, apps, disabled)) {
                    is ExecutionStepResult.Success -> {
                        executedMessages.add(res.description)
                    }
                    is ExecutionStepResult.BlockedByShield -> {
                        finalOutcome = CommandOutcome.BLOCKED_APP
                        finalReason = res.reason
                        spoken = res.reason
                        executedMessages.add("BLOCKED: ${res.reason}")
                        currentDecision = currentDecision.copy(isTaskComplete = true)
                        break
                    }
                    is ExecutionStepResult.NeedsAccessibility -> {
                        finalOutcome = CommandOutcome.ERROR
                        finalReason = res.reason
                        spoken = res.reason
                        executedMessages.add("Needs Accessibility: ${res.reason}")
                        currentDecision = currentDecision.copy(isTaskComplete = true)
                        break
                    }
                    is ExecutionStepResult.Failed -> {
                        finalOutcome = CommandOutcome.ERROR
                        finalReason = res.reason
                        spoken = res.reason
                        executedMessages.add("Failed: ${res.reason}")
                        currentDecision = currentDecision.copy(isTaskComplete = true)
                        break
                    }
                }
            }

            if (currentDecision.isTaskComplete || finalOutcome != CommandOutcome.EXECUTED || round == maxRounds) {
                break
            }

            // Observe updated screen before planning next human-like step
            _liveStepText.value = "Observing screen for next step..."
            DeviceControlAccessibilityService.instance?.updateLiveHud(
                title = "VoxPilot • Observing",
                subtitle = "Planning step ${round + 1}...",
                tone = HudTone.THINKING,
                showStop = true
            )
            delay(750)

            val refreshedDisabled = repository.getDisabledPackagesSync()
            val snapshot = DeviceControlAccessibilityService.instance?.captureScreenSnapshot(refreshedDisabled)
            if (snapshot?.isProtected == true) {
                finalOutcome = CommandOutcome.BLOCKED_APP
                finalReason = "App Shield blocked reading or continuing inside ${snapshot.packageName}"
                spoken = finalReason
                executedMessages.add("BLOCKED: $finalReason")
                break
            }

            val allowedApps = apps.filter { it.packageName !in refreshedDisabled }
                .map { it.appName to it.packageName }
            val disabledNames = apps.filter { it.packageName in refreshedDisabled }
                .map { it.appName }

            val nextContext = DeviceUiContext(
                foregroundPackage = snapshot?.packageName,
                foregroundAppProtected = false,
                screenSummary = snapshot?.summary.orEmpty(),
                allowedAppsList = allowedApps,
                disabledAppNames = disabledNames,
                completedStepsSoFar = executedMessages.toList()
            )
            val nextPrompt = AiPromptBuilder.buildSystemPrompt(
                smartConversationFilter = false,
                deviceContext = nextContext
            )

            val nextRes = aiClient.evaluateCommand(provider, userCommandText, nextPrompt)
            val nextDecision = nextRes.getOrElse { err ->
                finalOutcome = CommandOutcome.ERROR
                finalReason = err.localizedMessage ?: "Multi-step planning failed"
                null
            } ?: break

            currentDecision = nextDecision
            if (nextDecision.reason.isNotBlank()) finalReason = nextDecision.reason
            if (nextDecision.spokenReply.isNotBlank()) spoken = nextDecision.spokenReply
            if (nextDecision.actions.isEmpty()) break
        }

        val detail = executedMessages.joinToString("\n").ifBlank { "Completed" }
        repository.logCommand(
            transcript = originalTranscript,
            outcome = finalOutcome,
            summary = finalReason.ifBlank { executedMessages.lastOrNull().orEmpty() },
            actionsDetail = detail,
            providerLabel = providerLabel
        )
        _lastFeedback.value = LastCommandFeedback(
            transcript = originalTranscript,
            outcome = finalOutcome,
            reason = finalReason,
            spokenReply = spoken,
            stepsSummary = executedMessages,
            providerLabel = providerLabel
        )

        val hudTone = when (finalOutcome) {
            CommandOutcome.EXECUTED -> HudTone.SUCCESS
            CommandOutcome.BLOCKED_APP, CommandOutcome.ERROR -> HudTone.BLOCKED
            else -> HudTone.THINKING
        }
        updateHudIdleOrRestore(
            title = if (finalOutcome == CommandOutcome.EXECUTED) "VoxPilot • Done" else "VoxPilot • Stopped",
            subtitle = executedMessages.lastOrNull() ?: finalReason,
            tone = hudTone,
            durationMs = 2600L
        )

        if (speakResponses && spoken.isNotBlank()) {
            voiceEngine.speak(spoken)
        }
    }

    private fun updateHudIdleOrRestore(title: String, subtitle: String, tone: HudTone, durationMs: Long) {
        val service = DeviceControlAccessibilityService.instance ?: return
        if (_backgroundModeEnabled.value || voiceState.value.isContinuousMode) {
            service.updateLiveHud(title, subtitle, tone, showStop = true, autoHideMs = null)
            scope.launch {
                delay(durationMs)
                if (!_isProcessing.value && (_backgroundModeEnabled.value || voiceState.value.isListening)) {
                    service.updateLiveHud(
                        title = "VoxPilot • Background Ready",
                        subtitle = "Listening for commands...",
                        tone = HudTone.LISTENING,
                        showStop = true
                    )
                }
            }
        } else {
            service.updateLiveHud(title, subtitle, tone, showStop = false, autoHideMs = durationMs)
        }
    }

    private fun stripWakeWordIfPresent(transcript: String, wakeWord: String): String? {
        if (wakeWord.isBlank()) return transcript
        val lower = transcript.lowercase()
        val wakeLower = wakeWord.lowercase()
        val prefixes = listOf("hey $wakeLower", "ok $wakeLower", "hi $wakeLower", wakeLower)
        for (prefix in prefixes) {
            if (lower.startsWith(prefix)) {
                val remainder = transcript.substring(prefix.length).trim(' ', ',', '.', ':', '!')
                return remainder.ifBlank { null }
            }
        }
        val idx = lower.indexOf(wakeLower)
        if (idx >= 0) {
            val remainder = transcript.removeRange(idx, idx + wakeLower.length).trim(' ', ',', '.', ':')
            return remainder.ifBlank { null }
        }
        return null
    }
}
