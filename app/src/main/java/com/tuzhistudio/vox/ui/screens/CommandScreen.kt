package com.tuzhistudio.vox.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Hearing
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.ModelTraining
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tuzhistudio.vox.R
import com.tuzhistudio.vox.data.local.AssistantPreferences
import com.tuzhistudio.vox.data.local.CommandOutcome
import com.tuzhistudio.vox.data.repository.AiProviderConfig
import com.tuzhistudio.vox.ui.LastCommandFeedback
import com.tuzhistudio.vox.ui.theme.AmberWarning
import com.tuzhistudio.vox.ui.theme.CrimsonBlocked
import com.tuzhistudio.vox.ui.theme.EmeraldSuccess
import com.tuzhistudio.vox.ui.theme.JetBrainsMonoFontFamily
import com.tuzhistudio.vox.voice.VoiceUiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CommandScreen(
    activeProvider: AiProviderConfig?,
    disabledCount: Int,
    isAccessibilityEnabled: Boolean,
    isProcessing: Boolean,
    backgroundModeEnabled: Boolean,
    voiceState: VoiceUiState,
    preferences: AssistantPreferences,
    lastFeedback: LastCommandFeedback?,
    onTapMic: (continuous: Boolean) -> Unit,
    onToggleBackgroundMode: () -> Unit,
    onStopAll: () -> Unit,
    onSubmitTextCommand: (String) -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onNavigateToProviders: () -> Unit,
    onNavigateToShield: () -> Unit,
    onToggleSmartFilter: (Boolean) -> Unit,
    onToggleRequireWakeWord: (Boolean) -> Unit,
    onUpdateWakeWord: (String) -> Unit,
    onToggleConfirmBeforeAction: (Boolean) -> Unit,
    onChangeVoiceLocale: (String) -> Unit,
    onClearMemory: () -> Unit
) {
    var commandText by remember { mutableStateOf("") }
    var showWakeWordDialog by remember { mutableStateOf(false) }

    val quickCommands = remember {
        listOf(
            "Scroll Down" to "Scroll down on the current screen",
            "Close App" to "Close the current app",
            "Draw Star" to "Draw a star in the center of the screen",
            "Volume 50%" to "Set media volume to 50%",
            "Flashlight" to "Toggle flashlight"
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "hero_status", contentType = "hero") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
            ) {
                HeroStatusCard(
                    activeProvider = activeProvider,
                    disabledCount = disabledCount,
                    isAccessibilityEnabled = isAccessibilityEnabled,
                    onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                    onNavigateToProviders = onNavigateToProviders,
                    onNavigateToShield = onNavigateToShield
                )
            }
        }

        item(key = "background_hud", contentType = "toggle_card") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
            ) {
                BackgroundOverlayCard(
                    backgroundModeEnabled = backgroundModeEnabled,
                    isAccessibilityEnabled = isAccessibilityEnabled,
                    onToggleBackgroundMode = onToggleBackgroundMode,
                    onOpenAccessibilitySettings = onOpenAccessibilitySettings
                )
            }
        }

        item(key = "voice_orb", contentType = "orb") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
            ) {
                VoiceCommandOrbCard(
                    voiceState = voiceState,
                    isProcessing = isProcessing,
                    preferences = preferences,
                    onTapMic = onTapMic,
                    onStopAll = onStopAll
                )
            }
        }

        item(key = "command_input", contentType = "input") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
            ) {
                CommandInputBar(
                    value = commandText,
                    onValueChange = { commandText = it },
                    isProcessing = isProcessing,
                    onSend = {
                        if (commandText.isNotBlank()) {
                            onSubmitTextCommand(commandText)
                            commandText = ""
                        }
                    }
                )
            }
        }

        item(key = "quick_chips", contentType = "chips") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
            ) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(
                        items = quickCommands,
                        key = { it.first }
                    ) { (label, prompt) ->
                        AssistChip(
                            onClick = { onSubmitTextCommand(prompt) },
                            label = { Text(label) },
                            border = null,
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                            ),
                            modifier = Modifier.testTag("quick_chip_${label.lowercase().replace(' ', '_')}")
                        )
                    }
                }
            }
        }

        item(key = "last_feedback", contentType = "feedback") {
            AnimatedVisibility(
                visible = lastFeedback != null,
                enter = fadeIn(tween(240)) + expandVertically(spring(stiffness = Spring.StiffnessMediumLow)),
                exit = fadeOut(tween(180)) + shrinkVertically()
            ) {
                if (lastFeedback != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 640.dp)
                    ) {
                        LastDecisionCard(feedback = lastFeedback)
                    }
                }
            }
        }

        item(key = "voice_guards", contentType = "guards") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
            ) {
                VoiceGuardsCard(
                    preferences = preferences,
                    onToggleSmartFilter = onToggleSmartFilter,
                    onToggleRequireWakeWord = onToggleRequireWakeWord,
                    onEditWakeWord = { showWakeWordDialog = true },
                    onToggleConfirmBeforeAction = onToggleConfirmBeforeAction,
                    onChangeVoiceLocale = onChangeVoiceLocale
                )
            }
        }

        item(key = "ai_memory", contentType = "memory") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
            ) {
                MemoryCard(
                    memory = preferences.aiMemory,
                    onClearMemory = onClearMemory
                )
            }
        }
    }

    if (showWakeWordDialog) {
        WakeWordEditDialog(
            currentWord = preferences.wakeWord,
            onDismiss = { showWakeWordDialog = false },
            onSave = {
                onUpdateWakeWord(it)
                showWakeWordDialog = false
            }
        )
    }
}

