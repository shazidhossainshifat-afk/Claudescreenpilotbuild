package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.example.data.TtsEngineType
import com.example.agent.AgentRunState
import com.example.agent.AiProvider
import com.example.agent.AssistantLanguage
import com.example.agent.GeminiModelOption
import com.example.data.AgentSettings
import com.example.data.ConversationMessageEntity
import com.example.data.QuickCommandEntity
import com.example.data.ScheduledTaskEntity
import com.example.data.TaskRecordEntity
import com.example.data.UserMemoryEntity
import com.example.voice.ApiKeyUiState
import com.example.voice.MayaAssistantEngine
import com.example.voice.VoiceInputState
import com.example.voice.VoiceOutputState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ActivityFilter(val label: String) {
    ALL("All"),
    COMPLETED("Done"),
    FAILED("Failed"),
    PLANS("Plans")
}

/**
 * Thin ViewModel bridge over the app-scoped [MayaAssistantEngine].
 * Does NOT release the engine in [onCleared] so background voice listening,
 * speaking, and Accessibility automation continue seamlessly across apps.
 */
class ScreenPilotViewModel(application: Application) : AndroidViewModel(application) {

    private val engine = MayaAssistantEngine.getInstance(application)

    val voiceOutputState: StateFlow<VoiceOutputState> = engine.voiceOutputState
    val mouthOpenness: StateFlow<Float> = engine.mouthOpenness
    val apiKeyState: StateFlow<ApiKeyUiState> = engine.apiKeyState
    val openRouterKeyState: StateFlow<ApiKeyUiState> = engine.openRouterKeyState
    val commandInput: StateFlow<String> = engine.commandInput
    val isPlanOnlyMode: StateFlow<Boolean> = engine.isPlanOnlyMode
    val isServiceEnabledInSettings: StateFlow<Boolean> = engine.isServiceEnabledInSettings
    val hasMicPermission: StateFlow<Boolean> = engine.hasMicPermission
    val isServiceConnected: StateFlow<Boolean> = engine.isServiceConnected
    val activePackage: StateFlow<String> = engine.activePackage
    val runState: StateFlow<AgentRunState> = engine.runState
    val settings: StateFlow<AgentSettings> = engine.settings
    val taskRecords: StateFlow<List<TaskRecordEntity>> = engine.taskRecords
    val quickCommands: StateFlow<List<QuickCommandEntity>> = engine.quickCommands
    val memories: StateFlow<List<UserMemoryEntity>> = engine.memories
    val scheduledTasks: StateFlow<List<ScheduledTaskEntity>> = engine.scheduledTasks
    val conversations: StateFlow<List<ConversationMessageEntity>> = engine.conversations
    val voiceState: StateFlow<VoiceInputState> = engine.voiceState
    val isBackgroundServiceRunning: StateFlow<Boolean> = engine.isBackgroundServiceRunning
    val isBackgroundPaused: StateFlow<Boolean> = engine.isBackgroundPaused

    private val _activityFilter = MutableStateFlow(ActivityFilter.ALL)
    val activityFilter: StateFlow<ActivityFilter> = _activityFilter.asStateFlow()

    fun onAppForegroundChanged(inForeground: Boolean) = engine.onAppForegroundChanged(inForeground)

    fun refreshSystemPermissions() = engine.refreshSystemPermissions()

    fun updateCommandInput(text: String) = engine.updateCommandInput(text)

    fun setPlanOnlyMode(planOnly: Boolean) = engine.setPlanOnlyMode(planOnly)

    fun setActivityFilter(filter: ActivityFilter) {
        _activityFilter.value = filter
    }

    fun launchCommand(goalOverride: String? = null, forcePlanOnly: Boolean? = null) =
        engine.launchCommand(goalOverride, forcePlanOnly)

    fun stopAgent() = engine.stopAgent()

    fun respondToConfirmation(approved: Boolean) = engine.respondToConfirmation(approved)

    fun dismissRunBanner() = engine.dismissRunBanner()

    fun startVoiceListening() = engine.startVoiceListening()

    fun stopVoiceListening() = engine.stopVoiceListening()

    fun clearVoiceError() = engine.clearVoiceError()

    fun testAssistantVoice() = engine.testAssistantVoice()

    fun stopSpeaking() = engine.stopSpeaking()

    fun replayLastReply() = engine.replayLastReply()

    fun refreshAssistantVoices() = engine.refreshAssistantVoices()

    fun addQuickCommand(title: String, prompt: String) = engine.addQuickCommand(title, prompt)

    fun deleteQuickCommand(id: Long) = engine.deleteQuickCommand(id)

