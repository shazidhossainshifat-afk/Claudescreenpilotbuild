package com.example.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.sqrt

private const val TAG = "VoiceBargeInMonitor"
private const val SAMPLE_RATE = 16_000
private const val WARMUP_MS = 480L
private const val CONSECUTIVE_HITS_REQUIRED = 5 // ~200ms sustained human speech

/**
 * Lightweight voice-activity detector used ONLY while the assistant is speaking
 * in hands-free mode. Uses VOICE_COMMUNICATION + AcousticEchoCanceler so the
 * assistant's own speaker output doesn't falsely self-interrupt, while the user
 * speaking over her immediately cuts off playback and opens full speech capture.
 */
class VoiceBargeInMonitor(
    private val onUserInterrupted: () -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var monitorJob: Job? = null
    @Volatile
    private var activeRecord: AudioRecord? = null

    fun startMonitoring(backgroundMode: Boolean = false) {
        stopMonitoring()
        monitorJob = scope.launch {
            runDetectorLoop(backgroundMode)
        }
    }

    fun stopMonitoring() {
        val job = monitorJob
        monitorJob = null
        job?.cancel()
        releaseRecord()
    }

    fun release() {
        stopMonitoring()
        scope.cancel()
    }

    @SuppressLint("MissingPermission")
    private fun runDetectorLoop(backgroundMode: Boolean) {
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) return

        val chunkSamples = SAMPLE_RATE / 25 // 40ms frames
        val bufferSize = maxOf(minBuf * 2, chunkSamples * 4)

        val record = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize
            )
        } catch (e: Exception) {
            Log.w(TAG, "Unable to create AudioRecord for barge-in", e)
            return
        }

        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            return
        }

        var echoCanceler: AcousticEchoCanceler? = null
        val hasAec = try {
            if (AcousticEchoCanceler.isAvailable()) {
                echoCanceler = AcousticEchoCanceler.create(record.audioSessionId)?.apply {
                    enabled = true
                }
                echoCanceler?.enabled == true
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }

        activeRecord = record
        val pcmBuffer = ShortArray(chunkSamples)
        var ambientFloor = 0.015
        var consecutiveHits = 0
        val startMs = System.currentTimeMillis()
        var triggered = false

        try {
            record.startRecording()
            while (scope.isActive && activeRecord === record) {
                val read = record.read(pcmBuffer, 0, pcmBuffer.size)
                if (read <= 0) continue

                var sumSq = 0.0
                for (i in 0 until read) {
                    val v = pcmBuffer[i].toDouble()
                    sumSq += v * v
                }
                val rms = sqrt(sumSq / read) / 32768.0
                val elapsed = System.currentTimeMillis() - startMs

                // During the warm-up window, learn the speaker/room baseline so TTS doesn't self-trigger.
                if (elapsed < WARMUP_MS) {
                    ambientFloor = ambientFloor * 0.65 + rms * 0.35
                    continue
                }

                // Slowly adapt ambient floor during quieter moments.
                if (rms < ambientFloor * 1.4) {
                    ambientFloor = ambientFloor * 0.92 + rms * 0.08
                }

                // Require a stronger margin when hardware AEC isn't available or in background over media apps.
                val baseThreshold = when {
                    hasAec && backgroundMode -> 0.095
                    hasAec -> 0.065
                    backgroundMode -> 0.185
                    else -> 0.145
                }
                val dynamicThreshold = maxOf(
                    baseThreshold,
                    ambientFloor * (if (hasAec) (if (backgroundMode) 3.0 else 2.6) else 3.4)
                )

                if (rms >= dynamicThreshold) {
                    consecutiveHits++
                    if (consecutiveHits >= CONSECUTIVE_HITS_REQUIRED) {
                        Log.i(TAG, "Barge-in detected (rms=$rms threshold=$dynamicThreshold aec=$hasAec)")
                        triggered = true
                        break
                    }
                } else {
                    consecutiveHits = (consecutiveHits - 1).coerceAtLeast(0)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Barge-in detector stopped", e)
        } finally {
            try {
                echoCanceler?.release()
            } catch (_: Exception) {
            }
            if (activeRecord === record) {
                releaseRecord()
            } else {
                try {
                    record.stop()
                    record.release()
                } catch (_: Exception) {
                }
            }
        }

        if (triggered) {
            onUserInterrupted()
        }
    }

    private fun releaseRecord() {
        val record = activeRecord
        activeRecord = null
        if (record != null) {
            try {
                record.stop()
            } catch (_: Exception) {
            }
            try {
                record.release()
            } catch (_: Exception) {
            }
        }
    }
}
