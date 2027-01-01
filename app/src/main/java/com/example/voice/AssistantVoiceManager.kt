package com.example.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Base64
import android.util.Log
import com.example.agent.AssistantLanguage
import com.example.ai.DirectGeminiApiException
import com.example.data.AgentSettings
import com.example.voice.kokoro.KokoroModelStore
import com.example.voice.kokoro.KokoroTtsEngine
import com.example.voice.kokoro.canStartPlaying
import com.example.voice.kokoro.kokoroCanSpeak
import com.example.voice.kokoro.kokoroVoiceLabel
import com.example.voice.kokoro.splitForSpeech
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.InlineDataPart
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.SpeechConfig
import com.google.firebase.ai.type.Voice
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.sqrt

private const val TAG = "AssistantVoiceManager"
private const val GEMINI_API_BASE = "https://generativelanguage.googleapis.com/v1beta"
private const val TTS_CONNECT_TIMEOUT_MS = 8_000
private const val TTS_STREAM_READ_TIMEOUT_MS = 18_000
private const val TTS_UNARY_READ_TIMEOUT_MS = 22_000
private const val DEFAULT_PCM_RATE = 24_000

// Default to highest-throughput / highest-quota Gemini TTS model, then rotate automatically on 429.
const val DEFAULT_GEMINI_TTS_MODEL = "gemini-3.8-flash-lite-tts"
private val SEED_GEMINI_TTS_MODELS = listOf(
    "gemini-3.8-flash-lite-tts",
    "gemini-3.8-flash-tts",
    "gemini-3.1-flash-tts-preview",
    "gemini-2.5-flash-preview-tts"
)
const val DEFAULT_GEMINI_VOICE_NAME = "Lora"
const val DEFAULT_VOICE_EXPRESSION = "Friendly"

data class VoiceExpressionOption(
    val id: String,
    val label: String,
    val styleInstruction: String
)

val GEMINI_VOICE_EXPRESSIONS = listOf(
    VoiceExpressionOption("Friendly", "Friendly", "friendly"),
    VoiceExpressionOption("Warm", "Warm", "warm and caring"),
    VoiceExpressionOption("Cheerful", "Cheerful", "cheerful and excited"),
    VoiceExpressionOption("Calm", "Calm", "calm and soothing")
)

data class GeminiVoiceOption(
    val name: String,
    val description: String,
    val isDefault: Boolean = false
)

val GEMINI_TTS_VOICES = listOf(
    GeminiVoiceOption(
        name = "Lora",
        description = "Clear and friendly • Medium pitch",
        isDefault = true
    ),
    GeminiVoiceOption(
        name = "Kore",
        description = "Warm and bright • Firm clear tone"
    ),
    GeminiVoiceOption(
        name = "Aoede",
        description = "Soft and breezy • Natural conversational"
    ),
    GeminiVoiceOption(
        name = "Zephyr",
        description = "Bright and expressive • Friendly energy"
    ),
    GeminiVoiceOption(
        name = "Leda",
        description = "Youthful and gentle • Light tone"
    )
)

data class VoiceOutputState(
    val isReady: Boolean = true,
    val isSynthesizing: Boolean = false,
    val isSpeaking: Boolean = false,
    val activeVoiceLabel: String = "Lora • 3.8 Flash-Lite TTS",
    val lastSpokenText: String = "",
    val lastModelUsed: String = DEFAULT_GEMINI_TTS_MODEL,
    val switchedFromModelId: String? = null,
    val isCoolingDown: Boolean = false,
    val cooldownRemainingSeconds: Long = 0L,
    val cooldownModelIds: Set<String> = emptySet(),
    val errorMessage: String? = null,
    val kokoroInstalled: Boolean = false,
    /** Download percent while Kokoro files are being fetched, otherwise null. */
    val kokoroDownloadPercent: Int? = null,
    /** Why Kokoro was not used (download error, non-English text...). */
    val kokoroNote: String? = null
)

private class SpokenPiece(val pcm: ByteArray, val chars: Int, val workSeconds: Double)

private data class GeneratedAudio(
    val bytes: ByteArray,
    val mimeType: String,
    val modelUsed: String,
    val voiceUsed: String
)

private data class TtsRoutePreferences(
    val useStyleMetadata: Boolean,
    val preferStreaming: Boolean
)

private data class TtsCooldownEntry(
    val untilEpochMs: Long,
    val reason: String
)

private class AllTtsModelsCoolingDownException(
    val shortestWaitSeconds: Long,
    override val message: String
) : Exception(message)

/**
 * Low-latency Gemini TTS engine with:
 * 1. Highest-quota default model (gemini-3.8-flash-lite-tts) + live-discovered rotation queue.
 * 2. Thread-safe per-model cooldown manager that honors HTTP 429 retryDelay/daily quotas,
 *    skips limited models immediately, and NEVER double-retries unary after a 429/404.
 * 3. Direct SSE streaming into AudioTrack for fast playback + live PCM RMS mouthOpenness lip-sync.
 */
