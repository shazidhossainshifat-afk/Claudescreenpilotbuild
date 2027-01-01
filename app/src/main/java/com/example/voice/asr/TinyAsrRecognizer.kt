package com.example.voice.asr

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.util.concurrent.Executors
import kotlin.math.sqrt

private const val SAMPLE_RATE = 16_000

/** Records one utterance and turns it into text on the phone, in Bengali or English. */
class TinyAsrRecognizer(context: Context) {

    private val appContext = context.applicationContext

    // The native library is used from this one thread only.
    private val nativeThread = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val models = HashMap<String, Long>()
    private var detector = 0L
    private var lastLanguage = "bn"

    val isReady: Boolean
        get() = AsrModelStore.isInstalled(appContext) && TinyAsrNative.available

    private fun path(name: String) = AsrModelStore.file(appContext, name).absolutePath

    /**
     * Records until the speaker stops, or [finishNow] turns true. Returns null when nothing was said
     * within [timeoutMs] (0 = wait for ever) or the coroutine is cancelled.
     */
    @SuppressLint("MissingPermission")
    suspend fun record(
        timeoutMs: Long,
        finishNow: () -> Boolean,
        onReady: () -> Unit,
        onLevel: (Float) -> Unit
    ): FloatArray? = withContext(Dispatchers.IO) {
        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        check(minBuffer > 0) { "Microphone does not support 16 kHz audio." }
        SileroVad(path("silero_vad.onnx")).use { vad ->
            val record = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuffer, SAMPLE_RATE * 2)
            )
            try {
                check(record.state == AudioRecord.STATE_INITIALIZED) { "Microphone is not available." }
                record.startRecording()
                onReady()
                val endpointer = SpeechEndpointer()
                val pcm = ShortArray(ASR_FRAME)
                var waited = 0L
                while (currentCoroutineContext().isActive) {
                    if (finishNow()) return@use endpointer.finish()
                    var filled = 0
                    while (filled < ASR_FRAME) {
                        val read = record.read(pcm, filled, ASR_FRAME - filled)
                        check(read > 0) { "Audio recording error." }
                        filled += read
                    }
                    val frame = FloatArray(ASR_FRAME) { pcm[it] / 32768f }
                    var sum = 0f
                    for (v in frame) sum += v * v
                    onLevel((sqrt(sum / ASR_FRAME) * 8f).coerceIn(0f, 1f))
                    val utterance = endpointer.add(frame, vad.probability(frame))
                    if (utterance != null) return@use utterance
                    if (!endpointer.started) {
                        waited += ASR_FRAME * 1000L / SAMPLE_RATE
                        if (timeoutMs in 1..waited) return@use null
                    }
                }
                null
            } finally {
                runCatching { record.stop() }
                record.release()
            }
        }
    }

    /** [language] is "bn", "en" or "auto". */
    suspend fun transcribe(audio: FloatArray, language: String): String = withContext(nativeThread) {
        val chosen = if (language == "auto") detectLanguage(audio) else language
        val file = if (chosen == "bn") "bn.tzf" else "en-ru-uk.tzf"
        val model = models.getOrPut(file) {
            TinyAsrNative.loadModel(path(file), path("silero_vad.onnx"))
        }
        parseTranscript(String(TinyAsrNative.transcribe(model, chosen, audio), Charsets.UTF_8))
    }

    // Called on nativeThread only.
    private fun detectLanguage(audio: FloatArray): String {
        if (detector == 0L) {
            detector = TinyAsrNative.loadDetector(path("tinylid.bin"), path("silero_vad.onnx"))
        }
        val parts = TinyAsrNative.detect(detector, audio, "bn,en").split(' ')
        // The detector only chooses between the two; keep the last one when it hears no speech.
        if (parts[0] == "bn" || parts[0] == "en") lastLanguage = parts[0]
        return lastLanguage
    }

    private fun parseTranscript(lines: String): String {
        val words = StringBuilder()
        for (line in lines.lineSequence().filter { it.isNotBlank() }) {
            val pieces = JSONArray(line)
            for (i in 0 until pieces.length()) {
                val text = pieces.getJSONObject(i).optString("text").trim()
                if (text.isNotEmpty()) words.append(text).append(' ')
            }
        }
        return words.toString().trim()
    }
}
