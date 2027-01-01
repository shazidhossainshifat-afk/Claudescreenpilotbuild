package com.example.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.example.voice.asr.AsrModelStore
import com.example.agent.AgentRunState
import com.example.agent.AgentRunner
import com.example.agent.AiProvider
import com.example.agent.AssistantLanguage
import com.example.agent.GeminiModelOption
import com.example.agent.ScheduledTaskRequest
import com.example.agent.ScreenPilotAccessibilityService
import com.example.ai.GeminiAgentPlanner
import com.example.data.TtsEngineType
import com.example.data.AgentSettings
import com.example.data.AgentSettingsStore
import com.example.data.ConversationMessageEntity
import com.example.data.QuickCommandEntity
import com.example.data.ScheduledTaskEntity
import com.example.data.ScreenPilotDatabase
import com.example.data.ScreenPilotRepository
import com.example.data.TaskRecordEntity
import com.example.data.UserMemoryEntity
import com.example.notify.ActivityNotifier
import com.example.schedule.TaskScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ApiKeyUiState(
    val isLoadingModels: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val cooldownModelIds: Set<String> = emptySet()
)

private val STOP_INTERRUPT_PHRASES = setOf(
    "stop", "wait", "quiet", "silence", "cancel", "pause", "shut up",
    "tham", "thamo", "chup", "chup koro", "bondho", "bondho koro", "shono",
    "থাম", "থামো", "চুপ", "চুপ করো", "বন্ধ", "বন্ধ করো", "রুকো", "শোনো",
    "रुको", "चुप", "बंद करो"
)

/**
 * Application-scoped assistant engine that lives independently of MainActivity
 * so Maya can listen, speak replies, accept barge-in interruptions, and execute
 * Accessibility screen-automation tasks even while the user is inside other apps.
 */
