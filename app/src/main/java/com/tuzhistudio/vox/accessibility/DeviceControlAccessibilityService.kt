package com.tuzhistudio.vox.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.tuzhistudio.vox.VoxPilotApplication
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

data class ScreenSnapshot(
    val packageName: String?,
    val isProtected: Boolean,
    val summary: String
)

sealed class ServiceActionResult {
    data class Success(val message: String) : ServiceActionResult()
    data class Blocked(val packageName: String, val message: String) : ServiceActionResult()
    data class Failed(val message: String) : ServiceActionResult()
}

class DeviceControlAccessibilityService : AccessibilityService() {

    private var hudOverlay: LiveHudOverlayManager? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isConnected.value = true
        hudOverlay = LiveHudOverlayManager(this) {
            (application as? VoxPilotApplication)?.agentController?.stopAllActivity()
        }.also { it.attach() }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString()
            if (!pkg.isNullOrBlank()) {
                _foregroundPackage.value = pkg
            }
        }
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        _isConnected.value = false
        hudOverlay?.detach()
        hudOverlay = null
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        super.onDestroy()
        _isConnected.value = false
        hudOverlay?.detach()
        hudOverlay = null
        if (instance === this) instance = null
    }

    fun updateLiveHud(
        title: String,
        subtitle: String,
        tone: HudTone,
        showStop: Boolean,
        autoHideMs: Long? = null
    ) {
        hudOverlay?.updateStatus(title, subtitle, tone, showStop, autoHideMs)
    }

    fun hideLiveHud() {
        hudOverlay?.hideHud()
    }

    fun captureScreenSnapshot(disabledPackages: Set<String>): ScreenSnapshot {
        val root = rootInActiveWindow ?: return ScreenSnapshot(_foregroundPackage.value, false, "")
        val pkg = root.packageName?.toString() ?: _foregroundPackage.value
        if (pkg != null && pkg in disabledPackages) {
            return ScreenSnapshot(packageName = pkg, isProtected = true, summary = "")
        }
        val items = mutableListOf<String>()
        val dm = resources.displayMetrics
        val screenW = dm.widthPixels.toFloat().coerceAtLeast(1f)
        val screenH = dm.heightPixels.toFloat().coerceAtLeast(1f)
        collectReadableNodes(root, items, screenW, screenH, maxItems = 28)
        return ScreenSnapshot(
            packageName = pkg,
            isProtected = false,
            summary = items.joinToString("\n").take(3600)
        )
    }

    private fun collectReadableNodes(
        node: AccessibilityNodeInfo?,
        out: MutableList<String>,
        screenW: Float,
        screenH: Float,
        maxItems: Int,
        depth: Int = 0
    ) {
        if (node == null || out.size >= maxItems || depth > 14) return
        val text = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val label = text.ifEmpty { desc }
        if (label.isNotEmpty() && (node.isClickable || node.isEditable || label.length <= 50)) {
            val rect = Rect()
            node.getBoundsInScreen(rect)
            val cx = ((rect.exactCenterX() / screenW) * 1000f).toInt().coerceIn(0, 1000)
            val cy = ((rect.exactCenterY() / screenH) * 1000f).toInt().coerceIn(0, 1000)
            val role = when {
                node.isEditable -> "[INPUT]"
                node.isClickable -> "[BTN]"
                else -> "[TEXT]"
            }
            val tag = "$role \"${label.take(45)}\" @($cx,$cy)"
            if (!out.contains(tag)) out.add(tag)
        }
        for (i in 0 until node.childCount) {
            if (out.size >= maxItems) break
            collectReadableNodes(node.getChild(i), out, screenW, screenH, maxItems, depth + 1)
        }
    }

    suspend fun clickByText(query: String, disabledPackages: Set<String>): ServiceActionResult {
        val root = rootInActiveWindow
            ?: return ServiceActionResult.Failed("No active window available")
        val pkg = root.packageName?.toString()
        if (pkg != null && pkg in disabledPackages) {
            return ServiceActionResult.Blocked(pkg, "App Shield blocked interaction inside $pkg")
        }
        val target = query.trim()
        if (target.isEmpty()) return ServiceActionResult.Failed("No target text specified")

        val match = findNodeByQueryBfs(root, target)
            ?: return ServiceActionResult.Failed("Could not find \"$target\" on screen")

        val rect = Rect()
        match.getBoundsInScreen(rect)
        if (!rect.isEmpty) {
            hudOverlay?.showTapHighlight(rect.exactCenterX(), rect.exactCenterY())
        }

        var clickable: AccessibilityNodeInfo? = match
        while (clickable != null && !clickable.isClickable) {
            clickable = clickable.parent
        }
        if (clickable != null && clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return ServiceActionResult.Success("Tapped \"$target\"")
        }

        if (!rect.isEmpty) {
            val tapped = dispatchTapPixels(rect.exactCenterX(), rect.exactCenterY(), durationMs = 70L)
            if (tapped) return ServiceActionResult.Success("Tapped \"$target\"")
        }
        return ServiceActionResult.Failed("Element \"$target\" is not clickable")
    }

    suspend fun tapAtNormalized(
        xNorm: Float,
        yNorm: Float,
        disabledPackages: Set<String>
    ): ServiceActionResult {
        val pkg = rootInActiveWindow?.packageName?.toString() ?: _foregroundPackage.value
        if (pkg != null && pkg in disabledPackages) {
            return ServiceActionResult.Blocked(pkg, "App Shield blocked tap inside $pkg")
        }
        val (px, py) = normToPixels(xNorm, yNorm)
        hudOverlay?.showTapHighlight(px, py, isLongPress = false)
        val ok = dispatchTapPixels(px, py, durationMs = 70L)
        return if (ok) {
            ServiceActionResult.Success("Tapped (${xNorm.toInt()}, ${yNorm.toInt()})")
        } else {
            ServiceActionResult.Failed("Tap gesture failed")
        }
    }

    suspend fun longPress(
        target: String,
        disabledPackages: Set<String>
    ): ServiceActionResult {
        val root = rootInActiveWindow
        val pkg = root?.packageName?.toString() ?: _foregroundPackage.value
        if (pkg != null && pkg in disabledPackages) {
            return ServiceActionResult.Blocked(pkg, "App Shield blocked long press inside $pkg")
        }

        val coords = parseTwoCoords(target)
        val (px, py) = if (coords != null) {
            normToPixels(coords.first, coords.second)
        } else {
            val allNodes = mutableListOf<AccessibilityNodeInfo>()
            flattenNodes(root, allNodes)
            val match = allNodes.firstOrNull {
                it.text?.toString()?.contains(target, ignoreCase = true) == true ||
                    it.contentDescription?.toString()?.contains(target, ignoreCase = true) == true
            } ?: return ServiceActionResult.Failed("Could not find \"$target\" to long-press")
            val rect = Rect()
            match.getBoundsInScreen(rect)
            rect.exactCenterX() to rect.exactCenterY()
        }

        hudOverlay?.showTapHighlight(px, py, isLongPress = true)
        val ok = dispatchTapPixels(px, py, durationMs = 650L)
        return if (ok) {
            ServiceActionResult.Success("Long-pressed $target")
        } else {
            ServiceActionResult.Failed("Long press gesture failed")
        }
    }

    fun typeText(fieldHint: String, textToType: String, disabledPackages: Set<String>): ServiceActionResult {
        val root = rootInActiveWindow
            ?: return ServiceActionResult.Failed("No active window available")
        val pkg = root.packageName?.toString()
        if (pkg != null && pkg in disabledPackages) {
            return ServiceActionResult.Blocked(pkg, "App Shield blocked typing inside $pkg")
        }

        val allNodes = mutableListOf<AccessibilityNodeInfo>()
        flattenNodes(root, allNodes)
        val editables = allNodes.filter { it.isEditable }
        if (editables.isEmpty()) {
            return ServiceActionResult.Failed("No text input field found on screen")
        }

        val hintLower = fieldHint.trim().lowercase()
        val targetNode = if (hintLower.isNotEmpty()) {
            editables.firstOrNull { node ->
                val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    node.hintText?.toString().orEmpty()
                } else ""
                val text = node.text?.toString().orEmpty()
                val desc = node.contentDescription?.toString().orEmpty()
                hint.lowercase().contains(hintLower) ||
                    text.lowercase().contains(hintLower) ||
                    desc.lowercase().contains(hintLower)
            } ?: editables.firstOrNull { it.isFocused } ?: editables.first()
        } else {
            editables.firstOrNull { it.isFocused } ?: editables.first()
        }

        val rect = Rect()
        targetNode.getBoundsInScreen(rect)
        if (!rect.isEmpty) {
            hudOverlay?.showTapHighlight(rect.exactCenterX(), rect.exactCenterY())
        }

        targetNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, textToType)
        }
        val ok = targetNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        return if (ok) {
            ServiceActionResult.Success("Typed \"$textToType\"")
        } else {
            ServiceActionResult.Failed("Failed to enter text into field")
        }
    }

    suspend fun scrollDirection(direction: String, disabledPackages: Set<String>): ServiceActionResult {
        val pkg = rootInActiveWindow?.packageName?.toString() ?: _foregroundPackage.value
        if (pkg != null && pkg in disabledPackages) {
            return ServiceActionResult.Blocked(pkg, "App Shield blocked scrolling inside $pkg")
        }

        val (x1, y1, x2, y2) = when (direction.uppercase()) {
            "UP" -> listOf(500f, 300f, 500f, 760f)
            "LEFT" -> listOf(200f, 500f, 840f, 500f)
            "RIGHT" -> listOf(840f, 500f, 200f, 500f)
            else -> listOf(500f, 760f, 500f, 260f) // DOWN
        }
        return swipeNormalized(x1, y1, x2, y2, 320L, disabledPackages, label = "Scrolled ${direction.lowercase()}")
    }

    suspend fun swipeNormalized(
        x1Norm: Float,
        y1Norm: Float,
        x2Norm: Float,
        y2Norm: Float,
        durationMs: Long,
        disabledPackages: Set<String>,
        label: String? = null
    ): ServiceActionResult {
        val pkg = rootInActiveWindow?.packageName?.toString() ?: _foregroundPackage.value
        if (pkg != null && pkg in disabledPackages) {
            return ServiceActionResult.Blocked(pkg, "App Shield blocked swipe inside $pkg")
        }
        val p1 = normToPixels(x1Norm, y1Norm)
        val p2 = normToPixels(x2Norm, y2Norm)
        val safeDuration = durationMs.coerceIn(120L, 2000L)
        hudOverlay?.showStrokeTrail(listOf(p1, p2), safeDuration)
        val path = Path().apply {
            moveTo(p1.first, p1.second)
            lineTo(p2.first, p2.second)
        }
        val ok = dispatchStrokePath(path, safeDuration)
        return if (ok) {
            ServiceActionResult.Success(label ?: "Swiped screen")
        } else {
            ServiceActionResult.Failed("Swipe gesture failed")
        }
    }

    suspend fun drawPolylinesNormalized(
        strokes: List<List<Pair<Float, Float>>>,
        description: String,
        disabledPackages: Set<String>
    ): ServiceActionResult {
        if (strokes.isEmpty()) return ServiceActionResult.Failed("No drawing strokes provided")
        for ((index, stroke) in strokes.withIndex()) {
            val pkg = rootInActiveWindow?.packageName?.toString() ?: _foregroundPackage.value
            if (pkg != null && pkg in disabledPackages) {
                return ServiceActionResult.Blocked(pkg, "App Shield blocked drawing inside $pkg")
            }
            if (stroke.size < 2) continue

            val pixelPoints = stroke.map { (xn, yn) -> normToPixels(xn, yn) }
            val duration = (pixelPoints.size * 32L).coerceIn(280L, 1600L)
            hudOverlay?.showStrokeTrail(pixelPoints, duration)

            val path = Path().apply {
                moveTo(pixelPoints.first().first, pixelPoints.first().second)
                for (i in 1 until pixelPoints.size) {
                    lineTo(pixelPoints[i].first, pixelPoints[i].second)
                }
            }
            val ok = dispatchStrokePath(path, duration)
            if (!ok) {
                return ServiceActionResult.Failed("Drawing interrupted at stroke ${index + 1}")
            }
            delay(90)
        }
        return ServiceActionResult.Success("Drew $description (${strokes.size} strokes)")
    }

    suspend fun closeAppViaRecents(
        targetQuery: String,
        disabledPackages: Set<String>
    ): ServiceActionResult {
        val currentPkg = rootInActiveWindow?.packageName?.toString() ?: _foregroundPackage.value
        if (targetQuery.equals("CURRENT", ignoreCase = true) &&
            currentPkg != null &&
            currentPkg in disabledPackages
        ) {
            return ServiceActionResult.Blocked(currentPkg, "App Shield prevents closing $currentPkg")
        }

        val openedRecents = performGlobalAction(GLOBAL_ACTION_RECENTS)
        if (!openedRecents) return ServiceActionResult.Failed("Could not open Recents screen")
        delay(650)

        // Swipe up the frontmost task card like a human closing an app
        val p1 = normToPixels(500f, 620f)
        val p2 = normToPixels(500f, 110f)
        hudOverlay?.showStrokeTrail(listOf(p1, p2), 280L)
        val path = Path().apply {
            moveTo(p1.first, p1.second)
            lineTo(p2.first, p2.second)
        }
        dispatchStrokePath(path, 280L)
        delay(400)
        performGlobalAction(GLOBAL_ACTION_HOME)
        val label = if (targetQuery.isBlank() || targetQuery.equals("CURRENT", ignoreCase = true)) {
            "Closed active app"
        } else {
            "Closed $targetQuery from Recents"
        }
        return ServiceActionResult.Success(label)
    }

    fun executeGlobalAction(actionName: String): ServiceActionResult {
        val code = when (actionName.uppercase()) {
            "HOME" -> GLOBAL_ACTION_HOME
            "BACK" -> GLOBAL_ACTION_BACK
            "RECENTS" -> GLOBAL_ACTION_RECENTS
            "NOTIFICATIONS" -> GLOBAL_ACTION_NOTIFICATIONS
            "QUICK_SETTINGS" -> GLOBAL_ACTION_QUICK_SETTINGS
            "LOCK_SCREEN" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) GLOBAL_ACTION_LOCK_SCREEN else -1
            "SCREENSHOT" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) GLOBAL_ACTION_TAKE_SCREENSHOT else -1
            else -> -1
        }
        if (code == -1) {
            return ServiceActionResult.Failed("Unsupported global action: $actionName")
        }
        val ok = performGlobalAction(code)
        return if (ok) {
            ServiceActionResult.Success("Executed $actionName")
        } else {
            ServiceActionResult.Failed("Global action $actionName failed")
        }
    }

    private fun normToPixels(xNorm: Float, yNorm: Float): Pair<Float, Float> {
        val dm = resources.displayMetrics
        val x = (xNorm.coerceIn(0f, 1000f) / 1000f) * dm.widthPixels.toFloat()
        val y = (yNorm.coerceIn(0f, 1000f) / 1000f) * dm.heightPixels.toFloat()
        return x to y
    }

    private fun parseTwoCoords(text: String): Pair<Float, Float>? {
        val parts = text.split(",").mapNotNull { it.trim().toFloatOrNull() }
        return if (parts.size >= 2) parts[0] to parts[1] else null
    }

    private suspend fun dispatchTapPixels(x: Float, y: Float, durationMs: Long): Boolean {
        val path = Path().apply { moveTo(x, y) }
        return dispatchStrokePath(path, durationMs)
    }

    private suspend fun dispatchStrokePath(path: Path, durationMs: Long): Boolean {
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs))
            .build()
        return suspendCancellableCoroutine { cont ->
            val dispatched = dispatchGesture(
                gesture,
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(true)
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(false)
                    }
                },
                null
            )
            if (!dispatched && cont.isActive) {
                cont.resume(false)
            }
        }
    }

    private fun findNodeByQueryBfs(root: AccessibilityNodeInfo, target: String): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var partialMatch: AccessibilityNodeInfo? = null
        var visited = 0
        while (queue.isNotEmpty() && visited < 220) {
            val node = queue.removeFirst()
            visited++
            val t = node.text?.toString()?.trim()
            val d = node.contentDescription?.toString()?.trim()
            if (t.equals(target, ignoreCase = true) || d.equals(target, ignoreCase = true)) {
                return node
            }
            if (partialMatch == null &&
                (t?.contains(target, ignoreCase = true) == true || d?.contains(target, ignoreCase = true) == true)
            ) {
                partialMatch = node
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return partialMatch
    }

    private fun flattenNodes(node: AccessibilityNodeInfo?, out: MutableList<AccessibilityNodeInfo>) {
        if (node == null || out.size > 220) return
        out.add(node)
        for (i in 0 until node.childCount) {
            flattenNodes(node.getChild(i), out)
        }
    }

    companion object {
        @Volatile
        var instance: DeviceControlAccessibilityService? = null
            private set

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _foregroundPackage = MutableStateFlow<String?>(null)
        val foregroundPackage: StateFlow<String?> = _foregroundPackage.asStateFlow()
    }
}
