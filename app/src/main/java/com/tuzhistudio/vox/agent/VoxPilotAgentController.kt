package com.tuzhistudio.vox.agent

import android.content.Context
import android.os.SystemClock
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
import com.tuzhistudio.vox.web.WebTools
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
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

class VoxPilotAgentController(
    private val appContext: Context,
    private val repository: VoxPilotRepository,
    private val aiClient: MultiProviderAiClient,
    private val executor: DeviceActionExecutor,
    private val appsManager: InstalledAppsManager,
    private val webTools: WebTools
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

    private val _sessionActive = MutableStateFlow(false)
    val sessionActive: StateFlow<Boolean> = _sessionActive.asStateFlow()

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
                            title = "Vox • Listening",
                            subtitle = "\"${vs.partialTranscript}\"",
                            tone = HudTone.LISTENING,
                            showStop = true
                        )
                    }
                    vs.isListening || _backgroundModeEnabled.value -> {
                        service.updateLiveHud(
                            title = if (_backgroundModeEnabled.value) "Vox • Background Ready" else "Vox • Listening",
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
            _sessionActive.value = true
            scope.launch {
                val prefs = repository.preferencesFlow.first()
                voiceEngine.startListening(continuous = true, localeTag = prefs.voiceLocale)
            }
        }
    }

    fun startBackgroundVoiceMode() {
        scope.launch {
            val prefs = repository.preferencesFlow.first()
            _backgroundModeEnabled.value = true
            _sessionActive.value = true
            VoiceControlForegroundService.start(appContext)
            voiceEngine.startListening(continuous = true, localeTag = prefs.voiceLocale)
            DeviceControlAccessibilityService.instance?.updateLiveHud(
                title = "Vox • Background Active",
                subtitle = "Speak anytime. Tap the circle to stop.",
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
        _sessionActive.value = false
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

        _sessionActive.value = true

        if (activeCommandJob?.isActive == true) {
            DeviceControlAccessibilityService.instance?.updateLiveHud(
                title = "Vox",
                subtitle = "A task is already running. Tap the circle to stop.",
                tone = HudTone.IDLE,
                showStop = true,
                autoHideMs = 5000L
            )
            return
        }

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
            val continueListening = _backgroundModeEnabled.value ||
                voiceState.value.isContinuousMode ||
                fromVoice
            if (continueListening) {
                voiceEngine.pauseListeningForCommand()
            }
            _liveStepText.value = "Understanding: \"$processedText\""
            DeviceControlAccessibilityService.instance?.updateLiveHud(
                title = "Vox • Thinking",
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

                val snapshot = withContext(Dispatchers.Default) {
                    DeviceControlAccessibilityService.instance?.captureScreenSnapshot(disabled)
                }
                val deviceContext = DeviceUiContext(
                    foregroundPackage = snapshot?.packageName,
                    foregroundAppProtected = snapshot?.isProtected == true,
                    screenSummary = snapshot?.summary.orEmpty(),
                    allowedAppsList = allowedApps,
                    disabledAppNames = disabledNames
                )

                val systemPrompt = AiPromptBuilder.buildSystemPrompt(
                    smartConversationFilter = prefs.smartConversationFilter,
                    deviceContext = deviceContext,
                    userText = processedText,
                    memory = prefs.aiMemory
                )

                val result = withTimeoutOrNull(150_000L) {
                    aiClient.evaluateCommand(provider, processedText, systemPrompt)
                } ?: Result.failure(IllegalStateException("AI request timed out. Please try again."))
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
                            updateHudIdleOrRestore("Vox", reply, HudTone.THINKING, 12000L)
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
                                updateHudIdleOrRestore("Vox", msg, HudTone.SUCCESS, 12000L)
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
                                    memory = prefs.aiMemory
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
                if (continueListening && _sessionActive.value && _pendingConfirmation.value == null) {
                    val latestPrefs = repository.preferencesFlow.first()
                    voiceEngine.resumeListeningAfterCommand(
                        localeTag = latestPrefs.voiceLocale,
                        continuous = true
                    )
                }
            }
        }
    }

    fun approvePendingConfirmation() {
        val pending = _pendingConfirmation.value ?: return
        _pendingConfirmation.value = null
        activeCommandJob = scope.launch {
            _isProcessing.value = true
            val prefs = repository.preferencesFlow.first()
            try {
                val provider = repository.getActiveProviderSync() ?: return@launch
                val apps = _installedApps.value
                runMultiStepAgentLoop(
                    originalTranscript = pending.transcript,
                    userCommandText = pending.transcript,
                    initialDecision = pending.decision,
                    provider = provider,
                    providerLabel = pending.providerLabel,
                    apps = apps,
                    memory = prefs.aiMemory
                )
            } finally {
                _isProcessing.value = false
                _liveStepText.value = ""
                if (_sessionActive.value) {
                    voiceEngine.resumeListeningAfterCommand(
                        localeTag = prefs.voiceLocale,
                        continuous = true
                    )
                }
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
        memory: String
    ) {
        val executedMessages = mutableListOf<String>()
        val displaySteps = mutableListOf<String>()
        var currentDecision = initialDecision
        var finalOutcome = CommandOutcome.EXECUTED
        var finalReason = initialDecision.reason
        var spoken = initialDecision.spokenReply

        val startedAt = SystemClock.elapsedRealtime()
        val maxRounds = 12
        var lastActionSignature: String? = null
        var lastObservedPackage: String? = null
        var repeatCount = 0

        fun recordModel(message: String) {
            val trimmed = message.trim()
            if (trimmed.isNotEmpty()) executedMessages.add(trimmed.take(1600))
        }

        fun record(message: String) {
            val trimmed = message.trim()
            if (trimmed.isEmpty()) return
            recordModel(trimmed)
            displaySteps.add(trimmed.lineSequence().firstOrNull().orEmpty().take(180))
        }

        for (round in 1..maxRounds) {
            if (SystemClock.elapsedRealtime() - startedAt > MAX_COMMAND_MS) {
                finalOutcome = CommandOutcome.ERROR
                finalReason = "Stopped after ${MAX_COMMAND_MS / 1000}s to avoid an infinite loop."
                break
            }

            val disabled = repository.getDisabledPackagesSync()
            val previousPackage = DeviceControlAccessibilityService.foregroundPackage.value
            var webActionsThisRound = 0
            var deviceActionsThisRound = 0
            var shouldStop = false

            for ((idx, step) in currentDecision.actions.withIndex()) {
                val type = step.type.uppercase()
                val stepLabel = "Round $round: ${type.lowercase().replace('_', ' ')} ${step.target}".trim()
                _liveStepText.value = stepLabel
                DeviceControlAccessibilityService.instance?.updateLiveHud(
                    title = "Vox • Executing",
                    subtitle = stepLabel,
                    tone = HudTone.EXECUTING,
                    showStop = true
                )

                when (type) {
                    "WEB_SEARCH" -> {
                        webActionsThisRound++
                        _liveStepText.value = "Searching the web: ${step.target}"
                        val result = webTools.search(step.target.ifBlank { step.value })
                        result.onSuccess {
                            recordModel(it.formatForModel())
                            displaySteps.add("Searched the web: ${step.target.take(90)}")
                        }.onFailure {
                            recordModel("Web search failed: ${it.localizedMessage ?: "unknown error"}")
                            displaySteps.add("Web search failed")
                        }
                        continue
                    }

                    "FETCH_URL" -> {
                        webActionsThisRound++
                        _liveStepText.value = "Reading: ${step.target}"
                        val result = webTools.fetchPage(step.target)
                        result.onSuccess {
                            recordModel("PAGE CONTENT (${step.target}):\n${it.take(2500)}")
                            displaySteps.add("Read page: ${step.target.take(90)}")
                        }.onFailure { fetchError ->
                            val fallbackQuery = step.value.ifBlank { step.target }
                            val fallback = webTools.search(fallbackQuery)
                            fallback.onSuccess { searchResult ->
                                recordModel(
                                    "Page fetch failed: ${fetchError.localizedMessage}. " +
                                        "Search results instead:\n${searchResult.formatForModel(3)}"
                                )
                                displaySteps.add("Page read failed — searched instead")
                            }.onFailure {
                                recordModel("Page fetch failed: ${fetchError.localizedMessage ?: "unknown error"}")
                                displaySteps.add("Page read failed")
                            }
                        }
                        continue
                    }

                    "VERIFY" -> {
                        webActionsThisRound++
                        _liveStepText.value = "Verifying: ${step.target}"
                        val result = webTools.verifyClaim(step.target.ifBlank { step.value })
                        result.onSuccess {
                            recordModel(it)
                            displaySteps.add("Verified: ${step.target.take(90)}")
                        }.onFailure {
                            recordModel("Verification failed: ${it.localizedMessage ?: "unknown error"}")
                            displaySteps.add("Verification failed")
                        }
                        continue
                    }
                }

                deviceActionsThisRound++
                if (deviceActionsThisRound > 1) delay(140)

                when (val res = executor.executeStep(step, apps, disabled)) {
                    is ExecutionStepResult.Success -> record(res.description)
                    is ExecutionStepResult.BlockedByShield -> {
                        finalOutcome = CommandOutcome.BLOCKED_APP
                        finalReason = res.reason
                        spoken = res.reason
                        record("BLOCKED: ${res.reason}")
                        shouldStop = true
                    }
                    is ExecutionStepResult.NeedsAccessibility -> {
                        finalOutcome = CommandOutcome.ERROR
                        finalReason = res.reason
                        spoken = res.reason
                        record("Needs Accessibility: ${res.reason}")
                        shouldStop = true
                    }
                    is ExecutionStepResult.Failed -> {
                        finalOutcome = CommandOutcome.ERROR
                        finalReason = res.reason
                        spoken = res.reason
                        record("Failed: ${res.reason}")
                        shouldStop = true
                    }
                }
                if (shouldStop) break
            }

            if (shouldStop || finalOutcome != CommandOutcome.EXECUTED) break

            val webOnlyRound = webActionsThisRound > 0 && deviceActionsThisRound == 0
            if (currentDecision.isTaskComplete && !webOnlyRound) break
            if (currentDecision.isTaskComplete && webOnlyRound) {
                // Give the model one turn to read the fresh web evidence and answer.
                currentDecision = currentDecision.copy(isTaskComplete = false)
            }
            if (round == maxRounds) break

            if (deviceActionsThisRound > 0) {
                val screenChanging = currentDecision.actions.any {
                    it.type.uppercase() in SCREEN_CHANGING_ACTIONS
                }
                awaitUiSettled(previousPackage, if (screenChanging) 2200L else 500L)
            }

            _liveStepText.value = "Observing screen for next step..."
            DeviceControlAccessibilityService.instance?.updateLiveHud(
                title = "Vox • Observing",
                subtitle = "Planning step ${round + 1}...",
                tone = HudTone.THINKING,
                showStop = true
            )

            val refreshedDisabled = repository.getDisabledPackagesSync()
            val snapshot = withContext(Dispatchers.Default) {
                DeviceControlAccessibilityService.instance?.captureScreenSnapshot(refreshedDisabled)
            }
            if (snapshot?.isProtected == true) {
                finalOutcome = CommandOutcome.BLOCKED_APP
                finalReason = "App Shield blocked reading or continuing inside ${snapshot.packageName}"
                spoken = finalReason
                record("BLOCKED: $finalReason")
                break
            }

            val signature = currentDecision.actions.joinToString("|") {
                "${it.type.uppercase()}:${it.target}:${it.value}:${it.strokes.size}"
            }
            val observedPackage = snapshot?.packageName
            if (signature == lastActionSignature && observedPackage == lastObservedPackage) {
                repeatCount++
            } else {
                repeatCount = 0
            }
            lastActionSignature = signature
            lastObservedPackage = observedPackage
            if (repeatCount >= 2) {
                finalReason = "Stopped because the screen did not change after repeating the same actions."
                spoken = finalReason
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
                completedStepsSoFar = executedMessages.takeLast(6)
            )
            val nextPrompt = AiPromptBuilder.buildSystemPrompt(
                smartConversationFilter = false,
                deviceContext = nextContext,
                userText = userCommandText,
                memory = memory
            )

            val nextRes = withTimeoutOrNull(150_000L) {
                aiClient.evaluateCommand(provider, userCommandText, nextPrompt)
            } ?: Result.failure(IllegalStateException("AI request timed out. Please try again."))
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

        val writtenReply = spoken.ifBlank {
            if (finalOutcome == CommandOutcome.EXECUTED) {
                "Done."
            } else {
                finalReason.ifBlank { displaySteps.lastOrNull().orEmpty() }
            }
        }
        val detail = displaySteps.joinToString("\n").ifBlank { "Completed" }
        repository.logCommand(
            transcript = originalTranscript,
            outcome = finalOutcome,
            summary = writtenReply,
            actionsDetail = detail,
            providerLabel = providerLabel
        )
        _lastFeedback.value = LastCommandFeedback(
            transcript = originalTranscript,
            outcome = finalOutcome,
            reason = finalReason,
            spokenReply = writtenReply,
            stepsSummary = displaySteps,
            providerLabel = providerLabel
        )

        val hudTone = when (finalOutcome) {
            CommandOutcome.EXECUTED -> HudTone.SUCCESS
            CommandOutcome.BLOCKED_APP, CommandOutcome.ERROR -> HudTone.BLOCKED
            else -> HudTone.THINKING
        }
        updateHudIdleOrRestore(
            title = "Vox",
            subtitle = writtenReply,
            tone = hudTone,
            durationMs = 12000L
        )
    }

    private suspend fun awaitUiSettled(previousPackage: String?, timeoutMs: Long) {
        val start = SystemClock.elapsedRealtime()
        while (SystemClock.elapsedRealtime() - start < timeoutMs) {
            delay(120)
            val currentPackage = DeviceControlAccessibilityService.foregroundPackage.value
            if (previousPackage == null || currentPackage != previousPackage) {
                delay(160)
                return
            }
        }
    }

    private fun updateHudIdleOrRestore(title: String, subtitle: String, tone: HudTone, durationMs: Long) {
        val service = DeviceControlAccessibilityService.instance ?: return
        if (_sessionActive.value) {
            service.updateLiveHud(title, subtitle, tone, showStop = true, autoHideMs = durationMs)
            scope.launch {
                delay(durationMs)
                if (!_isProcessing.value && _sessionActive.value) {
                    if (voiceState.value.isListening) {
                        service.updateLiveHud(
                            title = "Vox",
                            subtitle = "Listening...",
                            tone = HudTone.LISTENING,
                            showStop = true
                        )
                    } else {
                        service.updateLiveHud(
                            title = "Vox",
                            subtitle = "Speak or type. Tap the circle to stop.",
                            tone = HudTone.IDLE,
                            showStop = true
                        )
                    }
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

    private companion object {
        const val MAX_COMMAND_MS = 180_000L
        val SCREEN_CHANGING_ACTIONS = setOf(
            "LAUNCH_APP",
            "CLOSE_APP",
            "OPEN_URL",
            "OPEN_SETTINGS",
            "DIAL_NUMBER",
            "GLOBAL_ACTION",
            "SET_ALARM"
        )
    }
}
