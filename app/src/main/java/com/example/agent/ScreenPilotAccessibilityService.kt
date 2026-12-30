package com.example.agent

import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import android.os.Environment
import android.net.Uri
import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.math.max

private const val TAG = "ScreenPilotA11y"
private const val MAX_CAPTURED_NODES = 180
private const val MAX_SCREENSHOT_WIDTH = 720

class ScreenPilotAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var overlayController: AgentOverlayController? = null
    private var cursor: AgentCursorController? = null
    private val lastNodeMap = LinkedHashMap<Int, AccessibilityNodeInfo>()

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        overlayController = AgentOverlayController(this)
        cursor = AgentCursorController(this)
        _isConnected.value = true
        Log.i(TAG, "ScreenPilot AccessibilityService connected.")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString()
        if (!pkg.isNullOrBlank() && pkg != packageName) {
            _activePackage.value = pkg
        } else if (!pkg.isNullOrBlank()) {
            _activePackage.value = pkg
        }
    }

    override fun onInterrupt() {
        Log.w(TAG, "ScreenPilot AccessibilityService interrupted.")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        overlayController?.hide()
        cursor?.hideNow()
        clearNodeCache()
        instance = null
        _isConnected.value = false
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        overlayController?.hide()
        cursor?.hideNow()
        clearNodeCache()
        instance = null
        _isConnected.value = false
        super.onDestroy()
    }

    fun showOverlay(status: String, stepLabel: String, onStop: () -> Unit) {
        mainHandler.post {
            overlayController?.show(status, stepLabel, onStop)
        }
    }

    fun updateOverlay(status: String, stepLabel: String) {
        mainHandler.post {
            overlayController?.update(status, stepLabel)
        }
    }

    fun hideOverlay() {
        mainHandler.post {
            overlayController?.hide()
            cursor?.hideNow()
        }
    }

    private fun clearNodeCache() {
        lastNodeMap.clear()
    }

    private fun getScreenSize(): Pair<Int, Int> {
        val dm = getSystemService(DisplayManager::class.java)
        val display = dm?.getDisplay(Display.DEFAULT_DISPLAY)
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        if (display != null) {
            display.getRealMetrics(metrics)
        } else {
            metrics.setTo(resources.displayMetrics)
        }
        return metrics.widthPixels.coerceAtLeast(1) to metrics.heightPixels.coerceAtLeast(1)
    }

    fun getLaunchableAppLabels(): List<String> {
        return try {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.queryIntentActivities(
                    intent,
                    PackageManager.ResolveInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.queryIntentActivities(intent, 0)
            }
            resolved.mapNotNull { it.loadLabel(packageManager)?.toString()?.trim() }
                .filter { it.isNotBlank() }
                .distinct()
                .sorted()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to query launchable apps", e)
            emptyList()
        }
    }

    suspend fun captureScreenSnapshot(includeScreenshot: Boolean): ScreenSnapshot {
        clearNodeCache()
        val (width, height) = getScreenSize()
        val root = rootInActiveWindow
        val pkgName = root?.packageName?.toString() ?: _activePackage.value
        val collected = mutableListOf<UiNodeInfo>()

        if (root != null) {
            collectNodes(root, width, height, collected)
        }

        val screenshotJpeg = if (includeScreenshot && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            cursor?.hiddenDuring { captureScaledScreenshotJpeg() } ?: captureScaledScreenshotJpeg()
        } else {
            null
        }

        return ScreenSnapshot(
            packageName = pkgName,
            width = width,
            height = height,
            elements = collected,
            screenshotJpeg = screenshotJpeg,
            installedApps = getLaunchableAppLabels()
        )
    }

    private fun collectNodes(
        node: AccessibilityNodeInfo,
        screenWidth: Int,
        screenHeight: Int,
        out: MutableList<UiNodeInfo>
    ) {
        if (out.size >= MAX_CAPTURED_NODES || !node.isVisibleToUser) return

        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        val inScreen = bounds.width() > 6 && bounds.height() > 6 &&
            bounds.right > 0 && bounds.bottom > 0 &&
            bounds.left < screenWidth && bounds.top < screenHeight

        val text = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val viewIdHint = node.viewIdResourceName
            ?.substringAfterLast('/')
            ?.trim()
            .orEmpty()
        val isInteresting = node.isClickable || node.isEditable || node.isScrollable ||
            node.isCheckable || text.isNotBlank() || desc.isNotBlank() ||
            (viewIdHint.isNotBlank() && isUsefulResourceId(viewIdHint))

        if (inScreen && isInteresting) {
            val id = out.size + 1
            lastNodeMap[id] = node
            val stateDesc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                node.stateDescription?.toString()?.trim().orEmpty()
            } else {
                ""
            }
            out.add(
                UiNodeInfo(
                    id = id,
                    text = text,
                    contentDesc = desc,
                    className = node.className?.toString().orEmpty(),
                    isClickable = node.isClickable,
                    isEditable = node.isEditable,
                    isScrollable = node.isScrollable,
                    left = bounds.left.coerceIn(0, screenWidth),
                    top = bounds.top.coerceIn(0, screenHeight),
                    right = bounds.right.coerceIn(0, screenWidth),
                    bottom = bounds.bottom.coerceIn(0, screenHeight),
                    isCheckable = node.isCheckable,
                    isChecked = node.isChecked,
                    isSelected = node.isSelected,
                    stateDescription = stateDesc,
                    viewIdHint = if (isUsefulResourceId(viewIdHint)) viewIdHint else ""
                )
            )
        }

        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collectNodes(child, screenWidth, screenHeight, out)
            if (out.size >= MAX_CAPTURED_NODES) break
        }
    }

    private suspend fun captureScaledScreenshotJpeg(): ByteArray? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return suspendCancellableCoroutine { cont ->
            try {
                takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    mainExecutor,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(screenshot: ScreenshotResult) {
                            var raw: Bitmap? = null
                            var soft: Bitmap? = null
                            var scaled: Bitmap? = null
                            val hwBuffer = screenshot.hardwareBuffer
                            try {
                                raw = Bitmap.wrapHardwareBuffer(hwBuffer, screenshot.colorSpace)
                                soft = raw?.copy(Bitmap.Config.ARGB_8888, false)
                                if (soft == null || soft.isRecycled) {
                                    if (cont.isActive) cont.resume(null)
                                    return
                                }
                                scaled = downscaleBitmap(soft)
                                val out = java.io.ByteArrayOutputStream()
                                val compressed = scaled.compress(
                                    Bitmap.CompressFormat.JPEG,
                                    72,
                                    out
                                )
                                val bytes = if (compressed) out.toByteArray() else null
                                if (cont.isActive) cont.resume(bytes?.takeIf { it.isNotEmpty() })
                            } catch (e: Exception) {
                                Log.w(TAG, "Screenshot conversion failed", e)
                                if (cont.isActive) cont.resume(null)
                            } finally {
                                if (scaled != null && scaled !== soft) scaled.recycle()
                                soft?.recycle()
                                raw?.recycle()
                                try {
                                    hwBuffer.close()
                                } catch (_: Exception) {
                                }
                            }
                        }

                        override fun onFailure(errorCode: Int) {
                            Log.w(TAG, "takeScreenshot failed with error code $errorCode")
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                )
            } catch (e: Exception) {
                Log.w(TAG, "takeScreenshot threw exception", e)
                if (cont.isActive) cont.resume(null)
            }
        }
    }

    private fun downscaleBitmap(source: Bitmap): Bitmap {
        if (source.width <= MAX_SCREENSHOT_WIDTH) return source
        val ratio = MAX_SCREENSHOT_WIDTH.toFloat() / source.width.toFloat()
        val targetHeight = max(1, (source.height * ratio).toInt())
        return Bitmap.createScaledBitmap(source, MAX_SCREENSHOT_WIDTH, targetHeight, true)
    }

    suspend fun executeAction(action: AgentAction): ActionExecutionResult {
        val (width, height) = getScreenSize()
        return when (action) {
            is AgentAction.Tap -> executeTap(action, width, height)
            is AgentAction.TypeText -> executeType(action)
            is AgentAction.Scroll -> executeScroll(action.direction, width, height)
            is AgentAction.Swipe -> {
                val ok = dispatchSwipe(
                    action.startX.coerceIn(0, width).toFloat(),
                    action.startY.coerceIn(0, height).toFloat(),
                    action.endX.coerceIn(0, width).toFloat(),
                    action.endY.coerceIn(0, height).toFloat(),
                    action.durationMs.coerceIn(120L, 1500L)
                )
                ActionExecutionResult(ok, if (ok) "Swiped screen" else "Swipe gesture cancelled")
            }
            is AgentAction.Global -> executeGlobal(action.action)
            is AgentAction.LaunchApp -> executeLaunchApp(action.appName)
            is AgentAction.FileTask -> executeFile(action, approved = false)
            is AgentAction.Wait -> ActionExecutionResult(true, "Waited ${action.durationMs}ms")
            is AgentAction.AskUser -> ActionExecutionResult(true, action.question)
            is AgentAction.Done -> ActionExecutionResult(true, action.summary)
        }
    }

    private fun agentFiles() = AgentFiles(Environment.getExternalStorageDirectory(), ::writePdf)

    private fun hasFileAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        }

    fun fileApprovalQuestion(action: AgentAction): String? =
        if (action is AgentAction.FileTask && hasFileAccess()) {
            agentFiles().approvalQuestion(action)
        } else {
            null
        }

    suspend fun executeFile(
        action: AgentAction.FileTask,
        approved: Boolean
    ): ActionExecutionResult {
        if (!hasFileAccess()) {
            openFileAccessSettings()
            return ActionExecutionResult(
                false,
                "File access is off. Use ask_user to ask the user to turn it on for this app, then retry."
            )
        }
        return withContext(Dispatchers.IO) { agentFiles().run(action, approved) }
    }

    private fun openFileAccessSettings() {
        val settingsAction = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION
        } else {
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS
        }
        try {
            startActivity(
                Intent(settingsAction, Uri.parse("package:$packageName"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: Exception) {
            Log.w(TAG, "Unable to open file access settings", e)
        }
    }

    private fun isUsefulResourceId(id: String): Boolean {
        val lower = id.lowercase()
        return listOf(
            "comment", "send", "post", "submit", "search", "edit", "input",
            "reply", "like", "share", "subscribe", "button", "close", "back", "box", "bar"
        ).any { it in lower }
    }

    private suspend fun executeTap(
        action: AgentAction.Tap,
        width: Int,
        height: Int
    ): ActionExecutionResult {
        val targetNode = action.targetId?.let { lastNodeMap[it] }
        if (targetNode != null) {
            try {
                targetNode.refresh()
            } catch (_: Exception) {
            }
        }
        pointAt(targetNode, action.x, action.y, width, height)
        if (targetNode != null) {
            val clicked = clickNodeOrParent(targetNode)
            if (clicked) {
                return ActionExecutionResult(true, "Tapped element #${action.targetId} (${action.label})")
            }
            // Fall back to fresh screen coordinates of the target node before using stale x/y
            val bounds = Rect()
            targetNode.getBoundsInScreen(bounds)
            if (bounds.width() > 4 && bounds.height() > 4) {
                val fx = bounds.centerX().coerceIn(1, width - 1).toFloat()
                val fy = bounds.centerY().coerceIn(1, height - 1).toFloat()
                val ok = dispatchTap(fx, fy)
                return ActionExecutionResult(
                    ok,
                    if (ok) "Tapped (${fx.toInt()}, ${fy.toInt()}) [${action.label}]"
                    else "Gesture tap failed"
                )
            }
        }
        val clampedX = action.x.coerceIn(1, width - 1).toFloat()
        val clampedY = action.y.coerceIn(1, height - 1).toFloat()
        val ok = dispatchTap(clampedX, clampedY)
        return ActionExecutionResult(
            ok,
            if (ok) "Tapped (${clampedX.toInt()}, ${clampedY.toInt()})"
            else "Gesture tap failed"
        )
    }

    /** Moves the visible cursor to the node (or the fallback point) and shows a click. */
    private suspend fun pointAt(
        node: AccessibilityNodeInfo?,
        fallbackX: Int?,
        fallbackY: Int?,
        width: Int,
        height: Int
    ) {
        val pointer = cursor ?: return
        val bounds = Rect()
        node?.getBoundsInScreen(bounds)
        val hasBounds = bounds.width() > 4 && bounds.height() > 4
        val px = (if (hasBounds) bounds.centerX() else fallbackX) ?: return
        val py = (if (hasBounds) bounds.centerY() else fallbackY) ?: return
        pointer.moveTo(
            px.coerceIn(1, width - 1).toFloat(),
            py.coerceIn(1, height - 1).toFloat()
        )
        pointer.click()
    }

    private fun clickNodeOrParent(node: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = node
        var depth = 0
        while (current != null && depth < 6) {
            if (current.isClickable && current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return true
            }
            current = current.parent
            depth++
        }
        return false
    }

    private suspend fun executeType(action: AgentAction.TypeText): ActionExecutionResult {
        var target = action.targetId?.let { lastNodeMap[it] }
            ?: rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: lastNodeMap.values.firstOrNull { it.isEditable }

        if (target != null) {
            try {
                target.refresh()
            } catch (_: Exception) {
            }
            val (screenWidth, screenHeight) = getScreenSize()
            pointAt(target, null, null, screenWidth, screenHeight)
            // If target is a placeholder (e.g., YouTube "Add a comment..."), tap it first so the real EditText opens.
            if (!target.isEditable) {
                val bounds = Rect()
                target.getBoundsInScreen(bounds)
                if (!clickNodeOrParent(target) && bounds.width() > 4 && bounds.height() > 4) {
                    dispatchTap(bounds.centerX().toFloat(), bounds.centerY().toFloat())
                }
                delay(380L)
                target = findFocusedOrEditableNode(rootInActiveWindow)
            } else {
                target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                delay(180L)
                val refreshed = findFocusedOrEditableNode(rootInActiveWindow)
                if (refreshed != null) target = refreshed
            }
        } else {
            target = findFocusedOrEditableNode(rootInActiveWindow)
        }

        if (target == null) {
            return ActionExecutionResult(false, "No editable text field found on screen")
        }

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, action.text)
        }
        var typed = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)

        // Fallback for custom editors (YouTube comments / WebView / Compose) where ACTION_SET_TEXT returns false.
        if (!typed) {
            typed = pasteTextViaClipboard(target, action.text)
        }

        if (typed && action.pressEnter && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            delay(150L)
            target.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }

        return ActionExecutionResult(
            typed,
            if (typed) "Typed \"${action.text.take(45)}\"" else "Failed to enter text into field — tap the input box first"
        )
    }

    private fun pasteTextViaClipboard(node: AccessibilityNodeInfo, text: String): Boolean {
        return try {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
            val previousClip = clipboard.primaryClip
            clipboard.setPrimaryClip(ClipData.newPlainText("screenpilot_input", text))
            node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            val pasted = node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            // Restore previous clipboard softly if there was one and paste succeeded? Leave short delay?
            if (!pasted && previousClip != null) {
                clipboard.setPrimaryClip(previousClip)
            }
            pasted
        } catch (e: Exception) {
            Log.w(TAG, "Clipboard paste fallback failed", e)
            false
        }
    }

    private fun findFocusedOrEditableNode(root: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (root == null) return null
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (focused != null && focused.isEditable && focused.isVisibleToUser) return focused
        return findFirstEditableRecursive(root)
    }

    private fun findFirstEditableRecursive(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null || !node.isVisibleToUser) return null
        if (node.isEditable) return node
        for (i in 0 until node.childCount) {
            val found = findFirstEditableRecursive(node.getChild(i))
            if (found != null) return found
        }
        return null
    }

    private suspend fun executeScroll(
        direction: ScrollDirection,
        width: Int,
        height: Int
    ): ActionExecutionResult {
        val cx = width * 0.5f
        val cy = height * 0.52f
        val (sx, sy, ex, ey) = when (direction) {
            ScrollDirection.DOWN -> listOf(cx, height * 0.74f, cx, height * 0.28f)
            ScrollDirection.UP -> listOf(cx, height * 0.30f, cx, height * 0.76f)
            ScrollDirection.RIGHT -> listOf(width * 0.80f, cy, width * 0.20f, cy)
            ScrollDirection.LEFT -> listOf(width * 0.20f, cy, width * 0.80f, cy)
        }
        val ok = dispatchSwipe(sx, sy, ex, ey, 380L)
        if (!ok) {
            val scrollable = lastNodeMap.values.firstOrNull { it.isScrollable }
            val fallback = when (direction) {
                ScrollDirection.DOWN, ScrollDirection.RIGHT ->
                    scrollable?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) == true
                ScrollDirection.UP, ScrollDirection.LEFT ->
                    scrollable?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) == true
            }
            return ActionExecutionResult(
                fallback,
                if (fallback) "Scrolled ${direction.name.lowercase()}" else "Could not scroll ${direction.name.lowercase()}"
            )
        }
        return ActionExecutionResult(true, "Scrolled ${direction.name.lowercase()}")
    }

    private fun executeGlobal(action: SystemGlobalAction): ActionExecutionResult {
        val code = when (action) {
            SystemGlobalAction.HOME -> GLOBAL_ACTION_HOME
            SystemGlobalAction.BACK -> GLOBAL_ACTION_BACK
            SystemGlobalAction.RECENTS -> GLOBAL_ACTION_RECENTS
            SystemGlobalAction.NOTIFICATIONS -> GLOBAL_ACTION_NOTIFICATIONS
            SystemGlobalAction.QUICK_SETTINGS -> GLOBAL_ACTION_QUICK_SETTINGS
        }
        val ok = performGlobalAction(code)
        return ActionExecutionResult(ok, if (ok) "Performed ${action.name.lowercase()}" else "Global action failed")
    }

    private fun executeLaunchApp(appName: String): ActionExecutionResult {
        return try {
            val targetLower = appName.trim().lowercase()
            val queryIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.queryIntentActivities(
                    queryIntent,
                    PackageManager.ResolveInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.queryIntentActivities(queryIntent, 0)
            }

            val best = resolved.firstOrNull {
                it.loadLabel(packageManager).toString().equals(appName, ignoreCase = true)
            } ?: resolved.firstOrNull {
                val label = it.loadLabel(packageManager).toString().lowercase()
                label.contains(targetLower) || targetLower.contains(label)
            } ?: resolved.firstOrNull {
                it.activityInfo.packageName.lowercase().contains(targetLower)
            }

            if (best == null) {
                return ActionExecutionResult(false, "App \"$appName\" not found")
            }

            val launchIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
                component = ComponentName(best.activityInfo.packageName, best.activityInfo.name)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            }
            startActivity(launchIntent)
            val resolvedName = best.loadLabel(packageManager).toString()
            ActionExecutionResult(true, "Opened $resolvedName")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to launch app $appName", e)
            ActionExecutionResult(false, "Failed to launch $appName")
        }
    }

    private suspend fun dispatchTap(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 65L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGestureAsync(gesture)
    }

    private suspend fun dispatchSwipe(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        durationMs: Long
    ): Boolean {
        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        cursor?.let {
            it.moveTo(startX, startY)
            it.drag(endX, endY, durationMs)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGestureAsync(gesture)
    }

    private suspend fun dispatchGestureAsync(gesture: GestureDescription): Boolean {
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
                mainHandler
            )
            if (!dispatched && cont.isActive) {
                cont.resume(false)
            }
        }
    }

    companion object {
        @Volatile
        var instance: ScreenPilotAccessibilityService? = null
            private set

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _activePackage = MutableStateFlow("")
        val activePackage: StateFlow<String> = _activePackage.asStateFlow()

        fun isEnabledInSettings(context: Context): Boolean {
            if (instance != null) return true
            return try {
                val expected = ComponentName(context, ScreenPilotAccessibilityService::class.java)
                val enabledServices = Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                ) ?: return false
                enabledServices.split(':').any {
                    ComponentName.unflattenFromString(it) == expected
                }
            } catch (_: Exception) {
                false
            }
        }

        fun openAccessibilitySettings(context: Context) {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }
}
