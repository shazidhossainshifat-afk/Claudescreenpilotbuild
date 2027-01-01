package com.example.data

import android.content.Context
import com.example.agent.AiProvider
import com.example.agent.AssistantLanguage
import com.example.agent.DiscoveredGeminiModel
import com.example.agent.GeminiModelOption
import com.example.agent.OPENROUTER_DEFAULT_MODEL_ID
import com.example.voice.kokoro.DEFAULT_KOKORO_VOICE
import com.example.voice.kokoro.kokoroVoiceLabel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

enum class TtsEngineType { GEMINI, KOKORO }

data class AgentSettings(
    val ttsEngine: TtsEngineType = TtsEngineType.GEMINI,
    val kokoroVoice: String = DEFAULT_KOKORO_VOICE,
    val aiProvider: AiProvider = AiProvider.GEMINI,
    val openRouterApiKey: String = "",
    val selectedModel: GeminiModelOption = GeminiModelOption.HYDROGEN,
    val geminiApiKey: String = "",
    val selectedDirectModelId: String = "",
    val discoveredModels: List<DiscoveredGeminiModel> = emptyList(),
    val discoveredTtsModels: List<String> = emptyList(),
    val autoRotateModels: Boolean = true,
    val visionEnabled: Boolean = true,
    val confirmSensitiveActions: Boolean = true,
    val showFloatingOverlay: Boolean = true,
    val runUntilDone: Boolean = true,
    val maxSteps: Int = 15,
    val stepDelayMs: Long = 1000L,
    val darkTheme: Boolean = true,
    val assistantName: String = "Maya",
    val voiceRepliesEnabled: Boolean = true,
    val speakProgressSteps: Boolean = false,
    val voiceAutoRun: Boolean = true,
    val voiceLanguage: AssistantLanguage = AssistantLanguage.AUTO,
    /** True: TinyASR turns your speech into text; false: the phone's recognizer. */
    val useTinyAsr: Boolean = false,
    val speechLanguage: String = "auto",
    val selectedVoiceName: String = "Lora",
    val voiceExpression: String = "Friendly",
    val voicePitch: Float = 1.0f,
    val voiceRate: Float = 1.0f,
    val ownerName: String = "",
    val voiceOnlyMode: Boolean = false,
    val handsFreeLiveMode: Boolean = true,
    val backgroundListeningEnabled: Boolean = true,
    val activityNotificationsEnabled: Boolean = true,
    val interactionStreak: Int = 1
) {
    val usingKokoro: Boolean get() = ttsEngine == TtsEngineType.KOKORO

    /** Kokoro speaks only English, so replies are written in English while it is selected. */
    val replyLanguage: AssistantLanguage
        get() = if (usingKokoro) AssistantLanguage.ENGLISH else voiceLanguage

    val activeVoiceName: String
        get() = if (usingKokoro) kokoroVoiceLabel(kokoroVoice) else selectedVoiceName.ifBlank { "Lora" }

    val usingCustomApiKey: Boolean get() = geminiApiKey.isNotBlank()
    val usingOpenRouter: Boolean get() = aiProvider == AiProvider.OPENROUTER

    val activeModelShortLabel: String
        get() = when {
            usingOpenRouter -> OPENROUTER_DEFAULT_MODEL_ID
            usingCustomApiKey -> selectedDirectModelId.ifBlank {
                discoveredModels.firstOrNull()?.id ?: "auto"
            }.removePrefix("gemini-").take(18)
            else -> selectedModel.shortName
        }

    val activeModelDisplayLabel: String
        get() = when {
            usingOpenRouter -> "Free Models Router"
            usingCustomApiKey -> discoveredModels.firstOrNull { it.id == selectedDirectModelId }?.displayName
                ?: selectedDirectModelId.ifBlank { "Auto Gemini" }
            else -> selectedModel.displayName
        }
}

class AgentSettingsStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(
        "screenpilot_settings",
        Context.MODE_PRIVATE
    )

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AgentSettings> = _settings.asStateFlow()

    private fun load(): AgentSettings = AgentSettings(
        ttsEngine = runCatching {
            TtsEngineType.valueOf(prefs.getString(KEY_TTS_ENGINE, null) ?: TtsEngineType.GEMINI.name)
        }.getOrDefault(TtsEngineType.GEMINI),
        kokoroVoice = prefs.getString(KEY_KOKORO_VOICE, DEFAULT_KOKORO_VOICE) ?: DEFAULT_KOKORO_VOICE,
        aiProvider = runCatching {
            AiProvider.valueOf(prefs.getString(KEY_AI_PROVIDER, AiProvider.GEMINI.name) ?: AiProvider.GEMINI.name)
        }.getOrDefault(AiProvider.GEMINI),
        openRouterApiKey = prefs.getString(KEY_OPENROUTER_API_KEY, "") ?: "",
        selectedModel = GeminiModelOption.fromId(
            prefs.getString(KEY_MODEL, GeminiModelOption.HYDROGEN.modelId)
                ?: GeminiModelOption.HYDROGEN.modelId
        ),
        geminiApiKey = prefs.getString(KEY_API_KEY, "") ?: "",
        selectedDirectModelId = prefs.getString(KEY_DIRECT_MODEL, "") ?: "",
        discoveredModels = decodeModels(prefs.getString(KEY_DISCOVERED_MODELS, "[]") ?: "[]"),
        discoveredTtsModels = decodeStringList(prefs.getString(KEY_DISCOVERED_TTS_MODELS, "[]") ?: "[]"),
        autoRotateModels = prefs.getBoolean(KEY_AUTO_ROTATE, true),
        visionEnabled = prefs.getBoolean(KEY_VISION, true),
        confirmSensitiveActions = prefs.getBoolean(KEY_CONFIRM_SENSITIVE, true),
        showFloatingOverlay = prefs.getBoolean(KEY_OVERLAY, true),
        runUntilDone = prefs.getBoolean(KEY_RUN_UNTIL_DONE, true),
        maxSteps = prefs.getInt(KEY_MAX_STEPS, 15).coerceIn(5, 50),
        stepDelayMs = prefs.getLong(KEY_STEP_DELAY, 1000L).coerceIn(600L, 2500L),
        darkTheme = prefs.getBoolean(KEY_DARK_THEME, true),
        assistantName = prefs.getString(KEY_ASSISTANT_NAME, "Maya")?.ifBlank { "Maya" } ?: "Maya",
        voiceRepliesEnabled = prefs.getBoolean(KEY_VOICE_REPLIES, true),
        speakProgressSteps = prefs.getBoolean(KEY_SPEAK_PROGRESS, false),
        voiceAutoRun = prefs.getBoolean(KEY_VOICE_AUTO_RUN, true),
        voiceLanguage = runCatching {
            AssistantLanguage.valueOf(
                prefs.getString(KEY_VOICE_LANGUAGE, AssistantLanguage.AUTO.name) ?: AssistantLanguage.AUTO.name
            )
        }.getOrDefault(AssistantLanguage.AUTO),
        useTinyAsr = prefs.getBoolean("use_tiny_asr", false),
        speechLanguage = prefs.getString("speech_language", "auto") ?: "auto",
        selectedVoiceName = prefs.getString(KEY_VOICE_NAME, "Lora").orEmpty().let { saved ->
            // Migrate away from legacy Android TextToSpeech voice IDs (which contain hyphens/underscores)
            if (saved.isBlank() || '-' in saved || '_' in saved) "Lora" else saved
        },
        voiceExpression = prefs.getString(KEY_VOICE_EXPRESSION, "Friendly")?.ifBlank { "Friendly" } ?: "Friendly",
        voicePitch = prefs.getFloat(KEY_VOICE_PITCH, 1.0f).coerceIn(0.85f, 1.40f),
        voiceRate = prefs.getFloat(KEY_VOICE_RATE, 1.0f).coerceIn(0.75f, 1.30f),
        ownerName = prefs.getString(KEY_OWNER_NAME, "") ?: "",
        voiceOnlyMode = prefs.getBoolean(KEY_VOICE_ONLY_MODE, false),
        handsFreeLiveMode = prefs.getBoolean(KEY_HANDS_FREE_LIVE, true),
        backgroundListeningEnabled = prefs.getBoolean(KEY_BACKGROUND_LISTENING, true),
        activityNotificationsEnabled = prefs.getBoolean(KEY_ACTIVITY_NOTIFICATIONS, true),
        interactionStreak = updateAndReadStreak()
    )

    private fun updateAndReadStreak(): Int {
        val todayEpoch = System.currentTimeMillis() / 86_400_000L
        val lastDay = prefs.getLong(KEY_LAST_ACTIVE_DAY, -1L)
        val currentStreak = prefs.getInt(KEY_STREAK, 0)
        val newStreak = when {
            lastDay == todayEpoch -> currentStreak.coerceAtLeast(1)
            lastDay == todayEpoch - 1L -> (currentStreak + 1).coerceAtLeast(1)
            else -> 1
        }
        if (lastDay != todayEpoch || currentStreak != newStreak) {
            prefs.edit()
                .putLong(KEY_LAST_ACTIVE_DAY, todayEpoch)
                .putInt(KEY_STREAK, newStreak)
                .apply()
        }
        return newStreak
    }

    fun updateAiProvider(provider: AiProvider) = update {
        prefs.edit().putString(KEY_AI_PROVIDER, provider.name).apply()
        it.copy(aiProvider = provider)
    }

    fun updateOpenRouterApiKey(key: String) = update {
        val cleaned = key.trim()
        prefs.edit().putString(KEY_OPENROUTER_API_KEY, cleaned).apply()
        it.copy(openRouterApiKey = cleaned)
    }

    fun clearOpenRouterApiKey() = update {
        prefs.edit().remove(KEY_OPENROUTER_API_KEY).apply()
        it.copy(openRouterApiKey = "")
    }

    fun updateModel(model: GeminiModelOption) = update {
        prefs.edit().putString(KEY_MODEL, model.modelId).apply()
        it.copy(selectedModel = model)
    }

    fun updateGeminiApiKey(key: String) = update {
        val cleaned = key.trim()
        prefs.edit().putString(KEY_API_KEY, cleaned).apply()
        it.copy(geminiApiKey = cleaned)
    }

    fun clearGeminiApiKey() = update {
        prefs.edit()
            .remove(KEY_API_KEY)
            .remove(KEY_DIRECT_MODEL)
            .remove(KEY_DISCOVERED_MODELS)
            .remove(KEY_DISCOVERED_TTS_MODELS)
            .apply()
        it.copy(
            geminiApiKey = "",
            selectedDirectModelId = "",
            discoveredModels = emptyList(),
            discoveredTtsModels = emptyList()
        )
    }

    fun updateDirectModel(modelId: String) = update {
        prefs.edit().putString(KEY_DIRECT_MODEL, modelId).apply()
        it.copy(selectedDirectModelId = modelId)
    }

    fun updateDiscoveredModels(
        models: List<DiscoveredGeminiModel>,
        selectedId: String,
        ttsModels: List<String> = _settings.value.discoveredTtsModels
    ) = update {
        prefs.edit()
            .putString(KEY_DISCOVERED_MODELS, encodeModels(models))
            .putString(KEY_DISCOVERED_TTS_MODELS, JSONArray(ttsModels).toString())
            .putString(KEY_DIRECT_MODEL, selectedId)
            .apply()
        it.copy(
            discoveredModels = models,
            discoveredTtsModels = ttsModels,
            selectedDirectModelId = selectedId
        )
    }

    fun updateAutoRotateModels(enabled: Boolean) = update {
        prefs.edit().putBoolean(KEY_AUTO_ROTATE, enabled).apply()
        it.copy(autoRotateModels = enabled)
    }

    fun updateVisionEnabled(enabled: Boolean) = update {
        prefs.edit().putBoolean(KEY_VISION, enabled).apply()
        it.copy(visionEnabled = enabled)
    }

    fun updateConfirmSensitive(enabled: Boolean) = update {
        prefs.edit().putBoolean(KEY_CONFIRM_SENSITIVE, enabled).apply()
        it.copy(confirmSensitiveActions = enabled)
    }

    fun updateShowOverlay(enabled: Boolean) = update {
        prefs.edit().putBoolean(KEY_OVERLAY, enabled).apply()
        it.copy(showFloatingOverlay = enabled)
    }

    fun updateRunUntilDone(enabled: Boolean) = update {
        prefs.edit().putBoolean(KEY_RUN_UNTIL_DONE, enabled).apply()
        it.copy(runUntilDone = enabled)
    }

    fun updateMaxSteps(steps: Int) = update {
        val clamped = steps.coerceIn(5, 50)
        prefs.edit().putInt(KEY_MAX_STEPS, clamped).apply()
        it.copy(maxSteps = clamped)
    }

    fun updateStepDelayMs(delayMs: Long) = update {
        val clamped = delayMs.coerceIn(600L, 2500L)
        prefs.edit().putLong(KEY_STEP_DELAY, clamped).apply()
        it.copy(stepDelayMs = clamped)
    }

    fun updateDarkTheme(enabled: Boolean) = update {
        prefs.edit().putBoolean(KEY_DARK_THEME, enabled).apply()
        it.copy(darkTheme = enabled)
    }

    fun updateAssistantName(name: String) = update {
        val cleaned = name.trim().take(18).ifBlank { "Maya" }
        prefs.edit().putString(KEY_ASSISTANT_NAME, cleaned).apply()
        it.copy(assistantName = cleaned)
    }

    fun updateVoiceRepliesEnabled(enabled: Boolean) = update {
        prefs.edit().putBoolean(KEY_VOICE_REPLIES, enabled).apply()
        it.copy(voiceRepliesEnabled = enabled)
    }

    fun updateSpeakProgressSteps(enabled: Boolean) = update {
        prefs.edit().putBoolean(KEY_SPEAK_PROGRESS, enabled).apply()
        it.copy(speakProgressSteps = enabled)
    }

    fun updateVoiceAutoRun(enabled: Boolean) = update {
        prefs.edit().putBoolean(KEY_VOICE_AUTO_RUN, enabled).apply()
        it.copy(voiceAutoRun = enabled)
    }

    fun updateVoiceLanguage(language: AssistantLanguage) = update {
        prefs.edit()
            .putString(KEY_VOICE_LANGUAGE, language.name)
            .apply()
        it.copy(voiceLanguage = language)
    }

    fun updateUseTinyAsr(enabled: Boolean) = update {
        prefs.edit().putBoolean("use_tiny_asr", enabled).apply()
        it.copy(useTinyAsr = enabled)
    }

    fun updateSpeechLanguage(language: String) = update {
        prefs.edit().putString("speech_language", language).apply()
        it.copy(speechLanguage = language)
    }

    fun updateSelectedVoiceName(voiceName: String) = update {
        val cleaned = voiceName.trim().ifBlank { "Lora" }
        prefs.edit().putString(KEY_VOICE_NAME, cleaned).apply()
        it.copy(selectedVoiceName = cleaned)
    }

    fun updateTtsEngine(engine: TtsEngineType) = update {
        prefs.edit().putString(KEY_TTS_ENGINE, engine.name).apply()
        it.copy(ttsEngine = engine)
    }

    fun updateKokoroVoice(voice: String) = update {
        prefs.edit().putString(KEY_KOKORO_VOICE, voice).apply()
        it.copy(kokoroVoice = voice)
    }

    fun updateVoiceExpression(expression: String) = update {
        val cleaned = expression.trim().ifBlank { "Friendly" }
        prefs.edit().putString(KEY_VOICE_EXPRESSION, cleaned).apply()
        it.copy(voiceExpression = cleaned)
    }

    fun updateVoicePitch(pitch: Float) = update {
        val clamped = pitch.coerceIn(0.85f, 1.40f)
        prefs.edit().putFloat(KEY_VOICE_PITCH, clamped).apply()
        it.copy(voicePitch = clamped)
    }

    fun updateVoiceRate(rate: Float) = update {
        val clamped = rate.coerceIn(0.75f, 1.30f)
        prefs.edit().putFloat(KEY_VOICE_RATE, clamped).apply()
        it.copy(voiceRate = clamped)
    }

    fun updateOwnerName(name: String) = update {
        val cleaned = name.trim().take(20)
        prefs.edit().putString(KEY_OWNER_NAME, cleaned).apply()
        it.copy(ownerName = cleaned)
    }

    fun updateVoiceOnlyMode(enabled: Boolean) = update {
        prefs.edit().putBoolean(KEY_VOICE_ONLY_MODE, enabled).apply()
        it.copy(voiceOnlyMode = enabled)
    }

    fun updateHandsFreeLiveMode(enabled: Boolean) = update {
        prefs.edit().putBoolean(KEY_HANDS_FREE_LIVE, enabled).apply()
        it.copy(handsFreeLiveMode = enabled)
    }

    fun updateBackgroundListeningEnabled(enabled: Boolean) = update {
        prefs.edit().putBoolean(KEY_BACKGROUND_LISTENING, enabled).apply()
        it.copy(backgroundListeningEnabled = enabled)
    }

    fun updateActivityNotificationsEnabled(enabled: Boolean) = update {
        prefs.edit().putBoolean(KEY_ACTIVITY_NOTIFICATIONS, enabled).apply()
        it.copy(activityNotificationsEnabled = enabled)
    }

    private fun update(transform: (AgentSettings) -> AgentSettings) {
        _settings.value = transform(_settings.value)
    }

    private fun encodeModels(models: List<DiscoveredGeminiModel>): String {
        val arr = JSONArray()
        models.forEach { m ->
            arr.put(
                JSONObject()
                    .put("id", m.id)
                    .put("displayName", m.displayName)
                    .put("description", m.description)
                    .put("tierHint", m.tierHint)
                    .put("inputTokenLimit", m.inputTokenLimit)
            )
        }
        return arr.toString()
    }

    private fun decodeModels(json: String): List<DiscoveredGeminiModel> {
        return try {
            val arr = JSONArray(json)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id", "").trim()
                    if (id.isNotBlank()) {
                        add(
                            DiscoveredGeminiModel(
                                id = id,
                                displayName = o.optString("displayName", id),
                                description = o.optString("description", ""),
                                tierHint = o.optString("tierHint", "Free tier"),
                                inputTokenLimit = o.optInt("inputTokenLimit", 0)
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun decodeStringList(json: String): List<String> {
        return try {
            val arr = JSONArray(json)
            buildList {
                for (i in 0 until arr.length()) {
                    val value = arr.optString(i, "").trim()
                    if (value.isNotBlank()) add(value)
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    companion object {
        private const val KEY_AI_PROVIDER = "ai_provider"
        private const val KEY_OPENROUTER_API_KEY = "openrouter_api_key"
        private const val KEY_MODEL = "selected_model"
        private const val KEY_API_KEY = "gemini_api_key"
        private const val KEY_DIRECT_MODEL = "selected_direct_model"
        private const val KEY_DISCOVERED_MODELS = "discovered_models_json"
        private const val KEY_DISCOVERED_TTS_MODELS = "discovered_tts_models_json"
        private const val KEY_AUTO_ROTATE = "auto_rotate_models"
        private const val KEY_VISION = "vision_enabled"
        private const val KEY_CONFIRM_SENSITIVE = "confirm_sensitive"
        private const val KEY_OVERLAY = "show_overlay"
        private const val KEY_RUN_UNTIL_DONE = "run_until_done"
        private const val KEY_MAX_STEPS = "max_steps"
        private const val KEY_STEP_DELAY = "step_delay_ms"
        private const val KEY_DARK_THEME = "dark_theme"
        private const val KEY_ASSISTANT_NAME = "assistant_name"
        private const val KEY_VOICE_REPLIES = "voice_replies_enabled"
        private const val KEY_SPEAK_PROGRESS = "speak_progress_steps"
        private const val KEY_VOICE_AUTO_RUN = "voice_auto_run"
        private const val KEY_VOICE_LANGUAGE = "voice_language"
        private const val KEY_TTS_ENGINE = "tts_engine"
        private const val KEY_KOKORO_VOICE = "kokoro_voice"
        private const val KEY_VOICE_NAME = "selected_voice_name"
        private const val KEY_VOICE_EXPRESSION = "voice_expression"
        private const val KEY_VOICE_PITCH = "voice_pitch"
        private const val KEY_VOICE_RATE = "voice_rate"
        private const val KEY_OWNER_NAME = "owner_name"
        private const val KEY_VOICE_ONLY_MODE = "voice_only_mode"
        private const val KEY_HANDS_FREE_LIVE = "hands_free_live_mode"
        private const val KEY_BACKGROUND_LISTENING = "background_listening_enabled"
        private const val KEY_ACTIVITY_NOTIFICATIONS = "activity_notifications_enabled"
        private const val KEY_STREAK = "interaction_streak"
        private const val KEY_LAST_ACTIVE_DAY = "last_active_day"
    }
}
