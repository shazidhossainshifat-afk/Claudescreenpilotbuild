package com.example

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.content.ContextCompat
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.agent.ScreenPilotAccessibilityService
import com.example.ai.configureAppCheck
import com.example.notify.EXTRA_OPEN_TAB
import com.example.notify.TAB_ACTIVITY
import com.example.notify.TAB_HOME
import com.example.notify.TAB_MEMORY
import com.example.notify.TAB_SCHEDULES
import com.example.ui.ScreenPilotViewModel
import com.example.ui.screens.ActivityScreen
import com.example.ui.screens.ActivitySubTab
import com.example.ui.screens.AgentHomeScreen
import com.example.ui.screens.ControlsScreen
import com.example.ui.screens.MemoryScreen
import com.example.ui.theme.ScreenPilotTheme
import kotlinx.coroutines.launch

private enum class AppDestination(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String
) {
    AGENT(R.string.nav_agent, Icons.Rounded.Home, Icons.Outlined.Home, "nav_agent"),
    ACTIVITY(R.string.nav_activity, Icons.Rounded.History, Icons.Outlined.History, "nav_activity"),
    MEMORY(R.string.nav_memory, Icons.Rounded.Psychology, Icons.Outlined.Psychology, "nav_memory"),
    CONTROLS(R.string.nav_controls, Icons.Rounded.Tune, Icons.Outlined.Tune, "nav_controls")
}

class MainActivity : ComponentActivity() {
    private val pendingOpenTab = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure Firebase App Check with launch intent before any UI or Firebase operations.
        configureAppCheck(this, intent)
        pendingOpenTab.value = intent?.getStringExtra(EXTRA_OPEN_TAB)

        enableEdgeToEdge()

        setContent {
            val viewModel: ScreenPilotViewModel = viewModel()
            val settings by viewModel.settings.collectAsStateWithLifecycle()

            ScreenPilotTheme(darkTheme = settings.darkTheme) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    ScreenPilotApp(
                        viewModel = viewModel,
                        pendingOpenTab = pendingOpenTab.value,
                        onConsumeOpenTab = { pendingOpenTab.value = null }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(EXTRA_OPEN_TAB)?.let { tab ->
            pendingOpenTab.value = tab
        }
    }
}

@Composable
private fun ScreenPilotApp(
    viewModel: ScreenPilotViewModel,
    pendingOpenTab: String? = null,
    onConsumeOpenTab: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var currentDestination by rememberSaveable { mutableStateOf(AppDestination.AGENT) }
    var activitySubTab by rememberSaveable { mutableStateOf(ActivitySubTab.FEED) }
    var isComposerExpanded by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(pendingOpenTab) {
        when (pendingOpenTab) {
            TAB_HOME -> {
                currentDestination = AppDestination.AGENT
                onConsumeOpenTab()
            }
            TAB_ACTIVITY -> {
                currentDestination = AppDestination.ACTIVITY
                activitySubTab = ActivitySubTab.FEED
                onConsumeOpenTab()
            }
            TAB_SCHEDULES -> {
                currentDestination = AppDestination.ACTIVITY
                activitySubTab = ActivitySubTab.SCHEDULES
                onConsumeOpenTab()
            }
            TAB_MEMORY -> {
                currentDestination = AppDestination.MEMORY
                onConsumeOpenTab()
            }
        }
    }

    val commandInput by viewModel.commandInput.collectAsStateWithLifecycle()
    val isPlanOnlyMode by viewModel.isPlanOnlyMode.collectAsStateWithLifecycle()
    val activityFilter by viewModel.activityFilter.collectAsStateWithLifecycle()
    val isServiceConnected by viewModel.isServiceConnected.collectAsStateWithLifecycle()
    val isServiceEnabledInSettings by viewModel.isServiceEnabledInSettings.collectAsStateWithLifecycle()
    val hasMicPermission by viewModel.hasMicPermission.collectAsStateWithLifecycle()
    val runState by viewModel.runState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val apiKeyState by viewModel.apiKeyState.collectAsStateWithLifecycle()
    val openRouterKeyState by viewModel.openRouterKeyState.collectAsStateWithLifecycle()
    val voiceState by viewModel.voiceState.collectAsStateWithLifecycle()
    val voiceOutputState by viewModel.voiceOutputState.collectAsStateWithLifecycle()
    val mouthOpenness by viewModel.mouthOpenness.collectAsStateWithLifecycle()
    val isBackgroundServiceRunning by viewModel.isBackgroundServiceRunning.collectAsStateWithLifecycle()
    val isBackgroundPaused by viewModel.isBackgroundPaused.collectAsStateWithLifecycle()
    val taskRecords by viewModel.taskRecords.collectAsStateWithLifecycle()
    val quickCommands by viewModel.quickCommands.collectAsStateWithLifecycle()
    val memories by viewModel.memories.collectAsStateWithLifecycle()
    val scheduledTasks by viewModel.scheduledTasks.collectAsStateWithLifecycle()
    val conversations by viewModel.conversations.collectAsStateWithLifecycle()

    val effectiveServiceConnected = isServiceConnected || isServiceEnabledInSettings
    val isOrbLive = voiceState.isListening || voiceOutputState.isSpeaking || voiceOutputState.isSynthesizing || runState.isActive
    var promptedNotifPermission by rememberSaveable { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            scope.launch {
                snackbarHostState.showSnackbar("Notification permission lets you see Pause/Stop controls in background.")
            }
        }
    }

