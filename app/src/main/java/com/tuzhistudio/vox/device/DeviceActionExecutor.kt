package com.tuzhistudio.vox.device

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
import android.provider.Settings
import android.view.KeyEvent
import com.tuzhistudio.vox.accessibility.DeviceControlAccessibilityService
import com.tuzhistudio.vox.accessibility.ServiceActionResult
import com.tuzhistudio.vox.accessibility.ShapePathGenerator
import com.tuzhistudio.vox.ai.AiActionStep
import kotlinx.coroutines.delay

sealed class ExecutionStepResult {
    data class Success(val description: String) : ExecutionStepResult()
    data class BlockedByShield(val appLabel: String, val reason: String) : ExecutionStepResult()
    data class NeedsAccessibility(val reason: String) : ExecutionStepResult()
    data class Failed(val reason: String) : ExecutionStepResult()
}

class DeviceActionExecutor(private val context: Context) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private var isTorchOn = false

    init {
        runCatching {
            cameraManager.registerTorchCallback(
                object : CameraManager.TorchCallback() {
                    override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                        isTorchOn = enabled
                    }
                },
                Handler(Looper.getMainLooper())
            )
        }
    }

    suspend fun executeStep(
        step: AiActionStep,
        installedApps: List<InstalledAppInfo>,
        disabledPackages: Set<String>
    ): ExecutionStepResult {
        return when (step.type.uppercase()) {
            "LAUNCH_APP" -> launchApp(step.target, installedApps, disabledPackages)
            "CLOSE_APP" -> closeApp(step.target, installedApps, disabledPackages)
            "CLICK_TEXT" -> withAccessibility { service ->
                mapServiceResult(service.clickByText(step.target, disabledPackages))
            }
            "TAP_AT" -> withAccessibility { service ->
                val coords = parseCoords(step.target, count = 2)
                    ?: return@withAccessibility ExecutionStepResult.Failed("Invalid TAP_AT coordinates: ${step.target}")
                mapServiceResult(service.tapAtNormalized(coords[0], coords[1], disabledPackages))
            }
            "LONG_PRESS" -> withAccessibility { service ->
                mapServiceResult(service.longPress(step.target, disabledPackages))
            }
            "TYPE_TEXT" -> withAccessibility { service ->
                mapServiceResult(service.typeText(step.target, step.value, disabledPackages))
            }
            "SCROLL" -> withAccessibility { service ->
                mapServiceResult(service.scrollDirection(step.target, disabledPackages))
            }
            "SWIPE" -> withAccessibility { service ->
                val coords = parseCoords(step.target, count = 4)
                    ?: return@withAccessibility ExecutionStepResult.Failed("Invalid SWIPE coordinates: ${step.target}")
                val duration = step.value.toLongOrNull() ?: 350L
                mapServiceResult(
                    service.swipeNormalized(coords[0], coords[1], coords[2], coords[3], duration, disabledPackages)
                )
            }
            "DRAW_SHAPE" -> withAccessibility { service ->
                val params = parseCoords(step.value, count = 3)
                val cx = params?.getOrNull(0) ?: 500f
                val cy = params?.getOrNull(1) ?: 520f
                val size = params?.getOrNull(2) ?: 220f
                val strokes = ShapePathGenerator.generateShapeStrokes(step.target, cx, cy, size)
                mapServiceResult(
                    service.drawPolylinesNormalized(strokes, step.target.lowercase(), disabledPackages)
                )
            }
            "DRAW_STROKES" -> withAccessibility { service ->
                val label = step.target.ifBlank { "custom drawing" }
                mapServiceResult(service.drawPolylinesNormalized(step.strokes, label, disabledPackages))
            }
            "GLOBAL_ACTION" -> withAccessibility { service ->
                mapServiceResult(service.executeGlobalAction(step.target))
            }
            "SET_VOLUME" -> adjustVolume(step.target, step.value)
            "MEDIA_CONTROL" -> dispatchMedia(step.target)
            "FLASHLIGHT" -> toggleFlashlight(step.target)
            "OPEN_URL" -> openUrl(step.target)
            "WEB_SEARCH" -> webSearch(step.target)
            "DIAL_NUMBER" -> dialNumber(step.target)
            "SET_ALARM" -> setAlarm(step.target, step.value)
            "OPEN_SETTINGS" -> openSettings(step.target)
            "WAIT" -> {
                val ms = step.target.toLongOrNull()?.coerceIn(200L, 3000L) ?: 800L
                delay(ms)
                ExecutionStepResult.Success("Waited ${ms}ms")
            }
            else -> ExecutionStepResult.Failed("Unsupported action: ${step.type}")
        }
    }

    private fun launchApp(
        target: String,
        installedApps: List<InstalledAppInfo>,
        disabledPackages: Set<String>
    ): ExecutionStepResult {
        val matched = findAppMatch(target, installedApps)
            ?: return ExecutionStepResult.Failed("App \"${target.trim()}\" not found on device")

        if (matched.packageName in disabledPackages) {
            return ExecutionStepResult.BlockedByShield(
                appLabel = matched.appName,
                reason = "${matched.appName} is disabled in App Shield"
            )
        }

        val launchIntent = context.packageManager.getLaunchIntentForPackage(matched.packageName)
            ?: return ExecutionStepResult.Failed("${matched.appName} cannot be launched")

        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(launchIntent)
            ExecutionStepResult.Success("Opened ${matched.appName}")
        } catch (e: Exception) {
            ExecutionStepResult.Failed("Could not open ${matched.appName}: ${e.localizedMessage}")
        }
    }

    private suspend fun closeApp(
        target: String,
        installedApps: List<InstalledAppInfo>,
        disabledPackages: Set<String>
    ): ExecutionStepResult {
        val clean = target.trim()
        if (clean.isNotEmpty() && !clean.equals("CURRENT", ignoreCase = true)) {
            val matched = findAppMatch(clean, installedApps)
            if (matched != null && matched.packageName in disabledPackages) {
                return ExecutionStepResult.BlockedByShield(
                    appLabel = matched.appName,
                    reason = "${matched.appName} is protected by App Shield"
                )
            }
        }
        return withAccessibility { service ->
            mapServiceResult(service.closeAppViaRecents(clean, disabledPackages))
        }
    }

    private fun findAppMatch(target: String, installedApps: List<InstalledAppInfo>): InstalledAppInfo? {
        val query = target.trim()
        if (query.isEmpty()) return null
        return installedApps.firstOrNull { it.packageName.equals(query, ignoreCase = true) }
            ?: installedApps.firstOrNull { it.appName.equals(query, ignoreCase = true) }
            ?: installedApps.firstOrNull { it.appName.contains(query, ignoreCase = true) }
            ?: installedApps.firstOrNull { it.packageName.contains(query, ignoreCase = true) }
    }

    private fun parseCoords(raw: String, count: Int): List<Float>? {
        val nums = raw.split(",").mapNotNull { it.trim().toFloatOrNull() }
        return if (nums.size >= count) nums else null
    }

    private fun adjustVolume(streamTarget: String, valueStr: String): ExecutionStepResult {
        val stream = when (streamTarget.uppercase()) {
            "RING" -> AudioManager.STREAM_RING
            "ALARM" -> AudioManager.STREAM_ALARM
            else -> AudioManager.STREAM_MUSIC
        }
        val maxVol = audioManager.getStreamMaxVolume(stream)
        val currentVol = audioManager.getStreamVolume(stream)
        val normalizedVal = valueStr.trim().uppercase()

        val newVol = when (normalizedVal) {
            "UP", "INCREASE" -> (currentVol + (maxVol / 5).coerceAtLeast(1)).coerceAtMost(maxVol)
            "DOWN", "DECREASE" -> (currentVol - (maxVol / 5).coerceAtLeast(1)).coerceAtLeast(0)
            "MUTE" -> 0
            "MAX" -> maxVol
            else -> {
                val pct = normalizedVal.removeSuffix("%").toIntOrNull()
                if (pct != null) {
                    ((pct.coerceIn(0, 100) / 100f) * maxVol).toInt()
                } else {
                    return ExecutionStepResult.Failed("Invalid volume level: $valueStr")
                }
            }
        }
        return try {
            audioManager.setStreamVolume(stream, newVol, AudioManager.FLAG_SHOW_UI)
            ExecutionStepResult.Success("Set ${streamTarget.lowercase().ifEmpty { "media" }} volume to $newVol/$maxVol")
        } catch (_: SecurityException) {
            ExecutionStepResult.Failed("Do Not Disturb restricts changing ring volume")
        }
    }

    private fun dispatchMedia(command: String): ExecutionStepResult {
        val keyCode = when (command.uppercase()) {
            "PLAY_PAUSE", "PLAY", "PAUSE" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            "NEXT" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "PREVIOUS", "PREV" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "STOP" -> KeyEvent.KEYCODE_MEDIA_STOP
            else -> return ExecutionStepResult.Failed("Unknown media command: $command")
        }
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        return ExecutionStepResult.Success("Media: ${command.lowercase().replace('_', ' ')}")
    }

    private fun toggleFlashlight(mode: String): ExecutionStepResult {
        return try {
            val cameraId = cameraManager.cameraIdList.firstOrNull { id ->
                val chars = cameraManager.getCameraCharacteristics(id)
                chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return ExecutionStepResult.Failed("No camera flash hardware found")

            val targetState = when (mode.uppercase()) {
                "ON" -> true
                "OFF" -> false
                else -> !isTorchOn
            }
            cameraManager.setTorchMode(cameraId, targetState)
            isTorchOn = targetState
            ExecutionStepResult.Success("Flashlight turned ${if (targetState) "ON" else "OFF"}")
        } catch (e: Exception) {
            ExecutionStepResult.Failed("Flashlight error: ${e.localizedMessage}")
        }
    }

    private fun openUrl(rawUrl: String): ExecutionStepResult {
        val url = rawUrl.trim()
        val parsed = runCatching { Uri.parse(url) }.getOrNull()
        val scheme = parsed?.scheme?.lowercase()
        if (parsed == null || (scheme != "https" && scheme != "http")) {
            return ExecutionStepResult.Failed("Blocked unsafe URL scheme")
        }
        val intent = Intent(Intent.ACTION_VIEW, parsed).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            ExecutionStepResult.Success("Opened URL")
        }.getOrElse {
            ExecutionStepResult.Failed("No browser available to open URL")
        }
    }

    private fun webSearch(query: String): ExecutionStepResult {
        val clean = query.trim()
        if (clean.isEmpty()) return ExecutionStepResult.Failed("Search query is empty")
        val uri = Uri.parse("https://www.google.com/search?q=${Uri.encode(clean)}")
        val intent = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            ExecutionStepResult.Success("Searched \"$clean\"")
        }.getOrElse {
            ExecutionStepResult.Failed("Could not launch web search")
        }
    }

    private fun dialNumber(number: String): ExecutionStepResult {
        val clean = number.trim().filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
        if (clean.isEmpty()) return ExecutionStepResult.Failed("Invalid phone number")
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$clean"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            ExecutionStepResult.Success("Opened dialer for $clean")
        }.getOrElse {
            ExecutionStepResult.Failed("No dialer app available")
        }
    }

    private fun setAlarm(timeStr: String, label: String): ExecutionStepResult {
        val parts = timeStr.trim().split(":")
        val hour = parts.getOrNull(0)?.toIntOrNull()
        val minute = parts.getOrNull(1)?.toIntOrNull()
        if (hour == null || minute == null || hour !in 0..23 || minute !in 0..59) {
            return ExecutionStepResult.Failed("Invalid alarm time \"$timeStr\" (expected HH:MM)")
        }
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            if (label.isNotBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            ExecutionStepResult.Success("Alarm set for %02d:%02d".format(hour, minute))
        }.getOrElse {
            ExecutionStepResult.Failed("No clock app available to set alarm")
        }
    }

    private fun openSettings(panel: String): ExecutionStepResult {
        val action = when (panel.uppercase()) {
            "WIFI" -> Settings.ACTION_WIFI_SETTINGS
            "BLUETOOTH" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "DISPLAY" -> Settings.ACTION_DISPLAY_SETTINGS
            "SOUND" -> Settings.ACTION_SOUND_SETTINGS
            "BATTERY" -> Settings.ACTION_BATTERY_SAVER_SETTINGS
            "ACCESSIBILITY" -> Settings.ACTION_ACCESSIBILITY_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            ExecutionStepResult.Success("Opened ${panel.lowercase().ifEmpty { "device" }} settings")
        }.getOrElse {
            ExecutionStepResult.Failed("Could not open settings")
        }
    }

    private suspend fun withAccessibility(
        block: suspend (DeviceControlAccessibilityService) -> ExecutionStepResult
    ): ExecutionStepResult {
        val service = DeviceControlAccessibilityService.instance
            ?: return ExecutionStepResult.NeedsAccessibility(
                "Enable VoxPilot Accessibility Service to control apps, scroll, close apps, or draw."
            )
        return block(service)
    }

    private fun mapServiceResult(result: ServiceActionResult): ExecutionStepResult {
        return when (result) {
            is ServiceActionResult.Success -> ExecutionStepResult.Success(result.message)
            is ServiceActionResult.Blocked -> ExecutionStepResult.BlockedByShield(result.packageName, result.message)
            is ServiceActionResult.Failed -> ExecutionStepResult.Failed(result.message)
        }
    }
}
