package com.tuzhistudio.vox

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.ModelTraining
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.ModelTraining
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.tuzhistudio.vox.ui.MainViewModel
import com.tuzhistudio.vox.ui.screens.ActivityLogScreen
import com.tuzhistudio.vox.ui.screens.AppShieldScreen
import com.tuzhistudio.vox.ui.screens.CommandScreen
import com.tuzhistudio.vox.ui.screens.ProvidersScreen
import com.tuzhistudio.vox.ui.theme.JetBrainsMonoFontFamily
import com.tuzhistudio.vox.ui.theme.VoxPilotTheme

private const val ROUTE_COMMAND = "command"
private const val ROUTE_PROVIDERS = "providers"
private const val ROUTE_SHIELD = "shield"
private const val ROUTE_LOGS = "logs"

private data class NavTab(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val navTabs = listOf(
    NavTab(ROUTE_COMMAND, R.string.nav_command, Icons.Filled.Mic, Icons.Outlined.Mic),
    NavTab(ROUTE_PROVIDERS, R.string.nav_providers, Icons.Filled.ModelTraining, Icons.Outlined.ModelTraining),
    NavTab(ROUTE_SHIELD, R.string.nav_shield, Icons.Filled.Shield, Icons.Outlined.Shield),
    NavTab(ROUTE_LOGS, R.string.nav_logs, Icons.Filled.History, Icons.Outlined.History)
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContent {
            VoxPilotTheme {
                VoxPilotAppShell()
            }
        }
    }
}