class AssistantVoiceManager(context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var synthesisJob: Job? = null
    @Volatile
    private var activeTrack: AudioTrack? = null
    @Volatile
    private var activeConnection: HttpURLConnection? = null
    private val modelRoutePrefs = ConcurrentHashMap<String, TtsRoutePreferences>()
    private val modelCooldowns = ConcurrentHashMap<String, TtsCooldownEntry>()
    @Volatile
    private var playbackGeneration = 0L
    private var onSpeechFinished: ((wasInterrupted: Boolean) -> Unit)? = null
    private val kokoroStore = KokoroModelStore(context)
    private val kokoroEngine = KokoroTtsEngine(context, kokoroStore)
    private var kokoroDownloadJob: Job? = null
    private var warmedVoice: String? = null
    @Volatile
    private var smoothedMouth = 0f

    private val _state = MutableStateFlow(VoiceOutputState(kokoroInstalled = kokoroStore.isInstalled()))
    val state: StateFlow<VoiceOutputState> = _state.asStateFlow()

    private val _mouthOpenness = MutableStateFlow(0f)
    val mouthOpenness: StateFlow<Float> = _mouthOpenness.asStateFlow()

    fun clearCooldowns() {
        modelCooldowns.clear()
        _state.value = _state.value.copy(
            isCoolingDown = false,
            cooldownRemainingSeconds = 0L,
            cooldownModelIds = emptySet(),
            errorMessage = if (_state.value.isCoolingDown) null else _state.value.errorMessage
        )
    }

    fun downloadKokoro() {
        if (kokoroDownloadJob?.isActive == true || kokoroStore.isInstalled()) return
        _state.value = _state.value.copy(kokoroDownloadPercent = 0, kokoroNote = null)
        kokoroDownloadJob = scope.launch {
            try {
                kokoroStore.download { percent ->
                    scope.launch {
                        if (_state.value.kokoroDownloadPercent != null) {
                            _state.value = _state.value.copy(kokoroDownloadPercent = percent)
                        }
                    }
                }
                _state.value = _state.value.copy(kokoroInstalled = true, kokoroDownloadPercent = null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Kokoro download failed", e)
                _state.value = _state.value.copy(
                    kokoroDownloadPercent = null,
                    kokoroNote = e.localizedMessage ?: "Kokoro download failed."
                )
            }
        }
    }

    private fun warmUpKokoro(voice: String) {
        if (warmedVoice == voice || !kokoroStore.isInstalled()) return
        warmedVoice = voice
        scope.launch(Dispatchers.Default) {
            try {
                kokoroEngine.warmUp(voice)
            } catch (t: Throwable) {
                // Speaking will try again and report the problem.
                Log.w(TAG, "Kokoro warm-up failed", t)
            }
        }
    }

    private suspend fun speakWithKokoro(gen: Long, text: String, voice: String, playbackSpeed: Float) =
        withContext(Dispatchers.IO) {
            // Pieces are generated one after another. Playback starts as soon as the
            // measured speed of this phone shows it will not have to stop midway.
            val sentences = splitForSpeech(text)
            val queue = Channel<SpokenPiece>(capacity = Channel.UNLIMITED)
            val startedAt = System.currentTimeMillis()
            val producer = launch {
                for (sentence in sentences) {
                    if (gen != playbackGeneration) break
                    val began = System.nanoTime()
                    val samples = kokoroEngine.synthesize(sentence, voice)
                    queue.send(
                        SpokenPiece(
                            pcm = samples?.let { floatToPcm16(it) } ?: ByteArray(0),
                            chars = sentence.length,
                            workSeconds = (System.nanoTime() - began) / 1e9
                        )
                    )
                }
                queue.close()
            }

            var track: AudioTrack? = null
            try {
                val waiting = ArrayList<ByteArray>()
                var received = 0
                var chars = 0
                var audioSeconds = 0.0
                var workSeconds = 0.0

                fun playWaiting() {
                    for (pcm in waiting) {
                        if (pcm.isEmpty() || gen != playbackGeneration) continue
                        val active = track ?: createStreamingTrack(DEFAULT_PCM_RATE, playbackSpeed).also {
                            track = it
                            activeTrack = it
                            it.play()
                            val waited = (System.currentTimeMillis() - startedAt) / 1000f
                            _state.value = _state.value.copy(
                                isSynthesizing = false,
                                isSpeaking = true,
                                errorMessage = null,
                                activeVoiceLabel = "${kokoroVoiceLabel(voice)} • Kokoro • ${"%.1f".format(waited)}s"
                            )
                        }
                        writePcmWithLipSync(gen, active, pcm, DEFAULT_PCM_RATE)
                    }
                    waiting.clear()
                }

                for (piece in queue) {
                    if (gen != playbackGeneration) break
                    received++
                    waiting += piece.pcm
                    if (piece.pcm.isNotEmpty()) {
                        chars += piece.chars
                        workSeconds += piece.workSeconds
                        audioSeconds += piece.pcm.size / (DEFAULT_PCM_RATE * 2.0)
                    }
                    val ready = track != null || (
                        chars > 0 && canStartPlaying(
                            bufferedSeconds = waiting.sumOf { it.size } / (DEFAULT_PCM_RATE * 2.0),
                            remainingChars = sentences.drop(received).map { it.length },
                            secondsPerChar = audioSeconds / chars,
                            costPerSecond = workSeconds / audioSeconds,
                            playbackRate = playbackSpeed.coerceIn(0.80f, 1.30f).toDouble()
                        )
                        )
                    if (ready) playWaiting()
                }
                playWaiting()
                val played = track
                check(played != null || gen != playbackGeneration) { "Kokoro could not read this text." }
                if (played != null && gen == playbackGeneration) {
                    // Short silence so the last syllable is not cut off.
                    writePcmWithLipSync(gen, played, ByteArray(DEFAULT_PCM_RATE / 2), DEFAULT_PCM_RATE)
                    awaitTrackDrain(gen, played)
                }
            } finally {
                producer.cancel()
                track?.let {
                    if (activeTrack === it) {
                        releaseAudioTrack()
                    } else {
                        try {
                            it.release()
                        } catch (_: Exception) {
                        }
                    }
                }
            }
        }

    private fun floatToPcm16(samples: FloatArray): ByteArray {
        val out = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach { out.putShort((it.coerceIn(-1f, 1f) * 32767f).toInt().toShort()) }
        return out.array()
    }

    fun getActiveCooldownIds(): Set<String> {
        val now = System.currentTimeMillis()
        modelCooldowns.entries.removeIf { it.value.untilEpochMs <= now }
        return modelCooldowns.keys.toSet()
    }

    fun refreshVoiceLabel(settings: AgentSettings) {
        if (settings.usingKokoro) warmUpKokoro(settings.kokoroVoice)
        val voice = settings.selectedVoiceName.ifBlank { DEFAULT_GEMINI_VOICE_NAME }
        val activeModel = _state.value.lastModelUsed.ifBlank { DEFAULT_GEMINI_TTS_MODEL }
        _state.value = _state.value.copy(
            isReady = true,
            activeVoiceLabel = if (settings.usingKokoro) {
                "${kokoroVoiceLabel(settings.kokoroVoice)} • Kokoro (offline)"
            } else {
                "$voice • ${settings.voiceExpression} • ${shortModelLabel(activeModel)}"
            },
            cooldownModelIds = getActiveCooldownIds()
        )
    }

    fun speak(
        text: String,
        settings: AgentSettings,
        forceSpeak: Boolean = false,
        onDone: ((wasInterrupted: Boolean) -> Unit)? = null
    ) {
        if (!forceSpeak && !settings.voiceRepliesEnabled) {
            onDone?.invoke(false)
            return
        }
        val cleaned = sanitizeForSpeech(text)
        if (cleaned.isBlank()) {
            onDone?.invoke(false)
            return
        }

        stopSpeaking(notifyInterrupted = false)
        val gen = ++playbackGeneration
        onSpeechFinished = onDone

        val preferredVoice = settings.selectedVoiceName.ifBlank { DEFAULT_GEMINI_VOICE_NAME }
        val expression = GEMINI_VOICE_EXPRESSIONS.firstOrNull {
            it.id.equals(settings.voiceExpression, ignoreCase = true)
        } ?: GEMINI_VOICE_EXPRESSIONS.first()

        val activeCooldowns = getActiveCooldownIds()
        val candidatePool = buildTtsCandidatePool(settings.discoveredTtsModels)
        val previewModel = candidatePool.firstOrNull { it !in activeCooldowns } ?: candidatePool.first()

        _state.value = _state.value.copy(
            isReady = true,
            isSynthesizing = true,
            isSpeaking = false,
            activeVoiceLabel = "$preferredVoice • ${expression.label} • ${shortModelLabel(previewModel)}",
            lastSpokenText = cleaned,
            cooldownModelIds = activeCooldowns,
            isCoolingDown = false,
            cooldownRemainingSeconds = 0L,
            errorMessage = null,
            kokoroNote = null
        )

        synthesisJob = scope.launch {
            try {
                var kokoroPlayed = false
                if (settings.usingKokoro) {
                    val problem = when {
                        !kokoroStore.isInstalled() -> "Kokoro is not downloaded yet."
                        !kokoroCanSpeak(cleaned) -> "Kokoro reads English only."
                        else -> null
                    }
                    if (problem == null) {
                        _state.value = _state.value.copy(
                            activeVoiceLabel = "${kokoroVoiceLabel(settings.kokoroVoice)} • Kokoro (offline)"
                        )
                        try {
                            speakWithKokoro(gen, cleaned, settings.kokoroVoice, settings.voiceRate)
                            kokoroPlayed = true
                        } catch (e: CancellationException) {
                            throw e
                        } catch (t: Throwable) {
                            // Includes native library load errors.
                            Log.e(TAG, "Kokoro TTS failed", t)
                            _state.value = _state.value.copy(
                                kokoroNote = "Kokoro failed (${t.message?.take(80)}). Used Gemini voice."
                            )
                        }
                    } else {
                        _state.value = _state.value.copy(kokoroNote = "$problem Used Gemini voice.")
                    }
                    if (gen != playbackGeneration) return@launch
                }

                val playedNaturally = if (kokoroPlayed) {
                    true
                } else if (settings.usingCustomApiKey) {
                    synthesizeAndStreamDirect(
                        gen = gen,
                        apiKey = settings.geminiApiKey,
                        text = cleaned,
                        preferredVoice = preferredVoice,
                        discoveredTtsModels = settings.discoveredTtsModels,
                        styleInstruction = expression.styleInstruction,
                        expressionLabel = expression.label,
                        playbackSpeed = settings.voiceRate
                    )
                } else {
                    val audio = synthesizeViaFirebase(
                        text = cleaned,
                        preferredVoice = preferredVoice,
                        discoveredTtsModels = settings.discoveredTtsModels
                    )
                    if (gen != playbackGeneration) return@launch
                    playFullAudioWithAudioTrack(
                        gen = gen,
                        bytes = audio.bytes,
                        mimeType = audio.mimeType,
                        modelUsed = audio.modelUsed,
                        voiceUsed = audio.voiceUsed,
                        expressionLabel = expression.label,
                        switchedFrom = null,
                        playbackSpeed = settings.voiceRate
                    )
                    true
                }

                if (gen == playbackGeneration && playedNaturally) {
                    _mouthOpenness.value = 0f
                    smoothedMouth = 0f
                    _state.value = _state.value.copy(
                        isSynthesizing = false,
                        isSpeaking = false,
                        cooldownModelIds = getActiveCooldownIds()
                    )
                    val cb = onSpeechFinished
                    onSpeechFinished = null
                    cb?.invoke(false)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: AllTtsModelsCoolingDownException) {
                if (gen != playbackGeneration) return@launch
                _mouthOpenness.value = 0f
                smoothedMouth = 0f
                _state.value = _state.value.copy(
                    isSynthesizing = false,
                    isSpeaking = false,
                    isCoolingDown = true,
                    cooldownRemainingSeconds = e.shortestWaitSeconds,
                    cooldownModelIds = getActiveCooldownIds(),
                    errorMessage = e.message
                )
                val cb = onSpeechFinished
                onSpeechFinished = null
                cb?.invoke(false)
            } catch (e: Exception) {
                if (gen != playbackGeneration) return@launch
                Log.e(TAG, "Gemini TTS failed", e)
                val friendlyError = when {
                    e.message.orEmpty().contains("App Check", ignoreCase = true) ->
                        "Add your Gemini API key in Settings to use live voice on standalone phones."
                    e is UnknownHostException ->
                        "No internet connection for Gemini voice."
                    e is SocketTimeoutException ->
                        "Voice connection timed out. Text reply is ready."
                    e is DirectGeminiApiException && e.statusCode == 429 ->
                        "All Gemini voice models hit free quota. Try again in a moment."
                    else -> e.localizedMessage?.take(140) ?: "Could not generate voice audio."
                }
                _mouthOpenness.value = 0f
                smoothedMouth = 0f
                _state.value = _state.value.copy(
                    isSynthesizing = false,
                    isSpeaking = false,
                    isCoolingDown = (e is DirectGeminiApiException && e.statusCode == 429),
                    cooldownModelIds = getActiveCooldownIds(),
                    errorMessage = friendlyError
                )
                val cb = onSpeechFinished
                onSpeechFinished = null
                cb?.invoke(false)
            }
        }
    }

    fun testVoice(settings: AgentSettings) {
        val sample = when (settings.replyLanguage) {
            AssistantLanguage.BENGALI ->
                "কিরে কি খবর কেমন আছিস? আমি ${settings.assistantName}, তোর পার্সোনাল এআই অ্যাসিস্ট্যান্ট।"
            AssistantLanguage.HINDI ->
                "नमस्ते! कैसे हो? मैं ${settings.assistantName} हूँ, तुम्हारी पर्सनल एआई असिस्टेंट।"
            AssistantLanguage.ENGLISH ->
                "Hi! I'm ${settings.assistantName}, speaking live with fast Gemini voice rotation."
            AssistantLanguage.AUTO ->
                "কিরে কি খবর কেমন আছিস? আমি ${settings.assistantName}, তোর পার্সোনাল এআই অ্যাসিস্ট্যান্ট।"
        }
        speak(sample, settings, forceSpeak = true)
    }

    fun stopSpeaking(notifyInterrupted: Boolean = true) {
        val wasActive = _state.value.isSpeaking || _state.value.isSynthesizing
        playbackGeneration++
        val cb = onSpeechFinished
        onSpeechFinished = null

        synthesisJob?.cancel()
        synthesisJob = null

        val conn = activeConnection
        activeConnection = null
        if (conn != null) {
            scope.launch(Dispatchers.IO) {
                try {
                    conn.disconnect()
                } catch (_: Exception) {
                }
            }
        }

        releaseAudioTrack()
        smoothedMouth = 0f
        _mouthOpenness.value = 0f
        _state.value = _state.value.copy(
            isSynthesizing = false,
            isSpeaking = false
        )

        if (notifyInterrupted && wasActive) {
            cb?.invoke(true)
        }
    }

    fun release() {
        stopSpeaking(notifyInterrupted = false)
        scope.cancel()
    }

    private fun buildTtsCandidatePool(discovered: List<String>): List<String> {
        val combined = buildList {
            discovered.forEach { id ->
                val clean = id.trim()
                if (clean.isNotBlank() && clean !in this) add(clean)
            }
            SEED_GEMINI_TTS_MODELS.forEach { id ->
                if (id !in this) add(id)
            }
        }
        return combined.sortedWith(compareBy({ ttsPriority(it) }, { it }))
    }

    private fun ttsPriority(modelId: String): Int {
        val lower = modelId.lowercase()
        return when {
            lower == "gemini-3.8-flash-lite-tts" -> 0
            "flash-lite" in lower && "tts" in lower -> 1
            lower == "gemini-3.8-flash-tts" -> 2
            "3.8" in lower && "flash" in lower -> 3
            "3.1" in lower && "flash" in lower -> 4
            "2.5" in lower && "flash" in lower -> 5
            "flash" in lower -> 6
            "pro" in lower -> 8
            else -> 10
        }
    }

    private fun shortModelLabel(modelId: String): String =
        modelId.removePrefix("gemini-").take(22)

    private fun recordCooldown(modelId: String, statusCode: Int, rawErrorBody: String, message: String) {
        val combined = "$rawErrorBody $message".lowercase()
        val parsedDelayMs = parseRetryDelayMs(rawErrorBody)
        val cooldownMs = when {
            statusCode == 404 || "not found" in combined || "deprecated" in combined -> 60 * 60_000L
            statusCode == 429 && ("day" in combined || "daily" in combined || "rpd" in combined) ->
                parsedDelayMs ?: (15 * 60_000L)
            statusCode == 429 -> parsedDelayMs ?: 60_000L
            statusCode == 503 || statusCode == 504 || statusCode == 500 -> 30_000L
            else -> 30_000L
        }
        val reason = when {
            statusCode == 404 -> "Unavailable"
            statusCode == 429 && ("day" in combined || "daily" in combined || "rpd" in combined) -> "Daily quota"
            statusCode == 429 -> "Rate limit"
            statusCode == 503 || statusCode == 504 -> "Overloaded"
            else -> "Cooldown"
        }
        modelCooldowns[modelId] = TtsCooldownEntry(
            untilEpochMs = System.currentTimeMillis() + cooldownMs,
            reason = reason
        )
        Log.w(TAG, "TTS cooldown set: $modelId -> $reason (${cooldownMs / 1000}s)")
    }

    private fun parseRetryDelayMs(errorBody: String): Long? {
        return try {
            val match = Regex("\"retryDelay\"\\s*:\\s*\"([\\d.]+)s\"").find(errorBody)
            val seconds = match?.groupValues?.getOrNull(1)?.toDoubleOrNull() ?: return null
            (seconds * 1000.0).toLong().coerceIn(10_000L, 60 * 60_000L)
        } catch (_: Exception) {
            null
        }
    }

    private fun shortestCooldownRemainingSeconds(models: List<String>): Long {
        val now = System.currentTimeMillis()
        val minRemaining = models.mapNotNull { modelCooldowns[it]?.untilEpochMs?.minus(now) }
            .filter { it > 0L }
            .minOrNull() ?: 60_000L
        return ((minRemaining + 999L) / 1000L).coerceAtLeast(1L)
    }

    private suspend fun synthesizeAndStreamDirect(
        gen: Long,
        apiKey: String,
        text: String,
        preferredVoice: String,
        discoveredTtsModels: List<String>,
        styleInstruction: String,
        expressionLabel: String,
        playbackSpeed: Float
    ): Boolean = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        val allModels = buildTtsCandidatePool(discoveredTtsModels)
        val now = System.currentTimeMillis()
        val healthyModels = allModels.filter { (modelCooldowns[it]?.untilEpochMs ?: 0L) <= now }

        if (healthyModels.isEmpty()) {
            val waitSec = shortestCooldownRemainingSeconds(allModels)
            throw AllTtsModelsCoolingDownException(
                shortestWaitSeconds = waitSec,
                message = formatCooldownMessage(waitSec)
            )
        }

        val initialModel = allModels.first()
        var lastError: Exception? = null
        var hitQuotaOrUnavailable = false

        for (modelName in healthyModels) {
            if (gen != playbackGeneration) return@withContext false
            val switchedFrom = if (modelName != initialModel) initialModel else null

            val prefs = modelRoutePrefs[modelName] ?: TtsRoutePreferences(
                useStyleMetadata = modelName.contains("3.8"),
                preferStreaming = true
            )

            // Build minimal attempts per model; on 429/404/401/403 we IMMEDIATELY move to the next model!
            val modelVariants = buildList {
                add(prefs)
                if (prefs.useStyleMetadata) {
                    add(prefs.copy(useStyleMetadata = false))
                }
                if (prefs.preferStreaming) {
                    add(TtsRoutePreferences(useStyleMetadata = false, preferStreaming = false))
                }
            }.distinct()

            var skipToNextModel = false
            for (variant in modelVariants) {
                if (gen != playbackGeneration) return@withContext false
                try {
                    if (variant.preferStreaming) {
                        val streamedAny = streamDirectTts(
                            gen = gen,
                            apiKey = cleanKey,
                            modelName = modelName,
                            voiceName = preferredVoice,
                            text = text,
                            styleInstruction = if (variant.useStyleMetadata) styleInstruction else null,
                            expressionLabel = expressionLabel,
                            switchedFrom = switchedFrom,
                            playbackSpeed = playbackSpeed
                        )
                        if (streamedAny) {
                            modelRoutePrefs[modelName] = variant
                            return@withContext true
                        }
                        // Stream opened cleanly with zero audio bytes — try next variant.
                        continue
                    } else {
                        val audio = callDirectTtsUnary(
                            gen = gen,
                            apiKey = cleanKey,
                            modelName = modelName,
                            voiceName = preferredVoice,
                            text = text,
                            styleInstruction = if (variant.useStyleMetadata) styleInstruction else null
                        )
                        if (gen != playbackGeneration) return@withContext false
                        modelRoutePrefs[modelName] = variant
                        playFullAudioWithAudioTrack(
                            gen = gen,
                            bytes = audio.bytes,
                            mimeType = audio.mimeType,
                            modelUsed = audio.modelUsed,
                            voiceUsed = audio.voiceUsed,
                            expressionLabel = expressionLabel,
                            switchedFrom = switchedFrom,
                            playbackSpeed = playbackSpeed
                        )
                        return@withContext true
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: DirectGeminiApiException) {
                    if (e.isInvalidKey) throw e
                    lastError = e
                    val code = e.statusCode
                    val msgLower = e.message.orEmpty().lowercase()

                    // Never waste extra calls retrying stream->unary on the same exhausted/unavailable model!
                    if (code == 429 || code == 404 || code == 503 || code == 504 ||
                        "quota" in msgLower || "resource_exhausted" in msgLower || "rate limit" in msgLower
                    ) {
                        recordCooldown(modelName, if (code == 0) 429 else code, e.rawBody, e.message.orEmpty())
                        hitQuotaOrUnavailable = true
                        skipToNextModel = true
                        break
                    }

                    // If server rejected the specific voice name, try Kore once before leaving model.
                    if (code == 400 && "voice" in msgLower && preferredVoice != "Kore") {
                        Log.w(TAG, "$modelName rejected voice=$preferredVoice; trying Kore")
                        try {
                            val audio = callDirectTtsUnary(
                                gen = gen,
                                apiKey = cleanKey,
                                modelName = modelName,
                                voiceName = "Kore",
                                text = text,
                                styleInstruction = null
                            )
                            if (gen != playbackGeneration) return@withContext false
                            playFullAudioWithAudioTrack(
                                gen = gen,
                                bytes = audio.bytes,
                                mimeType = audio.mimeType,
                                modelUsed = audio.modelUsed,
                                voiceUsed = audio.voiceUsed,
                                expressionLabel = expressionLabel,
                                switchedFrom = switchedFrom,
                                playbackSpeed = playbackSpeed
                            )
                            return@withContext true
                        } catch (fallbackErr: Exception) {
                            lastError = fallbackErr
                        }
                    }

                    Log.w(TAG, "Direct TTS variant failed ($modelName / $variant): ${e.message}")
                } catch (e: SocketTimeoutException) {
                    if (gen != playbackGeneration) return@withContext false
                    lastError = e
                    recordCooldown(modelName, 504, "", e.message.orEmpty())
                    hitQuotaOrUnavailable = true
                    skipToNextModel = true
                    break
                } catch (e: Exception) {
                    if (gen != playbackGeneration) return@withContext false
                    lastError = e
                    Log.w(TAG, "Direct TTS error ($modelName): ${e.message}")
                }
            }
            if (skipToNextModel) continue
        }

        if (hitQuotaOrUnavailable) {
            val waitSec = shortestCooldownRemainingSeconds(allModels)
            throw AllTtsModelsCoolingDownException(
                shortestWaitSeconds = waitSec,
                message = formatCooldownMessage(waitSec)
            )
        }

        throw lastError ?: IllegalStateException("Gemini TTS failed.")
    }

    private fun formatCooldownMessage(waitSec: Long): String {
        val waitLabel = if (waitSec >= 60L) {
            val mins = (waitSec + 59L) / 60L
            "${mins}m"
        } else {
            "${waitSec}s"
        }
        return "All Gemini voice quotas hit limit — retrying in ~$waitLabel. Text reply is ready!"
    }

    private suspend fun streamDirectTts(
        gen: Long,
        apiKey: String,
        modelName: String,
        voiceName: String,
        text: String,
        styleInstruction: String?,
        expressionLabel: String,
        switchedFrom: String?,
        playbackSpeed: Float
    ): Boolean {
        val payload = buildTtsPayload(text, voiceName, styleInstruction)
        var conn: HttpURLConnection? = null
        var track: AudioTrack? = null
        var streamedBytes = 0
        var isFirstChunk = true
        var sampleRate = DEFAULT_PCM_RATE
        var carryByte: Byte? = null

        try {
            val url = URL("$GEMINI_API_BASE/models/$modelName:streamGenerateContent?alt=sse")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = TTS_CONNECT_TIMEOUT_MS
                readTimeout = TTS_STREAM_READ_TIMEOUT_MS
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("x-goog-api-key", apiKey)
                setRequestProperty("Accept", "text/event-stream")
                setRequestProperty("Connection", "keep-alive")
            }
            activeConnection = conn

            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(payload.toString())
                writer.flush()
            }

            val code = conn.responseCode
            if (code !in 200..299) {
                val errBody = readStream(conn.errorStream)
                val apiMsg = extractErrorMessage(errBody, "HTTP $code")
                val invalidKey = code == 401 ||
                    apiMsg.contains("API_KEY_INVALID", ignoreCase = true) ||
                    (code == 403 && apiMsg.contains("API key", ignoreCase = true))
                throw TtsHttpException(
                    message = if (invalidKey) "Invalid Gemini API key: $apiMsg" else "$modelName stream TTS error ($code): $apiMsg",
                    statusCode = code,
                    isInvalidKey = invalidKey,
                    rawBody = errBody
                )
            }

            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                val dataBuffer = StringBuilder()
                while (gen == playbackGeneration) {
                    val line = reader.readLine() ?: break
                    if (line.startsWith("data:")) {
                        val part = line.removePrefix("data:").trim()
                        if (part.isNotEmpty() && part != "[DONE]") {
                            dataBuffer.append(part)
                        }
                    } else if (line.isBlank() && dataBuffer.isNotEmpty()) {
                        val jsonStr = dataBuffer.toString()
                        dataBuffer.setLength(0)
                        val chunk = extractFirstAudioChunk(jsonStr) ?: continue
                        val rawBytes = chunk.first
                        val mimeType = chunk.second

                        val pcmBytes: ByteArray
                        if (isFirstChunk) {
                            isFirstChunk = false
                            val parsed = unwrapWavIfPresent(rawBytes, mimeType)
                            pcmBytes = parsed.first
                            sampleRate = parsed.second
                            track = createStreamingTrack(sampleRate, playbackSpeed)
                            activeTrack = track
                            track.play()
                            _state.value = _state.value.copy(
                                isSynthesizing = false,
                                isSpeaking = true,
                                activeVoiceLabel = "$voiceName • $expressionLabel • ${shortModelLabel(modelName)}",
                                lastModelUsed = modelName,
                                switchedFromModelId = switchedFrom,
                                isCoolingDown = false,
                                cooldownRemainingSeconds = 0L,
                                cooldownModelIds = getActiveCooldownIds(),
                                errorMessage = null
                            )
                        } else {
                            pcmBytes = rawBytes
                        }

                        if (pcmBytes.isNotEmpty() && track != null) {
                            val aligned = alignToEvenPcm16(pcmBytes, carryByte)
                            carryByte = aligned.second
                            if (aligned.first.isNotEmpty()) {
                                streamedBytes += aligned.first.size
                                writePcmWithLipSync(gen, track, aligned.first, sampleRate)
                            }
                        }
                    }
                }

                if (gen == playbackGeneration && dataBuffer.isNotEmpty()) {
                    val chunk = extractFirstAudioChunk(dataBuffer.toString())
                    if (chunk != null) {
                        val pcmBytes = if (isFirstChunk) {
                            val parsed = unwrapWavIfPresent(chunk.first, chunk.second)
                            sampleRate = parsed.second
                            track = createStreamingTrack(sampleRate, playbackSpeed)
                            activeTrack = track
                            track.play()
                            _state.value = _state.value.copy(
                                isSynthesizing = false,
                                isSpeaking = true,
                                activeVoiceLabel = "$voiceName • $expressionLabel • ${shortModelLabel(modelName)}",
                                lastModelUsed = modelName,
                                switchedFromModelId = switchedFrom,
                                isCoolingDown = false,
                                cooldownRemainingSeconds = 0L,
                                cooldownModelIds = getActiveCooldownIds(),
                                errorMessage = null
                            )
                            parsed.first
                        } else {
                            chunk.first
                        }
                        val aligned = alignToEvenPcm16(pcmBytes, carryByte)
                        if (aligned.first.isNotEmpty() && track != null) {
                            streamedBytes += aligned.first.size
                            writePcmWithLipSync(gen, track, aligned.first, sampleRate)
                        }
                    }
                }
            }

            if (gen == playbackGeneration && track != null && streamedBytes > 0) {
                awaitTrackDrain(gen, track)
            }
            return streamedBytes > 0
        } finally {
            if (activeConnection === conn) activeConnection = null
            try {
                conn?.disconnect()
            } catch (_: Exception) {
            }
            if (activeTrack === track) {
                releaseAudioTrack()
            } else {
                try {
                    track?.stop()
                    track?.release()
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun callDirectTtsUnary(
        gen: Long,
        apiKey: String,
        modelName: String,
        voiceName: String,
        text: String,
        styleInstruction: String?
    ): GeneratedAudio {
        val payload = buildTtsPayload(text, voiceName, styleInstruction)
        var conn: HttpURLConnection? = null
        try {
            val url = URL("$GEMINI_API_BASE/models/$modelName:generateContent")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = TTS_CONNECT_TIMEOUT_MS
                readTimeout = TTS_UNARY_READ_TIMEOUT_MS
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("x-goog-api-key", apiKey)
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Connection", "keep-alive")
            }
            activeConnection = conn

            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(payload.toString())
                writer.flush()
            }

            if (gen != playbackGeneration) {
                throw CancellationException("TTS superseded")
            }

            val code = conn.responseCode
            val body = readStream(if (code in 200..299) conn.inputStream else conn.errorStream)

            if (code !in 200..299) {
                val apiMsg = extractErrorMessage(body, "HTTP $code")
                val invalidKey = code == 401 ||
                    apiMsg.contains("API_KEY_INVALID", ignoreCase = true) ||
                    (code == 403 && apiMsg.contains("API key", ignoreCase = true))
                throw TtsHttpException(
                    message = if (invalidKey) "Invalid Gemini API key: $apiMsg" else "$modelName TTS error ($code): $apiMsg",
                    statusCode = code,
                    isInvalidKey = invalidKey,
                    rawBody = body
                )
            }

            val chunk = extractFirstAudioChunk(body)
                ?: throw DirectGeminiApiException("Gemini TTS returned empty audio ($modelName).")

            return GeneratedAudio(
                bytes = chunk.first,
                mimeType = chunk.second,
                modelUsed = modelName,
                voiceUsed = voiceName
            )
        } finally {
            if (activeConnection === conn) activeConnection = null
            try {
                conn?.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    @OptIn(PublicPreviewAPI::class)
    private suspend fun synthesizeViaFirebase(
        text: String,
        preferredVoice: String,
        discoveredTtsModels: List<String>
    ): GeneratedAudio = withContext(Dispatchers.IO) {
        val pool = buildTtsCandidatePool(discoveredTtsModels)
        val now = System.currentTimeMillis()
        val healthy = pool.filter { (modelCooldowns[it]?.untilEpochMs ?: 0L) <= now }
            .ifEmpty {
                val waitSec = shortestCooldownRemainingSeconds(pool)
                throw AllTtsModelsCoolingDownException(
                    shortestWaitSeconds = waitSec,
                    message = formatCooldownMessage(waitSec)
                )
            }

        var lastError: Exception? = null
        var hitQuota = false
        for (modelName in healthy) {
            try {
                val model = Firebase.ai.generativeModel(
                    modelName = modelName,
                    generationConfig = generationConfig {
                        responseModalities = listOf(ResponseModality.AUDIO)
                        speechConfig = SpeechConfig(voice = Voice(preferredVoice))
                    }
                )
                val response = model.generateContent(content { text(text) })
                val audioPart = response.candidates
                    .firstOrNull()
                    ?.content
                    ?.parts
                    ?.filterIsInstance<InlineDataPart>()
                    ?.firstOrNull { it.inlineData.isNotEmpty() }
                    ?: throw IllegalStateException("No audio returned from $modelName.")

                return@withContext GeneratedAudio(
                    bytes = audioPart.inlineData,
                    mimeType = audioPart.mimeType,
                    modelUsed = modelName,
                    voiceUsed = preferredVoice
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                val msg = e.message.orEmpty()
                if (msg.contains("App Check", ignoreCase = true) || msg.contains("403")) {
                    throw e
                }
                if (msg.contains("429") || msg.contains("quota", ignoreCase = true)) {
                    recordCooldown(modelName, 429, "", msg)
                    hitQuota = true
                } else if (msg.contains("404") || msg.contains("not found", ignoreCase = true)) {
                    recordCooldown(modelName, 404, "", msg)
                }
                Log.w(TAG, "Firebase TTS attempt failed ($modelName): $msg")
            }
        }
        if (hitQuota) {
            val waitSec = shortestCooldownRemainingSeconds(pool)
            throw AllTtsModelsCoolingDownException(
                shortestWaitSeconds = waitSec,
                message = formatCooldownMessage(waitSec)
            )
        }
        throw lastError ?: IllegalStateException("Gemini TTS failed.")
    }

    private suspend fun playFullAudioWithAudioTrack(
        gen: Long,
        bytes: ByteArray,
        mimeType: String,
        modelUsed: String,
        voiceUsed: String,
        expressionLabel: String,
        switchedFrom: String?,
        playbackSpeed: Float
    ) = withContext(Dispatchers.IO) {
        val (pcmData, sampleRate) = unwrapWavIfPresent(bytes, mimeType)
        val evenSize = pcmData.size - (pcmData.size % 2)
        if (evenSize <= 0 || gen != playbackGeneration) return@withContext

        val track = createStreamingTrack(sampleRate, playbackSpeed)
        activeTrack = track
        try {
            track.play()
            _state.value = _state.value.copy(
                isSynthesizing = false,
                isSpeaking = true,
                activeVoiceLabel = "$voiceUsed • $expressionLabel • ${shortModelLabel(modelUsed)}",
                lastModelUsed = modelUsed,
                switchedFromModelId = switchedFrom,
                isCoolingDown = false,
                cooldownRemainingSeconds = 0L,
                cooldownModelIds = getActiveCooldownIds(),
                errorMessage = null
            )

            val sliceBytes = if (evenSize == pcmData.size) pcmData else pcmData.copyOf(evenSize)
            writePcmWithLipSync(gen, track, sliceBytes, sampleRate)
            if (gen == playbackGeneration) {
                awaitTrackDrain(gen, track)
            }
        } finally {
            if (activeTrack === track) {
                releaseAudioTrack()
            } else {
                try {
                    track.stop()
                    track.release()
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun createStreamingTrack(sampleRate: Int, playbackSpeed: Float): AudioTrack {
        val minBuffer = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(sampleRate / 10 * 2)

        val bufferSize = (minBuffer * 2).coerceAtLeast(4096)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(bufferSize)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        val clampedSpeed = playbackSpeed.coerceIn(0.80f, 1.30f)
        if (kotlin.math.abs(clampedSpeed - 1.0f) > 0.04f) {
            try {
                track.playbackParams = track.playbackParams.setSpeed(clampedSpeed)
            } catch (_: Exception) {
            }
        }
        return track
    }

    private fun writePcmWithLipSync(
        gen: Long,
        track: AudioTrack,
        pcm16: ByteArray,
        sampleRate: Int
    ) {
        val frameSamples = (sampleRate / 25).coerceAtLeast(480)
        val frameBytes = frameSamples * 2
        var offset = 0
        while (offset < pcm16.size && gen == playbackGeneration) {
            val len = minOf(frameBytes, pcm16.size - offset)
            val evenLen = len - (len % 2)
            if (evenLen <= 0) break

            val targetMouth = computeNormalizedRms(pcm16, offset, evenLen)
            smoothedMouth = if (targetMouth > smoothedMouth) {
                smoothedMouth * 0.25f + targetMouth * 0.75f
            } else {
                smoothedMouth * 0.55f + targetMouth * 0.45f
            }
            _mouthOpenness.value = if (smoothedMouth < 0.06f) 0f else smoothedMouth.coerceIn(0f, 1f)

            val written = track.write(pcm16, offset, evenLen)
            if (written < 0) {
                Log.w(TAG, "AudioTrack write error=$written")
                break
            }
            offset += if (written > 0) written else evenLen
        }
    }

    private fun awaitTrackDrain(gen: Long, track: AudioTrack) {
        var steps = 0
        while (gen == playbackGeneration && steps < 6) {
            smoothedMouth *= 0.45f
            _mouthOpenness.value = if (smoothedMouth < 0.05f) 0f else smoothedMouth
            try {
                Thread.sleep(28L)
            } catch (_: InterruptedException) {
                break
            }
            steps++
        }
        _mouthOpenness.value = 0f
        smoothedMouth = 0f
        try {
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                track.stop()
            }
        } catch (_: Exception) {
        }
    }

    private fun computeNormalizedRms(pcm16: ByteArray, offset: Int, length: Int): Float {
        var sumSq = 0.0
        var count = 0
        var i = offset
        val end = offset + length - 1
        while (i < end) {
            val lo = pcm16[i].toInt() and 0xFF
            val hi = pcm16[i + 1].toInt()
            val sample = (hi shl 8) or lo
            sumSq += (sample * sample).toDouble()
            count++
            i += 2
        }
        if (count == 0) return 0f
        val rms = sqrt(sumSq / count) / 32768.0
        return ((rms - 0.018) / 0.16).toFloat().coerceIn(0f, 1f)
    }

    private fun alignToEvenPcm16(chunk: ByteArray, carry: Byte?): Pair<ByteArray, Byte?> {
        val combined = if (carry != null) {
            ByteArray(chunk.size + 1).also {
                it[0] = carry
                System.arraycopy(chunk, 0, it, 1, chunk.size)
            }
        } else {
            chunk
        }
        return if (combined.size % 2 == 1) {
            combined.copyOf(combined.size - 1) to combined.last()
        } else {
            combined to null
        }
    }

    private fun unwrapWavIfPresent(bytes: ByteArray, mimeType: String): Pair<ByteArray, Int> {
        val fallbackRate = extractSampleRate(mimeType)
        if (bytes.size >= 44 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte()
        ) {
            val rate = ByteBuffer.wrap(bytes, 24, 4).order(ByteOrder.LITTLE_ENDIAN).int
                .takeIf { it in 8000..48000 } ?: fallbackRate
            var pos = 12
            while (pos + 8 <= bytes.size) {
                val id = String(bytes, pos, 4, Charsets.US_ASCII)
                val size = ByteBuffer.wrap(bytes, pos + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
                pos += 8
                if (id == "data") {
                    val dataEnd = if (size > 0 && pos + size <= bytes.size) pos + size else bytes.size
                    return bytes.copyOfRange(pos, dataEnd) to rate
                }
                pos += size.coerceAtLeast(0)
            }
            return bytes.copyOfRange(44, bytes.size) to rate
        }
        return bytes to fallbackRate
    }

    private fun extractFirstAudioChunk(jsonBody: String): Pair<ByteArray, String>? {
        return try {
            val root = JSONObject(jsonBody)
            val parts = root.optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?: return null
            for (i in 0 until parts.length()) {
                val inline = parts.optJSONObject(i)?.optJSONObject("inlineData") ?: continue
                val b64 = inline.optString("data", "")
                val mime = inline.optString("mimeType", "audio/pcm;rate=24000")
                if (b64.isNotBlank()) {
                    val decoded = Base64.decode(b64, Base64.DEFAULT)
                    if (decoded.isNotEmpty()) return decoded to mime
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun buildTtsPayload(
        text: String,
        voiceName: String,
        styleInstruction: String?
    ): JSONObject {
        val partObj = JSONObject().put("text", text).apply {
            if (!styleInstruction.isNullOrBlank()) {
                put("speechMetadata", JSONObject().put("style", styleInstruction))
            }
        }
        return JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put("parts", JSONArray().put(partObj))
                )
            )
            put(
                "generationConfig",
                JSONObject()
                    .put("responseModalities", JSONArray().put("AUDIO"))
                    .put(
                        "speechConfig",
                        JSONObject().put(
                            "voiceConfig",
                            JSONObject().put(
                                "prebuiltVoiceConfig",
                                JSONObject().put("voiceName", voiceName)
                            )
                        )
                    )
            )
        }
    }

    private fun releaseAudioTrack() {
        val track = activeTrack
        activeTrack = null
        if (track != null) {
            try {
                track.pause()
                track.flush()
                track.stop()
            } catch (_: Exception) {
            }
            try {
                track.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun extractSampleRate(mimeType: String): Int {
        val match = Regex("rate=(\\d+)", RegexOption.IGNORE_CASE).find(mimeType)
        return match?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceIn(8000, 48000) ?: DEFAULT_PCM_RATE
    }

    private fun sanitizeForSpeech(raw: String): String {
        return raw
            .replace(Regex("```[\\s\\S]*?```"), " ")
            .replace(Regex("[*_`#~>•→←↑↓]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(280)
    }

    private fun readStream(stream: InputStream?): String {
        if (stream == null) return ""
        return BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
    }

    private fun extractErrorMessage(body: String, fallback: String): String {
        return try {
            JSONObject(body).optJSONObject("error")?.optString("message", fallback)?.ifBlank { fallback }
                ?: fallback
        } catch (_: Exception) {
            body.take(180).ifBlank { fallback }
        }
    }
}

private class TtsHttpException(
    message: String,
    statusCode: Int,
    isInvalidKey: Boolean,
    val rawBody: String
) : DirectGeminiApiException(message, statusCode, isInvalidKey)

private val DirectGeminiApiException.rawBody: String
    get() = (this as? TtsHttpException)?.rawBody.orEmpty()