    val ensureNotificationPermissionIfNeeded: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !promptedNotifPermission) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                promptedNotifPermission = true
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.onAppForegroundChanged(true)
        viewModel.refreshCooldowns()
        viewModel.refreshAssistantVoices()
        if (hasMicPermission && settings.backgroundListeningEnabled && settings.handsFreeLiveMode) {
            ensureNotificationPermissionIfNeeded()
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        viewModel.onAppForegroundChanged(false)
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.refreshSystemPermissions()
        if (granted) {
            viewModel.startVoiceListening()
            if (settings.backgroundListeningEnabled) {
                ensureNotificationPermissionIfNeeded()
            }
        } else {
            scope.launch {
                snackbarHostState.showSnackbar("Microphone permission is required for voice commands.")
            }
        }
    }

    val micOnlyGrantLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.refreshSystemPermissions()
        if (!granted) {
            scope.launch {
                snackbarHostState.showSnackbar("Microphone permission denied.")
            }
        }
    }

    val onMicClicked: () -> Unit = {
        when {
            runState.isActive -> viewModel.stopAgent()
            voiceOutputState.isSpeaking || voiceOutputState.isSynthesizing -> {
                // Instant interrupt & jump straight back to listening
                if (hasMicPermission) viewModel.startVoiceListening() else viewModel.stopSpeaking()
            }
            voiceState.isListening -> {
                // Clicking orb while listening toggles hands-free pause so user stays in control
                if (settings.handsFreeLiveMode) viewModel.setHandsFreeLiveMode(false)
                else viewModel.stopVoiceListening()
            }
            hasMicPermission -> {
                currentDestination = AppDestination.AGENT
                viewModel.setHandsFreeLiveMode(true)
                viewModel.startVoiceListening()
            }
            else -> micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    if (currentDestination != AppDestination.AGENT) {
        BackHandler { currentDestination = AppDestination.AGENT }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 840.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useNavRail) {
                    CompanionBottomBar(
                        currentDestination = currentDestination,
                        isOrbLive = isOrbLive,
                        isListening = voiceState.isListening,
                        onSelectHome = { currentDestination = AppDestination.AGENT },
                        onSelectActivity = { currentDestination = AppDestination.ACTIVITY },
                        onCenterOrbClick = onMicClicked,
                        onSelectMemory = { currentDestination = AppDestination.MEMORY },
                        onSelectControls = { currentDestination = AppDestination.CONTROLS }
                    )
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .imePadding()
            ) {
                if (useNavRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                    ) {
                        AppDestination.entries.forEach { dest ->
                            val selected = currentDestination == dest
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentDestination = dest },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes)
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                modifier = Modifier.testTag(dest.tag)
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    when (currentDestination) {
                        AppDestination.AGENT -> AgentHomeScreen(
                            commandInput = commandInput,
                            isPlanOnlyMode = isPlanOnlyMode,
                            isComposerExpanded = isComposerExpanded,
                            isServiceConnected = effectiveServiceConnected,
                            settings = settings,
                            runState = runState,
                            voiceState = voiceState,
                            voiceOutputState = voiceOutputState,
                            mouthOpenness = mouthOpenness,
                            isBackgroundServiceRunning = isBackgroundServiceRunning,
                            isBackgroundPaused = isBackgroundPaused,
                            quickCommands = quickCommands,
                            onCommandChange = viewModel::updateCommandInput,
                            onPlanModeChange = viewModel::setPlanOnlyMode,
                            onComposerExpandedChange = { isComposerExpanded = it },
                            onToggleVoiceReplies = viewModel::setVoiceRepliesEnabled,
                            onToggleHandsFree = { enabled ->
                                if (enabled && !hasMicPermission) {
                                    viewModel.setHandsFreeLiveMode(true)
                                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                } else {
                                    viewModel.setHandsFreeLiveMode(enabled)
                                }
                            },
                            onRunClicked = { viewModel.launchCommand() },
                            onStopClicked = viewModel::stopAgent,
                            onMicClicked = onMicClicked,
                            onReplayReply = viewModel::replayLastReply,
                            onStopSpeaking = viewModel::stopSpeaking,
                            onOpenAccessibilitySettings = {
                                ScreenPilotAccessibilityService.openAccessibilitySettings(context)
                            },
                            onOpenApiKeySettings = {
                                currentDestination = AppDestination.CONTROLS
                            },
                            onConfirmSensitive = viewModel::respondToConfirmation,
                            onDismissRunBanner = viewModel::dismissRunBanner,
                            onQuickCommandClick = { cmd ->
                                viewModel.launchCommand(
                                    goalOverride = cmd.prompt,
                                    forcePlanOnly = !effectiveServiceConnected
                                )
                            },
                            onAddQuickCommand = viewModel::addQuickCommand,
                            onDeleteQuickCommand = viewModel::deleteQuickCommand
                        )

                        AppDestination.ACTIVITY -> ActivityScreen(
                            records = taskRecords,
                            scheduledTasks = scheduledTasks,
                            memoryCount = memories.size,
                            selectedFilter = activityFilter,
                            selectedSubTab = activitySubTab,
                            onSubTabSelected = { activitySubTab = it },
                            onFilterSelected = viewModel::setActivityFilter,
                            onRerun = { record ->
                                currentDestination = AppDestination.AGENT
                                viewModel.launchCommand(
                                    goalOverride = record.goal,
                                    forcePlanOnly = record.isPlanOnly || !effectiveServiceConnected
                                )
                            },
                            onDelete = viewModel::deleteTaskRecord,
                            onAddScheduledTask = { title, goal, triggerAtMs, repeatMode, autoExecute ->
                                viewModel.addScheduledTask(title, goal, triggerAtMs, repeatMode, autoExecute)
                                ensureNotificationPermissionIfNeeded()
                            },
                            onToggleScheduledTask = viewModel::toggleScheduledTask,
                            onDeleteScheduledTask = viewModel::deleteScheduledTask,
                            onRunScheduledTaskNow = { task ->
                                currentDestination = AppDestination.AGENT
                                viewModel.runScheduledTaskNow(task)
                            },
                            onOpenMemoryTab = { currentDestination = AppDestination.MEMORY }
                        )

                        AppDestination.MEMORY -> MemoryScreen(
                            memories = memories,
                            conversations = conversations,
                            activityCount = taskRecords.size,
                            scheduleCount = scheduledTasks.count { it.isEnabled },
                            assistantName = settings.assistantName.ifBlank { "Maya" },
                            onAddMemory = viewModel::addMemory,
                            onUpdateMemory = viewModel::updateMemory,
                            onDeleteMemory = viewModel::deleteMemory,
                            onClearAllMemories = viewModel::clearAllMemories,
                            onDeleteConversationMessage = viewModel::deleteConversationMessage,
                            onClearAllConversations = viewModel::clearAllConversations
                        )

                        AppDestination.CONTROLS -> ControlsScreen(
                            isServiceConnected = effectiveServiceConnected,
                            hasMicPermission = hasMicPermission,
                            settings = settings,
                            apiKeyState = apiKeyState,
                            openRouterKeyState = openRouterKeyState,
                            voiceOutputState = voiceOutputState,
                            isBackgroundServiceRunning = isBackgroundServiceRunning,
                            isBackgroundPaused = isBackgroundPaused,
                            taskCount = taskRecords.size,
                            onOpenAccessibilitySettings = {
                                ScreenPilotAccessibilityService.openAccessibilitySettings(context)
                            },
                            onRequestMicPermission = {
                                if (!hasMicPermission) {
                                    micOnlyGrantLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            },
                            onOpenBatterySettings = {
                                openBatteryOptimizationSettings(context)
                            },
                            onAssistantNameChange = viewModel::setAssistantName,
                            onOwnerNameChange = viewModel::setOwnerName,
                            onVoiceRepliesToggle = viewModel::setVoiceRepliesEnabled,
                            onHandsFreeToggle = { enabled ->
                                if (enabled && !hasMicPermission) {
                                    viewModel.setHandsFreeLiveMode(true)
                                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                } else {
                                    viewModel.setHandsFreeLiveMode(enabled)
                                }
                            },
                            onBackgroundListeningToggle = { enabled ->
                                if (enabled && !hasMicPermission) {
                                    viewModel.setBackgroundListeningEnabled(true)
                                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                } else {
                                    viewModel.setBackgroundListeningEnabled(enabled)
                                    if (enabled) ensureNotificationPermissionIfNeeded()
                                }
                            },
                            onSpeakProgressToggle = viewModel::setSpeakProgressSteps,
                            onVoiceAutoRunToggle = viewModel::setVoiceAutoRun,
                            onVoiceLanguageSelect = viewModel::setVoiceLanguage,
                            onSelectVoice = viewModel::selectVoice,
                            onSelectTtsEngine = viewModel::selectTtsEngine,
                            onSelectKokoroVoice = viewModel::selectKokoroVoice,
                            onSelectSpeechEngine = viewModel::selectSpeechEngine,
                            onSelectSpeechLanguage = viewModel::selectSpeechLanguage,
                            onDownloadKokoro = viewModel::downloadKokoro,
                            onVoiceExpressionSelect = viewModel::setVoiceExpression,
                            onVoiceRateChange = viewModel::setVoiceRate,
                            onTestVoice = viewModel::testAssistantVoice,
                            onStopSpeaking = viewModel::stopSpeaking,
                            onSelectAiProvider = viewModel::setAiProvider,
                            onSaveOpenRouterApiKey = viewModel::saveAndVerifyOpenRouterKey,
                            onClearOpenRouterApiKey = viewModel::clearOpenRouterApiKey,
                            onSelectModel = viewModel::selectModel,
                            onSaveAndLoadApiKey = viewModel::saveAndLoadGeminiModels,
                            onClearApiKey = viewModel::clearGeminiApiKey,
                            onSelectDirectModel = viewModel::selectDirectModel,
                            onAutoRotateToggle = viewModel::setAutoRotateModels,
                            onRefreshCooldowns = viewModel::refreshCooldowns,
                            onVisionToggle = viewModel::setVisionEnabled,
                            onConfirmSensitiveToggle = viewModel::setConfirmSensitive,
                            onOverlayToggle = viewModel::setShowOverlay,
                            onRunUntilDoneToggle = viewModel::setRunUntilDone,
                            onMaxStepsChange = viewModel::setMaxSteps,
                            onStepDelayChange = viewModel::setStepDelayMs,
                            onDarkThemeToggle = viewModel::setDarkTheme,
                            onActivityNotificationsToggle = { enabled ->
                                viewModel.setActivityNotificationsEnabled(enabled)
                                if (enabled) ensureNotificationPermissionIfNeeded()
                            },
                            onClearHistory = viewModel::clearAllHistory
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompanionBottomBar(
    currentDestination: AppDestination,
    isOrbLive: Boolean,
    isListening: Boolean,
    onSelectHome: () -> Unit,
    onSelectActivity: () -> Unit,
    onCenterOrbClick: () -> Unit,
    onSelectMemory: () -> Unit,
    onSelectControls: () -> Unit
) {
    val infinite = rememberInfiniteTransition(label = "orb_pulse")
    val pulseScale by infinite.animateFloat(
        initialValue = 1f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 700, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orb_scale"
    )

    Surface(
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(74.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceAround
        ) {
            BottomBarItem(
                label = "Home",
                icon = if (currentDestination == AppDestination.AGENT) Icons.Rounded.Home else Icons.Outlined.Home,
                selected = currentDestination == AppDestination.AGENT,
                onClick = onSelectHome,
                tag = "nav_agent"
            )
            BottomBarItem(
                label = "Activity",
                icon = if (currentDestination == AppDestination.ACTIVITY) Icons.Rounded.History else Icons.Outlined.History,
                selected = currentDestination == AppDestination.ACTIVITY,
                onClick = onSelectActivity,
                tag = "nav_activity"
            )

            // Iconic glowing center voice orb button
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(64.dp)
            ) {
                Surface(
                    onClick = onCenterOrbClick,
                    shape = CircleShape,
                    color = if (isOrbLive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    shadowElevation = 8.dp,
                    border = BorderStroke(
                        width = 3.dp,
                        color = if (isOrbLive) {
                            MaterialTheme.colorScheme.error.copy(alpha = 0.35f)
                        } else {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                        }
                    ),
                    modifier = Modifier
                        .size(56.dp)
                        .scale(if (isOrbLive) pulseScale else 1f)
                        .testTag("center_voice_orb")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isOrbLive) Icons.Rounded.Stop else Icons.Rounded.Mic,
                            contentDescription = when {
                                isListening -> "Stop listening"
                                isOrbLive -> "Stop assistant"
                                else -> "Start talking"
                            },
                            tint = if (isOrbLive) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
            }

            BottomBarItem(
                label = "Memory",
                icon = if (currentDestination == AppDestination.MEMORY) Icons.Rounded.Psychology else Icons.Outlined.Psychology,
                selected = currentDestination == AppDestination.MEMORY,
                onClick = onSelectMemory,
                tag = "nav_memory"
            )
            BottomBarItem(
                label = "Settings",
                icon = if (currentDestination == AppDestination.CONTROLS) Icons.Rounded.Tune else Icons.Outlined.Tune,
                selected = currentDestination == AppDestination.CONTROLS,
                onClick = onSelectControls,
                tag = "nav_controls"
            )
        }
    }
}

@Composable
private fun BottomBarItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    tag: String
) {
    val tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = Modifier
            .widthIn(min = 52.dp)
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(22.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
            maxLines = 1
        )
    }
}

private fun openBatteryOptimizationSettings(context: Context) {
    try {
        val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(intent)
    } catch (_: Exception) {
        try {
            val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", context.packageName, null)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(fallback)
        } catch (_: Exception) {
        }
    }
}