@Composable
private fun BackgroundOverlayCard(
    backgroundModeEnabled: Boolean,
    isAccessibilityEnabled: Boolean,
    onToggleBackgroundMode: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit
) {
    val containerColor by animateColorAsState(
        targetValue = if (backgroundModeEnabled) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        animationSpec = tween(280),
        label = "bg_card_color"
    )

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.Layers,
                        contentDescription = "Cross-app live HUD & background control",
                        tint = if (backgroundModeEnabled) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Background Voice & Live HUD",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (!isAccessibilityEnabled) {
                        "Enable Accessibility Controller first to show live AI actions over other apps."
                    } else if (backgroundModeEnabled) {
                        "Active — close Vox anytime; the floating HUD shows live actions."
                    } else {
                        "Keep AI listening even when you close Vox and use other apps."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!isAccessibilityEnabled) {
                    Text(
                        text = "Tap to open Accessibility Settings →",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .clickable(onClick = onOpenAccessibilitySettings)
                    )
                }
            }
            Switch(
                checked = backgroundModeEnabled,
                onCheckedChange = { onToggleBackgroundMode() },
                modifier = Modifier.testTag("background_mode_switch")
            )
        }
    }
}

@Composable
private fun HeroStatusCard(
    activeProvider: AiProviderConfig?,
    disabledCount: Int,
    isAccessibilityEnabled: Boolean,
    onOpenAccessibilitySettings: () -> Unit,
    onNavigateToProviders: () -> Unit,
    onNavigateToShield: () -> Unit
) {
    val accessPillColor by animateColorAsState(
        targetValue = if (isAccessibilityEnabled) EmeraldSuccess.copy(alpha = 0.16f)
        else AmberWarning.copy(alpha = 0.16f),
        animationSpec = tween(250),
        label = "access_pill_color"
    )

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Image(
                painter = painterResource(id = R.drawable.img_assistant_waves_1797346842778),
                contentDescription = stringResource(id = R.string.hero_banner_desc),
                contentScale = ContentScale.Crop,
                alpha = 0.22f,
                modifier = Modifier.matchParentSize()
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0x99111722),
                                Color(0xEC111722)
                            )
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Vox Command",
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Multi-step human-like device agent",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Surface(
                        shape = CircleShape,
                        color = accessPillColor,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClick = onOpenAccessibilitySettings)
                            .testTag("accessibility_status_pill")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AccessibilityNew,
                                contentDescription = "Accessibility Controller status",
                                tint = if (isAccessibilityEnabled) EmeraldSuccess else AmberWarning,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (isAccessibilityEnabled) "Controller On" else "Enable Access",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clip(MaterialTheme.shapes.medium)
                            .clickable(onClick = onNavigateToProviders)
                            .testTag("active_provider_card"),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ModelTraining,
                                contentDescription = "Active AI model",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Column {
                                Text(
                                    text = activeProvider?.name ?: "No AI Provider",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = activeProvider?.modelId ?: "Tap to add API & model",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Surface(
                        modifier = Modifier
                            .clip(MaterialTheme.shapes.medium)
                            .clickable(onClick = onNavigateToShield)
                            .testTag("shield_summary_pill"),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Shield,
                                contentDescription = "App Shield protected apps",
                                tint = if (disabledCount > 0) MaterialTheme.colorScheme.tertiary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                            Column {
                                Text(
                                    text = "$disabledCount Blocked",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "App Shield",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceCommandOrbCard(
    voiceState: VoiceUiState,
    isProcessing: Boolean,
    preferences: AssistantPreferences,
    onTapMic: (continuous: Boolean) -> Unit,
    onStopAll: () -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "voice_motion")
    val wavePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 6.283f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave_phase"
    )

    val orbScale by animateFloatAsState(
        targetValue = when {
            voiceState.isListening -> 1.06f + (voiceState.rmsLevel * 0.08f)
            isProcessing -> 0.96f
            else -> 1f
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "orb_scale"
    )

    val orbColor by animateColorAsState(
        targetValue = when {
            voiceState.isListening -> MaterialTheme.colorScheme.primary
            isProcessing -> MaterialTheme.colorScheme.tertiary
            else -> MaterialTheme.colorScheme.surfaceContainerHigh
        },
        animationSpec = tween(260),
        label = "orb_color"
    )

    val ringColor = MaterialTheme.colorScheme.primary

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier.size(144.dp),
                contentAlignment = Alignment.Center
            ) {
                if (voiceState.isListening) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val barCount = 16
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val baseR = size.minDimension * 0.36f
                        for (i in 0 until barCount) {
                            val angle = (i.toFloat() / barCount) * 6.283f
                            val amp = (kotlin.math.sin(wavePhase + i * 0.7f) + 1f) * 0.5f
                            val barLen = 6f + (amp * 14f) + (voiceState.rmsLevel * 18f)
                            val startX = center.x + kotlin.math.cos(angle) * baseR
                            val startY = center.y + kotlin.math.sin(angle) * baseR
                            val endX = center.x + kotlin.math.cos(angle) * (baseR + barLen)
                            val endY = center.y + kotlin.math.sin(angle) * (baseR + barLen)
                            drawLine(
                                color = ringColor.copy(alpha = 0.45f),
                                start = Offset(startX, startY),
                                end = Offset(endX, endY),
                                strokeWidth = 4f
                            )
                        }
                    }
                } else {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawRoundRect(
                            color = ringColor.copy(alpha = 0.08f),
                            topLeft = Offset(size.width * 0.14f, size.height * 0.14f),
                            size = Size(size.width * 0.72f, size.height * 0.72f),
                            cornerRadius = CornerRadius(size.width, size.height)
                        )
                    }
                }

                Surface(
                    modifier = Modifier
                        .size(88.dp)
                        .scale(orbScale)
                        .clip(CircleShape)
                        .clickable { onTapMic(preferences.continuousHandsFree) }
                        .testTag("voice_orb_button"),
                    shape = CircleShape,
                    color = orbColor
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        AnimatedContent(
                            targetState = isProcessing to voiceState.isListening,
                            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(150)) },
                            label = "orb_icon"
                        ) { (processing, listening) ->
                            if (processing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(34.dp),
                                    color = MaterialTheme.colorScheme.onTertiary,
                                    strokeWidth = 3.dp
                                )
                            } else {
                                Icon(
                                    imageVector = if (listening) Icons.Default.Mic else Icons.Default.MicOff,
                                    contentDescription = if (listening) "Listening, tap to stop" else "Tap to speak command",
                                    tint = if (listening) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    },
                                    modifier = Modifier.size(34.dp)
                                )
                            }
                        }
                    }
                }
            }

            val statusLabel = when {
                isProcessing -> "Working on it..."
                voiceState.isListening && voiceState.partialTranscript.isNotBlank() ->
                    "\"${voiceState.partialTranscript}\""
                voiceState.isListening && voiceState.isContinuousMode ->
                    "Listening — AI replies appear as subtitles"
                voiceState.isListening -> "Listening..."
                else -> "Speak or type. AI replies appear as subtitles."
            }

            AnimatedContent(
                targetState = statusLabel,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                contentAlignment = Alignment.Center,
                label = "voice_status_label"
            ) { label ->
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (voiceState.errorMessage != null) {
                Text(
                    text = voiceState.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = CrimsonBlocked
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = preferences.continuousHandsFree || voiceState.isContinuousMode,
                    onClick = { onTapMic(!voiceState.isContinuousMode) },
                    border = null,
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer
                    ),
                    label = {
                        Text(if (voiceState.isContinuousMode) "Hands-Free ON" else "Hands-Free Mode")
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Hearing,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    modifier = Modifier.testTag("hands_free_chip")
                )

                AnimatedVisibility(
                    visible = voiceState.isListening || voiceState.isSpeaking || isProcessing,
                    enter = fadeIn(tween(180)) + expandVertically(),
                    exit = fadeOut(tween(140)) + shrinkVertically()
                ) {
                    Button(
                        onClick = onStopAll,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CrimsonBlocked,
                            contentColor = Color.White
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier.testTag("emergency_stop_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Stop,
                            contentDescription = "Emergency stop",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Stop")
                    }
                }
            }
        }
    }
}

