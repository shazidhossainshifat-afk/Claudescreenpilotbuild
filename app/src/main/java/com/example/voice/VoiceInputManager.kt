package com.example.voice

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import com.example.voice.asr.TinyAsrRecognizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val TAG = "VoiceInputManager"

data class VoiceInputState(
    val isListening: Boolean = false,
    val isReadyForSpeech: Boolean = false,
    val isContinuousMode: Boolean = false,
    val partialText: String = "",
    val micLevel: Float = 0f,
    val errorMessage: String? = null
)

class VoiceInputManager(
    context: Context,
    /** The TinyASR language ("auto", "bn", "en"), or null to use the phone's recognizer. */
    private val tinyAsrLanguage: () -> String?,
    private val onFinalResult: (String) -> Unit
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private var recognizer: SpeechRecognizer? = null
    private var sessionToken = 0
    private var pendingRestartRunnable: Runnable? = null
    private var activeLanguageTag = ""
    private var keepAlive = false
    private var isBackgroundMode = false
    private var lastPartialText = ""
    private var consecutiveErrors = 0

    private val tinyAsr = TinyAsrRecognizer(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var tinyJob: Job? = null
    private var tinyFinish: AtomicBoolean? = null

    private val useTinyAsr: Boolean
        get() = tinyAsrLanguage() != null && tinyAsr.isReady

    private val _state = MutableStateFlow(VoiceInputState())
    val state: StateFlow<VoiceInputState> = _state.asStateFlow()

    val isAvailable: Boolean
        get() = SpeechRecognizer.isRecognitionAvailable(appContext)

    /**
     * Starts listening for speech. When [continuous] is true, the recognizer stays
     * hands-free and silently re-arms itself after silence, timeouts, or no-match
     * until [pauseListening] / [stopListening] is called.
     */
    fun startListening(
        languageTag: String = "",
        continuous: Boolean = false,
        backgroundMode: Boolean = false,
        delayMs: Long = 0L
    ) {
        mainHandler.post {
            clearPendingRestart()

            if (!useTinyAsr && !isAvailable) {
                _state.value = VoiceInputState(
                    isListening = false,
                    isContinuousMode = continuous,
                    errorMessage = "Speech recognition is not available on this device."
                )
                return@post
            }

            keepAlive = continuous
            isBackgroundMode = backgroundMode
            activeLanguageTag = languageTag.trim()
            lastPartialText = ""
            consecutiveErrors = 0
            val token = ++sessionToken

            destroyRecognizer()
            _state.value = VoiceInputState(
                isListening = true,
                isReadyForSpeech = false,
                isContinuousMode = continuous,
                partialText = "",
                micLevel = 0f,
                errorMessage = null
            )

            scheduleSessionStart(token, delayMs)
        }
    }

    /**
     * Stops the current utterance and optionally disables continuous auto-restart.
     */
    fun stopListening() {
        mainHandler.post {
            keepAlive = false
            clearPendingRestart()
            // TinyASR: let it finish what was said so far; it delivers the text itself.
            tinyFinish?.set(true)
            tinyFinish = null
            tinyJob = null
            val salvaged = lastPartialText.trim()
            lastPartialText = ""
            sessionToken++
            destroyRecognizer()
            _state.value = VoiceInputState(
                isListening = false,
                isReadyForSpeech = false,
                isContinuousMode = false
            )
            if (salvaged.isNotBlank()) {
                onFinalResult(salvaged)
            }
        }
    }

    /**
     * Temporarily releases the microphone (e.g., while TTS speaks or app backgrounds)
     * without permanently turning off continuous mode preference.
     */
    fun pauseListening() {
        mainHandler.post {
            keepAlive = false
            clearPendingRestart()
            lastPartialText = ""
            sessionToken++
            destroyRecognizer()
            _state.value = VoiceInputState(
                isListening = false,
                isReadyForSpeech = false,
                isContinuousMode = false,
                errorMessage = null
            )
        }
    }

    fun clearError() {
        _state.value = _state.value.copy(errorMessage = null)
    }

    fun release() {
        mainHandler.post {
            keepAlive = false
            clearPendingRestart()
            sessionToken++
            destroyRecognizer()
        }
    }

    private fun scheduleSessionStart(token: Int, delayMs: Long) {
        val runnable = Runnable {
            pendingRestartRunnable = null
            if (token != sessionToken) return@Runnable
            startRecognizerSession(token)
        }
        if (delayMs > 0L) {
            pendingRestartRunnable = runnable
            mainHandler.postDelayed(runnable, delayMs)
        } else {
            runnable.run()
        }
    }

    private fun isPhoneCallActive(): Boolean {
        val mode = audioManager?.mode ?: AudioManager.MODE_NORMAL
        return mode == AudioManager.MODE_IN_CALL ||
            mode == AudioManager.MODE_IN_COMMUNICATION ||
            mode == AudioManager.MODE_RINGTONE
    }

    private fun startRecognizerSession(token: Int) {
        // Yield politely while a phone call or VoIP call is using the microphone.
        if (keepAlive && isPhoneCallActive()) {
            _state.value = _state.value.copy(
                isListening = true,
                isReadyForSpeech = false,
                isContinuousMode = true,
                micLevel = 0f,
                errorMessage = null
            )
            scheduleSessionStart(++sessionToken, 2_200L)
            return
        }

        if (useTinyAsr) {
            startTinyAsrSession(token)
            return
        }

        try {
            val instance = SpeechRecognizer.createSpeechRecognizer(appContext).apply {
                setRecognitionListener(createListener(token))
            }
            recognizer = instance

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 1200L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1900L)

                // Leaving EXTRA_LANGUAGE unset in Auto mode allows multilingual voice typing (BN + EN).
                if (activeLanguageTag.isNotBlank()) {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, activeLanguageTag)
                }
            }
            instance.startListening(intent)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to start SpeechRecognizer", e)
            destroyRecognizer()
            if (keepAlive) {
                consecutiveErrors++
                val retryMs = if (isBackgroundMode) {
                    minOf(4_000L, 650L * consecutiveErrors.coerceAtLeast(1))
                } else {
                    600L
                }
                if (isBackgroundMode || consecutiveErrors <= 4) {
                    scheduleSessionStart(++sessionToken, retryMs)
                    return
                }
            }
            _state.value = VoiceInputState(
                isListening = false,
                isContinuousMode = keepAlive,
                errorMessage = e.localizedMessage ?: "Unable to start microphone."
            )
        }
    }

    private fun startTinyAsrSession(token: Int) {
        val language = tinyAsrLanguage() ?: return
        val finish = AtomicBoolean(false)
        tinyFinish = finish
        tinyJob = scope.launch {
            // True when the user pressed stop: the text is still wanted although the session ended.
            fun wanted() = token == sessionToken || finish.get()
            try {
                val audio = tinyAsr.record(
                    timeoutMs = if (keepAlive) 0L else 8_000L,
                    finishNow = { finish.get() },
                    onReady = {
                        mainHandler.post {
                            if (token == sessionToken) {
                                _state.value = _state.value.copy(isListening = true, isReadyForSpeech = true)
                            }
                        }
                    },
                    onLevel = { level ->
                        mainHandler.post {
                            if (token == sessionToken) _state.value = _state.value.copy(micLevel = level)
                        }
                    }
                )
                if (!wanted()) return@launch
                var text = ""
                if (audio != null) {
                    if (token == sessionToken) {
                        _state.value = _state.value.copy(isReadyForSpeech = false, micLevel = 0f, partialText = "…")
                    }
                    text = tinyAsr.transcribe(audio, language)
                }
                if (!wanted()) return@launch
                consecutiveErrors = 0
                if (token == sessionToken) {
                    _state.value = _state.value.copy(
                        isListening = false, isReadyForSpeech = false, partialText = "", micLevel = 0f
                    )
                }
                if (text.isNotBlank()) {
                    onFinalResult(text)
                } else if (keepAlive && token == sessionToken) {
                    _state.value = _state.value.copy(isListening = true)
                    scheduleSessionStart(++sessionToken, 200L)
                } else if (token == sessionToken) {
                    _state.value = VoiceInputState(errorMessage = "Didn't catch that. Try speaking again.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.w(TAG, "TinyASR failed", e)
                if (token == sessionToken) {
                    _state.value = VoiceInputState(errorMessage = e.localizedMessage ?: "Speech recognition failed.")
                }
            }
        }
    }

    private fun clearPendingRestart() {
        pendingRestartRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingRestartRunnable = null
    }

    private fun destroyRecognizer() {
        tinyJob?.cancel()
        tinyJob = null
        tinyFinish = null
        val current = recognizer
        recognizer = null
        if (current != null) {
            try {
                current.cancel()
            } catch (_: Exception) {
            }
            try {
                current.destroy()
            } catch (_: Exception) {
            }
        }
    }

    private fun createListener(token: Int) = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            if (token != sessionToken) return
            consecutiveErrors = 0
            _state.value = _state.value.copy(
                isListening = true,
                isReadyForSpeech = true,
                isContinuousMode = keepAlive,
                errorMessage = null
            )
        }

        override fun onBeginningOfSpeech() {
            if (token != sessionToken) return
            _state.value = _state.value.copy(
                isListening = true,
                isReadyForSpeech = true
            )
        }

        override fun onRmsChanged(rmsdB: Float) {
            if (token != sessionToken) return
            val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
            _state.value = _state.value.copy(micLevel = normalized)
        }

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            if (token != sessionToken) return
            _state.value = _state.value.copy(isReadyForSpeech = false, micLevel = 0f)
        }

        override fun onError(error: Int) {
            if (token != sessionToken) return

            val salvaged = lastPartialText.trim()
            lastPartialText = ""
            if (salvaged.isNotBlank() &&
                (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
            ) {
                consecutiveErrors = 0
                destroyRecognizer()
                _state.value = _state.value.copy(
                    isListening = keepAlive,
                    isReadyForSpeech = false,
                    partialText = "",
                    micLevel = 0f,
                    errorMessage = null
                )
                onFinalResult(salvaged)
                return
            }

            destroyRecognizer()

            // In always-on hands-free mode, silence/no-match/busy/transient audio errors
            // restart silently with polite escalating backoff (never killing background ears).
            val recoverable = error == SpeechRecognizer.ERROR_NO_MATCH ||
                error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
                error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                error == SpeechRecognizer.ERROR_CLIENT ||
                (isBackgroundMode && (
                    error == SpeechRecognizer.ERROR_AUDIO ||
                        error == SpeechRecognizer.ERROR_NETWORK ||
                        error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT
                    ))

            if (keepAlive && recoverable) {
                val isSilence = error == SpeechRecognizer.ERROR_NO_MATCH ||
                    error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                if (isSilence) {
                    consecutiveErrors = 0
                } else {
                    consecutiveErrors = (consecutiveErrors + 1).coerceAtMost(8)
                }
                val backoffMs = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                        if (isBackgroundMode) 280L else 220L
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
                        minOf(3_500L, 450L + consecutiveErrors * 350L)
                    SpeechRecognizer.ERROR_AUDIO ->
                        minOf(4_000L, 700L + consecutiveErrors * 550L)
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                        minOf(5_000L, 1_500L + consecutiveErrors * 600L)
                    else ->
                        minOf(3_000L, 550L + consecutiveErrors * 250L)
                }
                _state.value = VoiceInputState(
                    isListening = true,
                    isReadyForSpeech = false,
                    isContinuousMode = true,
                    partialText = "",
                    micLevel = 0f,
                    errorMessage = null
                )
                scheduleSessionStart(++sessionToken, backoffMs)
                return
            }

            val msg = when (error) {
                SpeechRecognizer.ERROR_AUDIO -> "Audio recording error."
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required."
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                    "Network error during voice capture."
                SpeechRecognizer.ERROR_NO_MATCH -> "Didn't catch that. Try speaking again."
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected."
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognizer is busy."
                else -> "Voice input error ($error)."
            }
            _state.value = VoiceInputState(
                isListening = false,
                isReadyForSpeech = false,
                isContinuousMode = false,
                errorMessage = msg
            )
        }

        override fun onResults(results: Bundle?) {
            if (token != sessionToken) return
            consecutiveErrors = 0
            val text = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull { !it.isNullOrBlank() }
                ?.trim()
                ?: lastPartialText.trim()
            lastPartialText = ""
            destroyRecognizer()

            if (text.isNotBlank()) {
                _state.value = _state.value.copy(
                    isListening = false,
                    isReadyForSpeech = false,
                    partialText = "",
                    micLevel = 0f,
                    errorMessage = null
                )
                onFinalResult(text)
            } else if (keepAlive) {
                scheduleSessionStart(++sessionToken, 200L)
            } else {
                _state.value = VoiceInputState(isListening = false, partialText = "")
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (token != sessionToken) return
            val text = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull { !it.isNullOrBlank() }
                ?.trim()
                .orEmpty()
            if (text.isNotBlank()) {
                lastPartialText = text
                _state.value = _state.value.copy(partialText = text, isReadyForSpeech = true)
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }
}