@Composable
fun VoxPilotAppShell(viewModel: MainViewModel = viewModel()) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination

    val providers by viewModel.providers.collectAsStateWithLifecycle()
    val activeProvider by viewModel.activeProvider.collectAsStateWithLifecycle()
    val disabledPackages by viewModel.disabledPackages.collectAsStateWithLifecycle()
    val installedApps by viewModel.installedApps.collectAsStateWithLifecycle()
    val isLoadingApps by viewModel.isLoadingApps.collectAsStateWithLifecycle()
    val commandLogs by viewModel.commandLogs.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val isAccessibilityEnabled by viewModel.isAccessibilityEnabled.collectAsStateWithLifecycle()
    val isProcessing by viewModel.isProcessing.collectAsStateWithLifecycle()
    val liveStepText by viewModel.liveStepText.collectAsStateWithLifecycle()
    val backgroundModeEnabled by viewModel.backgroundModeEnabled.collectAsStateWithLifecycle()
    val voiceState by viewModel.voiceState.collectAsStateWithLifecycle()
    val lastFeedback by viewModel.lastFeedback.collectAsStateWithLifecycle()
    val pendingConfirmation by viewModel.pendingConfirmation.collectAsStateWithLifecycle()
    val providerTestState by viewModel.providerTestState.collectAsStateWithLifecycle()

    var pendingContinuousMode by remember { mutableStateOf(false) }
    var pendingBackgroundToggle by remember { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.toggleBackgroundVoiceMode()
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            if (pendingBackgroundToggle) {
                pendingBackgroundToggle = false
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    viewModel.toggleBackgroundVoiceMode()
                }
            } else {
                viewModel.toggleVoiceListening(pendingContinuousMode)
            }
        } else {
            pendingBackgroundToggle = false
            Toast.makeText(
                context,
                "Microphone permission is required for voice commands.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    fun requestMicAndListen(continuous: Boolean) {
        pendingBackgroundToggle = false
        pendingContinuousMode = continuous
        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPerm) {
            viewModel.toggleVoiceListening(continuous)
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    fun requestPermissionsAndToggleBackground() {
        if (backgroundModeEnabled) {
            viewModel.toggleBackgroundVoiceMode()
            return
        }
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            pendingBackgroundToggle = true
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.toggleBackgroundVoiceMode()
        }
    }

    fun navigateTab(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                if (!useNavRail) {
                    NavigationBar(
                        windowInsets = WindowInsets.navigationBars,
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp
                    ) {
                        navTabs.forEach { tab ->
                            val selected = currentDestination?.hierarchy?.any { it.route == tab.route } == true
                            val label = stringResource(id = tab.labelRes)
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTab(tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = label
                                    )
                                },
                                label = { Text(label) },
                                modifier = Modifier.testTag("nav_${tab.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavRail) {
                    NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                        navTabs.forEach { tab ->
                            val selected = currentDestination?.hierarchy?.any { it.route == tab.route } == true
                            val label = stringResource(id = tab.labelRes)
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTab(tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = label
                                    )
                                },
                                label = { Text(label) },
                                modifier = Modifier.testTag("rail_${tab.route}")
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    NavHost(
                        navController = navController,
                        startDestination = ROUTE_COMMAND,
                        enterTransition = {
                            fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 24 }
                        },
                        exitTransition = { fadeOut(tween(150)) }
                    ) {
                        composable(ROUTE_COMMAND) {
                            CommandScreen(
                                activeProvider = activeProvider,
                                disabledCount = disabledPackages.size,
                                isAccessibilityEnabled = isAccessibilityEnabled,
                                isProcessing = isProcessing,
                                liveStepText = liveStepText,
                                backgroundModeEnabled = backgroundModeEnabled,
                                voiceState = voiceState,
                                preferences = preferences,
                                lastFeedback = lastFeedback,
                                onTapMic = { continuous -> requestMicAndListen(continuous) },
                                onToggleBackgroundMode = { requestPermissionsAndToggleBackground() },
                                onStopAll = { viewModel.stopAllActivity() },
                                onSubmitTextCommand = { viewModel.submitTranscript(it, fromVoice = false) },
                                onOpenAccessibilitySettings = { viewModel.openAccessibilitySettings() },
                                onNavigateToProviders = { navigateTab(ROUTE_PROVIDERS) },
                                onNavigateToShield = { navigateTab(ROUTE_SHIELD) },
                                onToggleSmartFilter = { viewModel.setSmartFilter(it) },
                                onToggleRequireWakeWord = { viewModel.setRequireWakeWord(it) },
                                onUpdateWakeWord = { viewModel.setWakeWord(it) },
                                onToggleConfirmBeforeAction = { viewModel.setConfirmBeforeAction(it) },
                                onToggleSpeakResponses = { viewModel.setSpeakResponses(it) },
                                onChangeVoiceLocale = { viewModel.setVoiceLocale(it) }
                            )
                        }
                        composable(ROUTE_PROVIDERS) {
                            ProvidersScreen(
                                providers = providers,
                                testState = providerTestState,
                                onSaveProvider = { id, name, fmt, url, key, model, active ->
                                    viewModel.saveProvider(id, name, fmt, url, key, model, active)
                                },
                                onActivateProvider = { viewModel.activateProvider(it) },
                                onDeleteProvider = { viewModel.deleteProvider(it) },
                                onTestProvider = { viewModel.testProvider(it) },
                                onFetchModels = { viewModel.fetchModels(it) },
                                onChangeModel = { provider, model ->
                                    viewModel.saveProvider(
                                        id = provider.id,
                                        name = provider.name,
                                        format = provider.format,
                                        baseUrl = provider.baseUrl,
                                        apiKey = provider.apiKey,
                                        modelId = model,
                                        makeActive = provider.isActive
                                    )
                                }
                            )
                        }
                        composable(ROUTE_SHIELD) {
                            AppShieldScreen(
                                installedApps = installedApps,
                                disabledPackages = disabledPackages,
                                isLoadingApps = isLoadingApps,
                                loadAppIcon = { pkg -> viewModel.loadAppIcon(pkg) },
                                onToggleAppDisabled = { app, disabled ->
                                    viewModel.setAppDisabled(app, disabled)
                                },
                                onProtectSensitiveApps = { viewModel.protectSensitiveApps() },
                                onAllowAllApps = { viewModel.allowAllApps() },
                                onRefreshApps = { viewModel.refreshInstalledApps() }
                            )
                        }
                        composable(ROUTE_LOGS) {
                            ActivityLogScreen(
                                logs = commandLogs,
                                onClearLogs = { viewModel.clearLogs() }
                            )
                        }
                    }
                }
            }
        }
    }

    val confirmation = pendingConfirmation
    if (confirmation != null) {
        AlertDialog(
            onDismissRequest = { viewModel.rejectPendingConfirmation() },
            title = { Text("Confirm AI Actions") },
            text = {
                Column {
                    Text(
                        text = "Command: \"${confirmation.transcript}\"",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = "Planned steps:",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
                    )
                    confirmation.decision.actions.forEach { step ->
                        val detail = listOf(step.target, step.value)
                            .filter { it.isNotBlank() }
                            .joinToString(" • ")
                        Text(
                            text = "• ${step.type}${if (detail.isNotBlank()) " ($detail)" else ""}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.approvePendingConfirmation() },
                    modifier = Modifier.testTag("confirm_action_approve")
                ) {
                    Text("Execute")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { viewModel.rejectPendingConfirmation() },
                    modifier = Modifier.testTag("confirm_action_cancel")
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}