@Composable
private fun CommandInputBar(
    value: String,
    onValueChange: (String) -> Unit,
    isProcessing: Boolean,
    onSend: () -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("command_text_input"),
        placeholder = {
            Text("Try: \"Open Chrome, search space\" or \"Draw a house\"")
        },
        singleLine = true,
        shape = MaterialTheme.shapes.large,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            focusedBorderColor = Color.Transparent,
            unfocusedBorderColor = Color.Transparent
        ),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
        keyboardActions = KeyboardActions(onSend = { onSend() }),
        trailingIcon = {
            IconButton(
                onClick = onSend,
                enabled = value.isNotBlank() && !isProcessing,
                modifier = Modifier.testTag("send_command_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    contentDescription = "Send command",
                    tint = if (value.isNotBlank()) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    )
}

@Composable
private fun LastDecisionCard(feedback: LastCommandFeedback) {
    val (badgeColor, badgeIcon, badgeLabel) = when (feedback.outcome) {
        CommandOutcome.EXECUTED -> Triple(EmeraldSuccess, Icons.Default.CheckCircle, "Executed")
        CommandOutcome.IGNORED_CONVERSATION -> Triple(
            MaterialTheme.colorScheme.secondary,
            Icons.Default.Hearing,
            "Ignored Conversation"
        )
        CommandOutcome.BLOCKED_APP -> Triple(CrimsonBlocked, Icons.Default.Block, "Blocked by App Shield")
        CommandOutcome.CLARIFICATION -> Triple(AmberWarning, Icons.Outlined.Info, "Clarification")
        CommandOutcome.CANCELLED -> Triple(AmberWarning, Icons.Default.Stop, "Cancelled")
        CommandOutcome.ERROR -> Triple(CrimsonBlocked, Icons.Outlined.Info, "Error")
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("last_decision_card"),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = badgeColor.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = badgeIcon,
                            contentDescription = badgeLabel,
                            tint = badgeColor,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = badgeLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = badgeColor,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Text(
                    text = feedback.providerLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            val aiReply = feedback.spokenReply.ifBlank {
                feedback.reason.ifBlank { "Done." }
            }
            Text(
                text = aiReply,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold
            )

            Text(
                text = "You: \"${feedback.transcript}\"",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VoiceGuardsCard(
    preferences: AssistantPreferences,
    onToggleSmartFilter: (Boolean) -> Unit,
    onToggleRequireWakeWord: (Boolean) -> Unit,
    onEditWakeWord: () -> Unit,
    onToggleConfirmBeforeAction: (Boolean) -> Unit,
    onChangeVoiceLocale: (String) -> Unit
) {
    val chipColors = FilterChipDefaults.filterChipColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer
    )

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Tune,
                    contentDescription = "Voice Intelligence & Safety Controls",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Voice Intelligence & Safety",
                    style = MaterialTheme.typography.titleSmall
                )
            }

            Text(
                text = "Smart Filter detects when you are talking to someone else and ignores bystander conversation.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = preferences.smartConversationFilter,
                    onClick = { onToggleSmartFilter(!preferences.smartConversationFilter) },
                    border = null,
                    colors = chipColors,
                    label = { Text("Smart Filter") },
                    leadingIcon = {
                        Icon(Icons.Default.Hearing, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    modifier = Modifier.testTag("toggle_smart_filter")
                )

                FilterChip(
                    selected = preferences.requireWakeWord,
                    onClick = { onToggleRequireWakeWord(!preferences.requireWakeWord) },
                    border = null,
                    colors = chipColors,
                    label = { Text("Wake: \"${preferences.wakeWord}\"") },
                    leadingIcon = {
                        Icon(Icons.Default.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    modifier = Modifier.testTag("toggle_wake_word")
                )

                if (preferences.requireWakeWord) {
                    AssistChip(
                        onClick = onEditWakeWord,
                        border = null,
                        colors = AssistChipDefaults.assistChipColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        ),
                        label = { Text("Edit Wake Word") }
                    )
                }

                FilterChip(
                    selected = preferences.confirmBeforeAction,
                    onClick = { onToggleConfirmBeforeAction(!preferences.confirmBeforeAction) },
                    border = null,
                    colors = chipColors,
                    label = { Text("Confirm Actions") },
                    leadingIcon = {
                        Icon(Icons.Default.Security, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    modifier = Modifier.testTag("toggle_confirm_actions")
                )

                FilterChip(
                    selected = true,
                    onClick = {},
                    border = null,
                    colors = chipColors,
                    label = { Text("Subtitle Replies") },
                    leadingIcon = {
                        Icon(
                            Icons.Default.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    modifier = Modifier.testTag("subtitle_replies_enabled")
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Voice:",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                listOf(
                    "en-IN" to "Hinglish / IN",
                    "hi-IN" to "Hindi",
                    "en-US" to "English US"
                ).forEach { (tag, label) ->
                    FilterChip(
                        selected = preferences.voiceLocale == tag,
                        onClick = { onChangeVoiceLocale(tag) },
                        border = null,
                        colors = chipColors,
                        label = { Text(label) }
                    )
                }
            }
        }
    }
}

@Composable
private fun MemoryCard(
    memory: String,
    onClearMemory: () -> Unit
) {
    val noteCount = memory.lineSequence().count { it.isNotBlank() }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Default.ModelTraining,
                contentDescription = "AI memory",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "AI Memory",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (noteCount == 0) {
                        "No saved memory yet. Vox remembers useful past commands automatically."
                    } else {
                        "$noteCount saved memories. Vox uses them for context."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(
                onClick = onClearMemory,
                enabled = memory.isNotBlank(),
                modifier = Modifier.testTag("clear_ai_memory_button")
            ) {
                Text("Clear")
            }
        }
    }
}

@Composable
private fun WakeWordEditDialog(
    currentWord: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var text by remember { mutableStateOf(currentWord) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Set Wake Word") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "In Voice mode, Vox will only respond when your sentence includes this wake word (e.g. \"Hey Vox, open YouTube\").",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    label = { Text("Wake Word") }
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSave(text) }, enabled = text.isNotBlank()) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