    fun deleteTaskRecord(id: Long) = engine.deleteTaskRecord(id)

    fun clearAllHistory() = engine.clearAllHistory()

    fun addMemory(category: String, content: String) = engine.addMemory(category, content, source = "USER")

    fun updateMemory(memory: UserMemoryEntity) = engine.updateMemory(memory)

    fun deleteMemory(id: Long) = engine.deleteMemory(id)

    fun clearAllMemories() = engine.clearAllMemories()

    fun deleteConversationMessage(id: Long) = engine.deleteConversationMessage(id)

    fun clearAllConversations() = engine.clearAllConversations()

    fun addScheduledTask(
        title: String,
        goal: String,
        triggerAtMs: Long,
        repeatMode: String,
        autoExecute: Boolean
    ) = engine.addScheduledTask(title, goal, triggerAtMs, repeatMode, autoExecute)

    fun toggleScheduledTask(task: ScheduledTaskEntity, enabled: Boolean) =
        engine.toggleScheduledTask(task, enabled)

    fun deleteScheduledTask(id: Long) = engine.deleteScheduledTask(id)

    fun runScheduledTaskNow(task: ScheduledTaskEntity) = engine.runScheduledTaskNow(task)

    fun setActivityNotificationsEnabled(enabled: Boolean) =
        engine.setActivityNotificationsEnabled(enabled)

    fun setAiProvider(provider: AiProvider) = engine.setAiProvider(provider)

    fun saveAndVerifyOpenRouterKey(rawKey: String) = engine.saveAndVerifyOpenRouterKey(rawKey)

    fun clearOpenRouterApiKey() = engine.clearOpenRouterApiKey()

    fun selectModel(model: GeminiModelOption) = engine.selectModel(model)

    fun saveAndLoadGeminiModels(rawKey: String) = engine.saveAndLoadGeminiModels(rawKey)

    fun clearGeminiApiKey() = engine.clearGeminiApiKey()

    fun selectDirectModel(modelId: String) = engine.selectDirectModel(modelId)

    fun setAutoRotateModels(enabled: Boolean) = engine.setAutoRotateModels(enabled)

    fun refreshCooldowns() = engine.refreshCooldowns()

    fun setVisionEnabled(enabled: Boolean) = engine.setVisionEnabled(enabled)

    fun setConfirmSensitive(enabled: Boolean) = engine.setConfirmSensitive(enabled)

    fun setShowOverlay(enabled: Boolean) = engine.setShowOverlay(enabled)

    fun setRunUntilDone(enabled: Boolean) = engine.setRunUntilDone(enabled)

    fun setMaxSteps(steps: Int) = engine.setMaxSteps(steps)

    fun setStepDelayMs(delayMs: Long) = engine.setStepDelayMs(delayMs)

    fun setDarkTheme(enabled: Boolean) = engine.setDarkTheme(enabled)

    fun setAssistantName(name: String) = engine.setAssistantName(name)

    fun setVoiceRepliesEnabled(enabled: Boolean) = engine.setVoiceRepliesEnabled(enabled)

    fun setSpeakProgressSteps(enabled: Boolean) = engine.setSpeakProgressSteps(enabled)

    fun setVoiceAutoRun(enabled: Boolean) = engine.setVoiceAutoRun(enabled)

    fun setHandsFreeLiveMode(enabled: Boolean) = engine.setHandsFreeLiveMode(enabled)

    fun setBackgroundListeningEnabled(enabled: Boolean) = engine.setBackgroundListeningEnabled(enabled)

    fun resumeBackgroundListening() = engine.resumeBackgroundListening()

    fun setVoiceLanguage(language: AssistantLanguage) = engine.setVoiceLanguage(language)

    fun selectVoice(voiceName: String) = engine.selectVoice(voiceName)

    fun selectTtsEngine(type: TtsEngineType) = engine.selectTtsEngine(type)

    fun selectKokoroVoice(voice: String) = engine.selectKokoroVoice(voice)
    fun selectSpeechEngine(useTinyAsr: Boolean) = engine.selectSpeechEngine(useTinyAsr)
    fun selectSpeechLanguage(language: String) = engine.selectSpeechLanguage(language)

    fun downloadKokoro() = engine.downloadKokoro()

    fun setVoiceExpression(expression: String) = engine.setVoiceExpression(expression)

    fun setVoicePitch(pitch: Float) = engine.setVoicePitch(pitch)

    fun setVoiceRate(rate: Float) = engine.setVoiceRate(rate)

    fun setOwnerName(name: String) = engine.setOwnerName(name)

    fun setVoiceOnlyMode(enabled: Boolean) = engine.setVoiceOnlyMode(enabled)
}