class MayaAssistantEngine private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val database = ScreenPilotDatabase.getInstance(appContext)
    private val repository = ScreenPilotRepository(database.screenPilotDao())
    private val settingsStore = AgentSettingsStore(appContext)
    private val planner = GeminiAgentPlanner()
    val voiceOutputManager = AssistantVoiceManager(appContext)

    val voiceOutputState: StateFlow<VoiceOutputState> = voiceOutputManager.state
    val mouthOpenness: StateFlow<Float> = voiceOutputManager.mouthOpenness

    @Volatile
    private var isAppInForeground = false

    private val _isBackgroundServiceRunning = MutableStateFlow(false)
    val isBackgroundServiceRunning: StateFlow<Boolean> = _isBackgroundServiceRunning.asStateFlow()

    private val _isBackgroundPaused = MutableStateFlow(false)
    val isBackgroundPaused: StateFlow<Boolean> = _isBackgroundPaused.asStateFlow()

    private val bargeInMonitor = VoiceBargeInMonitor {
        engineScope.launch {
            onUserInterruptedAssistant()
        }
    }

    val agentRunner = AgentRunner(
        context = appContext,
        planner = planner,
        repository = repository,
        scope = engineScope,
        onDirectModelAutoSelected = { newModelId ->
            settingsStore.updateDirectModel(newModelId)
            refreshCooldowns()
        },
        onSpeakReply = { text, currentSettings, priority ->
            if (currentSettings.voiceRepliesEnabled && (priority || currentSettings.speakProgressSteps)) {
                speakWithHandsFreeHandoff(text, currentSettings)
            }
        },
        onMemoryDiscovered = { category, content ->
            addMemory(category = category, content = content, source = "AUTO")
        },
        onScheduleDiscovered = { req ->
            scheduleTaskFromVoice(req)
        },
        onTaskFinished = { goal, status, summary, stepCount ->
            ActivityNotifier.notifyTaskResult(
                context = appContext,
                enabled = settings.value.activityNotificationsEnabled,
                goal = goal,
                status = status,
                summary = summary,
                stepCount = stepCount
            )
        }
    )

    private val _apiKeyState = MutableStateFlow(ApiKeyUiState())
    val apiKeyState: StateFlow<ApiKeyUiState> = _apiKeyState.asStateFlow()

    private val _openRouterKeyState = MutableStateFlow(ApiKeyUiState())
    val openRouterKeyState: StateFlow<ApiKeyUiState> = _openRouterKeyState.asStateFlow()

    private val _commandInput = MutableStateFlow("")
    val commandInput: StateFlow<String> = _commandInput.asStateFlow()

    private val _isPlanOnlyMode = MutableStateFlow(false)
    val isPlanOnlyMode: StateFlow<Boolean> = _isPlanOnlyMode.asStateFlow()

    private val _isServiceEnabledInSettings = MutableStateFlow(
        ScreenPilotAccessibilityService.isEnabledInSettings(appContext)
    )
    val isServiceEnabledInSettings: StateFlow<Boolean> = _isServiceEnabledInSettings.asStateFlow()

    private val _hasMicPermission = MutableStateFlow(checkMicPermission())
    val hasMicPermission: StateFlow<Boolean> = _hasMicPermission.asStateFlow()

    val isServiceConnected: StateFlow<Boolean> = ScreenPilotAccessibilityService.isConnected
    val activePackage: StateFlow<String> = ScreenPilotAccessibilityService.activePackage
    val runState: StateFlow<AgentRunState> = agentRunner.state
    val settings: StateFlow<AgentSettings> = settingsStore.settings

    val taskRecords: StateFlow<List<TaskRecordEntity>> = repository.taskRecords
        .stateIn(engineScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val quickCommands: StateFlow<List<QuickCommandEntity>> = repository.quickCommands
        .stateIn(engineScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val memories: StateFlow<List<UserMemoryEntity>> = repository.memories
        .stateIn(engineScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val scheduledTasks: StateFlow<List<ScheduledTaskEntity>> = repository.scheduledTasks
        .stateIn(engineScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val conversations: StateFlow<List<ConversationMessageEntity>> = repository.conversations
        .stateIn(engineScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val voiceManager = VoiceInputManager(
        appContext,
        tinyAsrLanguage = { settings.value.let { if (it.useTinyAsr) it.speechLanguage else null } }
    ) { spokenText ->
        handleRecognizedSpeech(spokenText)
    }
    val voiceState: StateFlow<VoiceInputState> = voiceManager.state

    init {
        ActivityNotifier.ensureChannel(appContext)
        // Frees the space taken by the offline model that earlier versions could download.
        engineScope.launch(Dispatchers.IO) {
            java.io.File(appContext.filesDir, "gui_owl").deleteRecursively()
            java.io.File(appContext.filesDir, "llama.log").delete()
        }
        engineScope.launch {
            repository.ensureSeedQuickCommands()
            rescheduleAllEnabledTasks()
        }

        // Keep barge-in monitor and lightweight background status pill synchronized with TTS state.
        engineScope.launch {
            voiceOutputManager.state.collect { out ->
                val activeSpeaking = out.isSpeaking || out.isSynthesizing
                val canMonitor = canListenNow() && settings.value.handsFreeLiveMode
                if (canMonitor && activeSpeaking) {
                    voiceManager.pauseListening()
                    bargeInMonitor.startMonitoring(backgroundMode = !isAppInForeground)
                } else {
                    bargeInMonitor.stopMonitoring()
                }

                // Show a compact floating pill while Maya replies over another app.
                val service = ScreenPilotAccessibilityService.instance
                if (!isAppInForeground &&
                    settings.value.showFloatingOverlay &&
                    service != null &&
                    !runState.value.isActive
                ) {
                    if (activeSpeaking) {
                        val label = if (out.isSynthesizing) "Thinking voice..." else "Speaking • say \"Stop\""
                        service.showOverlay(
                            status = settings.value.assistantName,
                            stepLabel = label,
                            onStop = { stopSpeaking() }
                        )
                    } else {
                        service.hideOverlay()
                    }
                }
            }
        }
    }

    private fun canListenNow(): Boolean {
        if (!_hasMicPermission.value) return false
        if (isAppInForeground) return true
        return settings.value.backgroundListeningEnabled &&
            _isBackgroundServiceRunning.value &&
            !_isBackgroundPaused.value
    }

    fun onForegroundServiceStateChanged(running: Boolean) {
        _isBackgroundServiceRunning.value = running
        if (running && !_isBackgroundPaused.value) {
            rearmHandsFreeIfEligible(delayMs = 150L)
        } else if (!running && !isAppInForeground) {
            bargeInMonitor.stopMonitoring()
            voiceManager.pauseListening()
        }
    }

    fun onAppForegroundChanged(inForeground: Boolean) {
        isAppInForeground = inForeground
        if (inForeground) {
            refreshSystemPermissions()
            syncBackgroundService(allowStartFromForeground = true)
            rearmHandsFreeIfEligible(delayMs = 240L)
        } else {
            // Keep listening in background if foreground service is running and enabled!
            if (canListenNow() && settings.value.handsFreeLiveMode) {
                rearmHandsFreeIfEligible(delayMs = 300L)
            } else {
                bargeInMonitor.stopMonitoring()
                voiceManager.pauseListening()
            }
        }
    }

    fun syncBackgroundService(allowStartFromForeground: Boolean) {
        val s = settings.value
        val shouldRun = s.handsFreeLiveMode &&
            s.backgroundListeningEnabled &&
            _hasMicPermission.value &&
            !_isBackgroundPaused.value

        if (shouldRun) {
            if (allowStartFromForeground || _isBackgroundServiceRunning.value) {
                MayaVoiceForegroundService.start(appContext)
            }
        } else if (_isBackgroundServiceRunning.value) {
            MayaVoiceForegroundService.stop(appContext)
        }
    }

    fun pauseBackgroundListening() {
        _isBackgroundPaused.value = true
        bargeInMonitor.stopMonitoring()
        voiceManager.pauseListening()
        voiceOutputManager.stopSpeaking(notifyInterrupted = false)
    }

    fun resumeBackgroundListening() {
        _isBackgroundPaused.value = false
        refreshSystemPermissions()
        val s = settings.value
        if (!s.handsFreeLiveMode) {
            settingsStore.updateHandsFreeLiveMode(true)
        }
        if (!s.backgroundListeningEnabled) {
            settingsStore.updateBackgroundListeningEnabled(true)
        }
        if (_hasMicPermission.value) {
            if (isAppInForeground || _isBackgroundServiceRunning.value) {
                MayaVoiceForegroundService.start(appContext)
            }
            rearmHandsFreeIfEligible(delayMs = 150L)
        }
    }

    fun stopAllAndTurnOffBackground() {
        _isBackgroundPaused.value = false
        settingsStore.updateBackgroundListeningEnabled(false)
        agentRunner.stop()
        bargeInMonitor.stopMonitoring()
        voiceOutputManager.stopSpeaking(notifyInterrupted = false)
        if (!isAppInForeground) {
            voiceManager.pauseListening()
        }
        MayaVoiceForegroundService.stop(appContext)
    }

    private fun handleRecognizedSpeech(rawText: String) {
        val spokenText = rawText.trim()
        if (spokenText.isEmpty()) {
            rearmHandsFreeIfEligible(delayMs = if (isAppInForeground) 200L else 280L)
            return
        }

        // Real human interruption/stop command handling ("tham", "stop", "থামো", etc.)
        if (isStopCommand(spokenText)) {
            voiceOutputManager.stopSpeaking(notifyInterrupted = false)
            if (runState.value.isActive) {
                agentRunner.stop()
            }
            _commandInput.value = ""
            rearmHandsFreeIfEligible(delayMs = 220L)
            return
        }

        _commandInput.value = spokenText
        if (settings.value.voiceAutoRun) {
            val usePlanFallback = !isServiceConnected.value && !isServiceEnabledInSettings.value
            launchCommand(
                goalOverride = spokenText,
                forcePlanOnly = if (usePlanFallback) true else null
            )
            // If replies are disabled, re-arm mic quickly after starting task.
            if (!settings.value.voiceRepliesEnabled) {
                rearmHandsFreeIfEligible(delayMs = 450L)
            }
        } else {
            rearmHandsFreeIfEligible(delayMs = 250L)
        }
    }

    private fun isStopCommand(text: String): Boolean {
        val normalized = text.lowercase()
            .replace(Regex("[.,!?।]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (normalized.length > 22) return false
        return normalized in STOP_INTERRUPT_PHRASES ||
            STOP_INTERRUPT_PHRASES.any {
                normalized == "please $it" || normalized == "ei $it" || normalized == "এই $it"
            }
    }

    private fun onUserInterruptedAssistant() {
        bargeInMonitor.stopMonitoring()
        voiceOutputManager.stopSpeaking(notifyInterrupted = false)
        if (!canListenNow()) return
        voiceManager.startListening(
            languageTag = settings.value.voiceLanguage.speechTag,
            continuous = settings.value.handsFreeLiveMode,
            backgroundMode = !isAppInForeground,
            delayMs = 120L
        )
    }

    private fun speakWithHandsFreeHandoff(
        text: String,
        currentSettings: AgentSettings,
        forceSpeak: Boolean = false
    ) {
        if (currentSettings.handsFreeLiveMode) {
            voiceManager.pauseListening()
        }
        voiceOutputManager.speak(
            text = text,
            settings = currentSettings,
            forceSpeak = forceSpeak,
            onDone = { wasInterrupted ->
                bargeInMonitor.stopMonitoring()
                if (!wasInterrupted) {
                    rearmHandsFreeIfEligible(delayMs = 200L)
                }
            }
        )
    }

    fun rearmHandsFreeIfEligible(delayMs: Long = 200L) {
        val s = settings.value
        val out = voiceOutputManager.state.value
        if (canListenNow() &&
            s.handsFreeLiveMode &&
            !out.isSpeaking &&
            !out.isSynthesizing
        ) {
            voiceManager.startListening(
                languageTag = s.voiceLanguage.speechTag,
                continuous = true,
                backgroundMode = !isAppInForeground,
                delayMs = delayMs
            )
        }
    }

    fun refreshSystemPermissions() {
        _isServiceEnabledInSettings.value =
            ScreenPilotAccessibilityService.isEnabledInSettings(appContext)
        _hasMicPermission.value = checkMicPermission()
    }

    private fun checkMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

    fun updateCommandInput(text: String) {
        _commandInput.value = text
    }

    fun setPlanOnlyMode(planOnly: Boolean) {
        _isPlanOnlyMode.value = planOnly
    }

    fun launchCommand(goalOverride: String? = null, forcePlanOnly: Boolean? = null) {
        val goal = (goalOverride ?: _commandInput.value).trim()
        if (goal.isEmpty()) return
        if (goalOverride != null) {
            _commandInput.value = goal
        }
        val effectivePlanOnly = forcePlanOnly ?: _isPlanOnlyMode.value
        agentRunner.startTask(
            goal = goal,
            settings = settings.value,
            isPlanOnly = effectivePlanOnly
        )
    }

    fun stopAgent() {
        agentRunner.stop()
        rearmHandsFreeIfEligible(delayMs = 250L)
    }

    fun respondToConfirmation(approved: Boolean) = agentRunner.respondToConfirmation(approved)

    fun dismissRunBanner() = agentRunner.clearBanner()

    fun startVoiceListening() {
        _isBackgroundPaused.value = false
        val wasSpeaking = voiceOutputManager.state.value.isSpeaking ||
            voiceOutputManager.state.value.isSynthesizing
        bargeInMonitor.stopMonitoring()
        voiceOutputManager.stopSpeaking(notifyInterrupted = false)
        syncBackgroundService(allowStartFromForeground = isAppInForeground)
        voiceManager.startListening(
            languageTag = settings.value.voiceLanguage.speechTag,
            continuous = settings.value.handsFreeLiveMode,
            backgroundMode = !isAppInForeground,
            delayMs = if (wasSpeaking) 140L else 40L
        )
    }

    fun stopVoiceListening() {
        bargeInMonitor.stopMonitoring()
        voiceManager.stopListening()
    }

    fun clearVoiceError() = voiceManager.clearError()

    fun testAssistantVoice() {
        speakWithHandsFreeHandoff(
            text = when (settings.value.replyLanguage) {
                AssistantLanguage.BENGALI ->
                    "কিরে কি খবর কেমন আছিস? আমি ${settings.value.assistantName}, তোর পার্সোনাল এআই অ্যাসিস্ট্যান্ট।"
                AssistantLanguage.HINDI ->
                    "नमस्ते! कैसे हो? मैं ${settings.value.assistantName} हूँ, तुम्हारी पर्सनल एआई असिस्टेंट।"
                AssistantLanguage.ENGLISH ->
                    "Hi! I'm ${settings.value.assistantName}, this is my current voice."
                AssistantLanguage.AUTO ->
                    "কিরে কি খবর কেমন আছিস? আমি ${settings.value.assistantName}, তোর পার্সোনাল এআই অ্যাসিস্ট্যান্ট।"
            },
            currentSettings = settings.value,
            forceSpeak = true
        )
    }

    fun stopSpeaking() {
        bargeInMonitor.stopMonitoring()
        voiceOutputManager.stopSpeaking(notifyInterrupted = false)
        if (!isAppInForeground) {
            ScreenPilotAccessibilityService.instance?.hideOverlay()
        }
        rearmHandsFreeIfEligible(delayMs = 150L)
    }

    fun replayLastReply() {
        val reply = runState.value.assistantReply.ifBlank { runState.value.summary }
        if (reply.isNotBlank()) {
            speakWithHandsFreeHandoff(reply, settings.value, forceSpeak = true)
        }
    }

    fun refreshAssistantVoices() {
        voiceOutputManager.refreshVoiceLabel(settings.value)
    }

    fun addQuickCommand(title: String, prompt: String) {
        if (title.isBlank() || prompt.isBlank()) return
        engineScope.launch {
            repository.addQuickCommand(title, prompt)
        }
    }

    fun deleteQuickCommand(id: Long) {
        engineScope.launch {
            repository.deleteQuickCommand(id)
        }
    }

    fun deleteTaskRecord(id: Long) {
        engineScope.launch {
            repository.deleteTask(id)
        }
    }

    fun clearAllHistory() {
        engineScope.launch {
            repository.clearHistory()
        }
    }

    // Memory & Preferences CRUD
    fun addMemory(category: String, content: String, source: String = "USER") {
        val cleaned = content.trim()
        if (cleaned.isEmpty()) return
        engineScope.launch {
            val saved = repository.saveMemory(category, cleaned, source)
            if (saved != null) {
                repository.logConversationMessage(
                    role = "EVENT",
                    text = "Remembered [${saved.category}]: ${saved.content}",
                    relatedStatus = "MEMORY"
                )
                ActivityNotifier.notifyMemorySaved(
                    context = appContext,
                    enabled = settings.value.activityNotificationsEnabled,
                    category = saved.category,
                    content = saved.content
                )
            }
        }
    }

    fun updateMemory(memory: UserMemoryEntity) {
        if (memory.content.isBlank()) return
        engineScope.launch {
            repository.updateMemory(memory)
        }
    }

    fun deleteMemory(id: Long) {
        engineScope.launch {
            repository.deleteMemory(id)
        }
    }

    fun clearAllMemories() {
        engineScope.launch {
            repository.clearAllMemories()
        }
    }

    fun deleteConversationMessage(id: Long) {
        engineScope.launch {
            repository.deleteConversationMessage(id)
        }
    }

    fun clearAllConversations() {
        engineScope.launch {
            repository.clearAllConversations()
        }
    }

    // Scheduled Tasks CRUD & Execution
    fun addScheduledTask(
        title: String,
        goal: String,
        triggerAtMs: Long,
        repeatMode: String = "ONCE",
        autoExecute: Boolean = true
    ) {
        val cleanGoal = goal.trim()
        if (cleanGoal.isEmpty()) return
        val cleanTitle = title.trim().ifBlank { cleanGoal.take(28) }
        val normalizedRepeat = repeatMode.uppercase().takeIf { it in setOf("ONCE", "DAILY", "WEEKDAYS") } ?: "ONCE"
        engineScope.launch {
            val saved = repository.saveScheduledTask(
                ScheduledTaskEntity(
                    title = cleanTitle,
                    goal = cleanGoal,
                    triggerAtMs = maxOf(triggerAtMs, System.currentTimeMillis() + 10_000L),
                    repeatMode = normalizedRepeat,
                    isEnabled = true,
                    autoExecute = autoExecute
                )
            )
            TaskScheduler.schedule(appContext, saved)
            repository.logConversationMessage(
                role = "EVENT",
                text = "Scheduled \"${saved.title}\" (${saved.repeatMode.lowercase()}) for ${TaskScheduler.formatDateTime(saved.triggerAtMs)}: ${saved.goal}",
                relatedStatus = "SCHEDULED"
            )
            ActivityNotifier.notifyScheduledTask(
                context = appContext,
                enabled = settings.value.activityNotificationsEnabled,
                taskId = saved.id,
                title = "Scheduled: ${saved.title}",
                message = "Set for ${TaskScheduler.formatDateTime(saved.triggerAtMs)}"
            )
        }
    }

    private fun scheduleTaskFromVoice(req: ScheduledTaskRequest) {
        val triggerMs = when {
            req.inMinutes != null && req.inMinutes > 0 ->
                System.currentTimeMillis() + req.inMinutes * 60_000L
            !req.atTimeHhMm.isNullOrBlank() -> {
                val parts = req.atTimeHhMm.split(":")
                val h = parts.getOrNull(0)?.toIntOrNull() ?: 8
                val m = parts.getOrNull(1)?.toIntOrNull() ?: 0
                TaskScheduler.computeTimeOfDayTrigger(h, m)
            }
            else -> System.currentTimeMillis() + 5 * 60_000L
        }
        addScheduledTask(
            title = req.title,
            goal = req.goal,
            triggerAtMs = triggerMs,
            repeatMode = req.repeatMode,
            autoExecute = req.autoExecute
        )
    }

    fun toggleScheduledTask(task: ScheduledTaskEntity, enabled: Boolean) {
        engineScope.launch {
            var nextTrigger = task.triggerAtMs
            if (enabled && nextTrigger <= System.currentTimeMillis() + 5_000L) {
                nextTrigger = TaskScheduler.computeNextTriggerMs(task.triggerAtMs, task.repeatMode)
                    ?: (System.currentTimeMillis() + 60_000L)
            }
            val updated = task.copy(isEnabled = enabled, triggerAtMs = nextTrigger)
            repository.updateScheduledTask(updated)
            if (enabled) {
                TaskScheduler.schedule(appContext, updated)
            } else {
                TaskScheduler.cancel(appContext, task.id)
            }
        }
    }

    fun deleteScheduledTask(id: Long) {
        engineScope.launch {
            TaskScheduler.cancel(appContext, id)
            repository.deleteScheduledTask(id)
        }
    }

    fun runScheduledTaskNow(task: ScheduledTaskEntity) {
        engineScope.launch {
            executeScheduledTaskInternal(task, isManualRun = true)
        }
    }

    suspend fun executeScheduledTaskById(taskId: Long) {
        val task = repository.getScheduledTaskById(taskId) ?: return
        if (!task.isEnabled) return
        executeScheduledTaskInternal(task, isManualRun = false)
    }

    suspend fun rescheduleAllEnabledTasks() {
        val now = System.currentTimeMillis()
        val tasks = repository.getEnabledScheduledTasksOnce()
        tasks.forEach { task ->
            val nextTrigger = if (task.triggerAtMs <= now + 3_000L) {
                TaskScheduler.computeNextTriggerMs(task.triggerAtMs, task.repeatMode)
            } else {
                task.triggerAtMs
            }
            if (nextTrigger != null) {
                val updated = if (nextTrigger != task.triggerAtMs) {
                    task.copy(triggerAtMs = nextTrigger).also { repository.updateScheduledTask(it) }
                } else {
                    task
                }
                TaskScheduler.schedule(appContext, updated)
            } else if (task.repeatMode == "ONCE" && task.triggerAtMs <= now) {
                repository.updateScheduledTask(task.copy(isEnabled = false, lastRunStatus = "MISSED"))
            }
        }
    }

    private suspend fun executeScheduledTaskInternal(task: ScheduledTaskEntity, isManualRun: Boolean) {
        val now = System.currentTimeMillis()
        if (!isManualRun) {
            val nextTrigger = TaskScheduler.computeNextTriggerMs(task.triggerAtMs, task.repeatMode)
            val updated = if (nextTrigger != null) {
                task.copy(
                    triggerAtMs = nextTrigger,
                    lastRunAtMs = now,
                    lastRunStatus = if (task.autoExecute) "RUNNING" else "REMINDED"
                )
            } else {
                task.copy(
                    isEnabled = false,
                    lastRunAtMs = now,
                    lastRunStatus = if (task.autoExecute) "RUNNING" else "REMINDED"
                )
            }
            repository.updateScheduledTask(updated)
            if (nextTrigger != null) {
                TaskScheduler.schedule(appContext, updated)
            }
        }

        if (task.autoExecute) {
            ActivityNotifier.notifyScheduledTask(
                context = appContext,
                enabled = true,
                taskId = task.id,
                title = task.title,
                message = "Starting: ${task.goal}"
            )
            val canControlScreen = ScreenPilotAccessibilityService.instance != null
            agentRunner.startTask(
                goal = task.goal,
                settings = settings.value,
                isPlanOnly = !canControlScreen,
                isScheduledTrigger = !isManualRun
            )
            repository.updateScheduledTask(
                (repository.getScheduledTaskById(task.id) ?: task).copy(
                    lastRunAtMs = now,
                    lastRunStatus = "COMPLETED"
                )
            )
        } else {
            ActivityNotifier.notifyScheduledTask(
                context = appContext,
                enabled = true,
                taskId = task.id,
                title = task.title,
                message = task.goal,
                isCompleted = true
            )
            speakWithHandsFreeHandoff(
                text = "Reminder: ${task.goal}",
                currentSettings = settings.value,
                forceSpeak = true
            )
            repository.logConversationMessage(
                role = "ASSISTANT",
                text = "Reminder: ${task.goal}",
                relatedStatus = "REMINDER"
            )
            repository.saveTaskRun(
                goal = "[Reminder] ${task.title}",
                status = "COMPLETED",
                isPlanOnly = true,
                modelUsed = "Scheduler",
                summary = task.goal,
                steps = emptyList()
            )
        }
    }

    fun setActivityNotificationsEnabled(enabled: Boolean) =
        settingsStore.updateActivityNotificationsEnabled(enabled)

    fun setAiProvider(provider: AiProvider) = settingsStore.updateAiProvider(provider)

    fun saveAndVerifyOpenRouterKey(rawKey: String) {
        val cleanKey = rawKey.trim()
        if (cleanKey.isEmpty()) {
            _openRouterKeyState.value = ApiKeyUiState(errorMessage = "Please enter your OpenRouter API key.")
            return
        }
        engineScope.launch {
            _openRouterKeyState.value = ApiKeyUiState(isLoadingModels = true)
            val result = planner.openRouterClient.verifyApiKey(cleanKey)
            result.onSuccess { status ->
                settingsStore.updateOpenRouterApiKey(cleanKey)
                settingsStore.updateAiProvider(AiProvider.OPENROUTER)
                _openRouterKeyState.value = ApiKeyUiState(
                    isLoadingModels = false,
                    statusMessage = status,
                    errorMessage = null
                )
            }.onFailure { err ->
                _openRouterKeyState.value = ApiKeyUiState(
                    isLoadingModels = false,
                    statusMessage = null,
                    errorMessage = err.localizedMessage ?: "Failed to verify OpenRouter API key."
                )
            }
        }
    }

    fun clearOpenRouterApiKey() {
        settingsStore.clearOpenRouterApiKey()
        _openRouterKeyState.value = ApiKeyUiState(statusMessage = "OpenRouter API key removed.")
    }

    fun selectModel(model: GeminiModelOption) = settingsStore.updateModel(model)

    fun saveAndLoadGeminiModels(rawKey: String) {
        val cleanKey = rawKey.trim()
        if (cleanKey.isEmpty()) {
            _apiKeyState.value = ApiKeyUiState(errorMessage = "Please enter your Gemini API key.")
            return
        }
        engineScope.launch {
            _apiKeyState.value = ApiKeyUiState(isLoadingModels = true)
            val result = planner.directClient.fetchModelCatalog(cleanKey)
            result.onSuccess { catalog ->
                val models = catalog.agentModels
                val ttsModels = catalog.ttsModelIds
                planner.directClient.clearCooldowns()
                voiceOutputManager.clearCooldowns()
                settingsStore.updateGeminiApiKey(cleanKey)
                val currentSelection = settings.value.selectedDirectModelId
                val resolvedSelection = if (models.any { it.id == currentSelection }) {
                    currentSelection
                } else {
                    models.first().id
                }
                settingsStore.updateDiscoveredModels(models, resolvedSelection, ttsModels)
                val ttsNote = if (ttsModels.isNotEmpty()) " • ${ttsModels.size} TTS" else ""
                _apiKeyState.value = ApiKeyUiState(
                    isLoadingModels = false,
                    statusMessage = "Connected • ${models.size} chat models$ttsNote available",
                    errorMessage = null,
                    cooldownModelIds = emptySet()
                )
            }.onFailure { err ->
                _apiKeyState.value = ApiKeyUiState(
                    isLoadingModels = false,
                    statusMessage = null,
                    errorMessage = err.localizedMessage ?: "Failed to verify API key."
                )
            }
        }
    }

    fun clearGeminiApiKey() {
        planner.directClient.clearCooldowns()
        voiceOutputManager.clearCooldowns()
        settingsStore.clearGeminiApiKey()
        _apiKeyState.value = ApiKeyUiState(statusMessage = "API key removed. Using Firebase mode.")
    }

    fun selectDirectModel(modelId: String) {
        settingsStore.updateDirectModel(modelId)
        refreshCooldowns()
    }

    fun setAutoRotateModels(enabled: Boolean) {
        settingsStore.updateAutoRotateModels(enabled)
    }

    fun refreshCooldowns() {
        voiceOutputManager.refreshVoiceLabel(settings.value)
        _apiKeyState.value = _apiKeyState.value.copy(
            cooldownModelIds = planner.directClient.getActiveCooldowns()
        )
    }

    fun setVisionEnabled(enabled: Boolean) = settingsStore.updateVisionEnabled(enabled)

    fun setConfirmSensitive(enabled: Boolean) = settingsStore.updateConfirmSensitive(enabled)

    fun setShowOverlay(enabled: Boolean) = settingsStore.updateShowOverlay(enabled)

    fun setRunUntilDone(enabled: Boolean) = settingsStore.updateRunUntilDone(enabled)

    fun setMaxSteps(steps: Int) = settingsStore.updateMaxSteps(steps)

    fun setStepDelayMs(delayMs: Long) = settingsStore.updateStepDelayMs(delayMs)

    fun setDarkTheme(enabled: Boolean) = settingsStore.updateDarkTheme(enabled)

    fun setAssistantName(name: String) = settingsStore.updateAssistantName(name)

    fun setVoiceRepliesEnabled(enabled: Boolean) {
        settingsStore.updateVoiceRepliesEnabled(enabled)
        if (!enabled) {
            bargeInMonitor.stopMonitoring()
            voiceOutputManager.stopSpeaking(notifyInterrupted = false)
            rearmHandsFreeIfEligible(delayMs = 180L)
        }
    }

    fun setSpeakProgressSteps(enabled: Boolean) = settingsStore.updateSpeakProgressSteps(enabled)

    fun setVoiceAutoRun(enabled: Boolean) = settingsStore.updateVoiceAutoRun(enabled)

    fun setHandsFreeLiveMode(enabled: Boolean) {
        _isBackgroundPaused.value = false
        settingsStore.updateHandsFreeLiveMode(enabled)
        syncBackgroundService(allowStartFromForeground = isAppInForeground)
        if (enabled) {
            rearmHandsFreeIfEligible(delayMs = 100L)
        } else {
            bargeInMonitor.stopMonitoring()
            voiceManager.pauseListening()
        }
    }

    fun setBackgroundListeningEnabled(enabled: Boolean) {
        _isBackgroundPaused.value = false
        settingsStore.updateBackgroundListeningEnabled(enabled)
        if (enabled && !settings.value.handsFreeLiveMode) {
            settingsStore.updateHandsFreeLiveMode(true)
        }
        syncBackgroundService(allowStartFromForeground = isAppInForeground)
        if (enabled) {
            rearmHandsFreeIfEligible(delayMs = 120L)
        }
    }

    fun setVoiceLanguage(language: AssistantLanguage) {
        settingsStore.updateVoiceLanguage(language)
        voiceOutputManager.refreshVoiceLabel(settings.value)
        if (settings.value.handsFreeLiveMode && canListenNow()) {
            rearmHandsFreeIfEligible(delayMs = 120L)
        }
    }

    fun selectVoice(voiceName: String) {
        settingsStore.updateSelectedVoiceName(voiceName)
        voiceOutputManager.refreshVoiceLabel(settings.value)
    }

    fun selectTtsEngine(engine: TtsEngineType) {
        voiceOutputManager.stopSpeaking(notifyInterrupted = false)
        settingsStore.updateTtsEngine(engine)
        if (engine == TtsEngineType.KOKORO) voiceOutputManager.downloadKokoro()
        voiceOutputManager.refreshVoiceLabel(settings.value)
    }

    fun selectSpeechEngine(useTinyAsr: Boolean) {
        voiceManager.pauseListening()
        settingsStore.updateUseTinyAsr(useTinyAsr)
        if (useTinyAsr) AsrModelStore.download(appContext)
        rearmHandsFreeIfEligible(delayMs = 150L)
    }

    fun selectSpeechLanguage(language: String) {
        voiceManager.pauseListening()
        settingsStore.updateSpeechLanguage(language)
        rearmHandsFreeIfEligible(delayMs = 150L)
    }

    fun selectKokoroVoice(voice: String) {
        settingsStore.updateKokoroVoice(voice)
        voiceOutputManager.refreshVoiceLabel(settings.value)
    }

    fun downloadKokoro() = voiceOutputManager.downloadKokoro()

    fun setVoiceExpression(expression: String) {
        settingsStore.updateVoiceExpression(expression)
        voiceOutputManager.refreshVoiceLabel(settings.value)
    }

    fun setVoicePitch(pitch: Float) = settingsStore.updateVoicePitch(pitch)

    fun setVoiceRate(rate: Float) = settingsStore.updateVoiceRate(rate)

    fun setOwnerName(name: String) = settingsStore.updateOwnerName(name)

    fun setVoiceOnlyMode(enabled: Boolean) = settingsStore.updateVoiceOnlyMode(enabled)

    companion object {
        @Volatile
        private var INSTANCE: MayaAssistantEngine? = null

        fun getInstance(context: Context): MayaAssistantEngine {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: MayaAssistantEngine(context.applicationContext).also {
                    INSTANCE = it
                }
            }
        }
    }
}
