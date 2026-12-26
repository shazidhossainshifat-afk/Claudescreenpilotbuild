package com.example.voice

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

private const val TAG = "MayaVoiceFGS"
private const val CHANNEL_ID = "maya_background_voice"
private const val NOTIFICATION_ID = 4107

private const val ACTION_PAUSE = "com.example.voice.ACTION_PAUSE"
private const val ACTION_RESUME = "com.example.voice.ACTION_RESUME"
private const val ACTION_STOP_TASK = "com.example.voice.ACTION_STOP_TASK"
private const val ACTION_STOP_SPEAKING = "com.example.voice.ACTION_STOP_SPEAKING"
private const val ACTION_TURN_OFF = "com.example.voice.ACTION_TURN_OFF"

private data class NotificationSnapshot(
    val title: String,
    val body: String,
    val isPaused: Boolean,
    val isTaskRunning: Boolean,
    val isSpeaking: Boolean
)

/**
 * Foreground microphone service that keeps Maya alive while the user uses other apps
 * (YouTube, WhatsApp, Chrome, etc.), satisfying Android 14+ background mic rules
 * with a quiet, persistent status notification and instant Pause/Stop controls.
 */
class MayaVoiceForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observerJob: Job? = null
    private var lastNotificationSignature: String = ""
    private lateinit var engine: MayaAssistantEngine

    override fun onCreate() {
        super.onCreate()
        engine = MayaAssistantEngine.getInstance(this)
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> {
                engine.pauseBackgroundListening()
                updateNotificationIfNeeded(buildCurrentSnapshot())
                return START_NOT_STICKY
            }
            ACTION_RESUME -> {
                engine.resumeBackgroundListening()
                updateNotificationIfNeeded(buildCurrentSnapshot())
                return START_NOT_STICKY
            }
            ACTION_STOP_TASK -> {
                engine.stopAgent()
                updateNotificationIfNeeded(buildCurrentSnapshot())
                return START_NOT_STICKY
            }
            ACTION_STOP_SPEAKING -> {
                engine.stopSpeaking()
                updateNotificationIfNeeded(buildCurrentSnapshot())
                return START_NOT_STICKY
            }
            ACTION_TURN_OFF -> {
                engine.stopAllAndTurnOffBackground()
                stopForegroundSafely()
                stopSelf()
                return START_NOT_STICKY
            }
        }

        if (!hasMicPermission()) {
            Log.w(TAG, "RECORD_AUDIO permission missing; stopping background voice service.")
            engine.onForegroundServiceStateChanged(false)
            stopSelf()
            return START_NOT_STICKY
        }

        val initial = buildCurrentSnapshot()
        val notification = buildNotification(initial)
        lastNotificationSignature = snapshotSignature(initial)

        val started = try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                } else {
                    0
                }
            )
            true
        } catch (e: Exception) {
            Log.e(TAG, "Unable to enter microphone foreground mode", e)
            false
        }

        if (!started) {
            engine.onForegroundServiceStateChanged(false)
            stopSelf()
            return START_NOT_STICKY
        }

        engine.onForegroundServiceStateChanged(true)
        observeEngineState()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        observerJob?.cancel()
        observerJob = null
        engine.onForegroundServiceStateChanged(false)
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun observeEngineState() {
        if (observerJob?.isActive == true) return
        observerJob = serviceScope.launch {
            combine(
                engine.settings,
                engine.voiceState,
                engine.voiceOutputState,
                engine.runState,
                engine.isBackgroundPaused
            ) { settings, voiceIn, voiceOut, run, paused ->
                val name = settings.assistantName.ifBlank { "Maya" }
                val body = when {
                    paused -> "Paused • Tap Resume to talk anytime"
                    run.isActive -> run.currentActionLabel.ifBlank { "Running your task..." }
                    voiceOut.isSynthesizing -> "Preparing voice reply..."
                    voiceOut.isSpeaking -> "Speaking reply • Say \"Stop\" to interrupt"
                    voiceIn.partialText.isNotBlank() -> "\"${voiceIn.partialText.take(64)}\""
                    voiceIn.isListening -> "Listening in background • Just speak"
                    else -> "Ready in background"
                }
                val title = when {
                    paused -> "$name • Paused"
                    run.isActive -> "$name • Working"
                    voiceOut.isSpeaking || voiceOut.isSynthesizing -> "$name • Speaking"
                    else -> "$name • Mic Live"
                }
                NotificationSnapshot(
                    title = title,
                    body = body,
                    isPaused = paused,
                    isTaskRunning = run.isActive,
                    isSpeaking = voiceOut.isSpeaking || voiceOut.isSynthesizing
                )
            }.collect { snapshot ->
                updateNotificationIfNeeded(snapshot)
            }
        }
    }

    private fun buildCurrentSnapshot(): NotificationSnapshot {
        val name = engine.settings.value.assistantName.ifBlank { "Maya" }
        val paused = engine.isBackgroundPaused.value
        val run = engine.runState.value
        val out = engine.voiceOutputState.value
        return NotificationSnapshot(
            title = if (paused) "$name • Paused" else "$name • Mic Live",
            body = when {
                paused -> "Paused • Tap Resume to talk anytime"
                run.isActive -> run.currentActionLabel.ifBlank { "Running your task..." }
                out.isSpeaking -> "Speaking reply • Say \"Stop\" to interrupt"
                else -> "Listening in background • Just speak"
            },
            isPaused = paused,
            isTaskRunning = run.isActive,
            isSpeaking = out.isSpeaking || out.isSynthesizing
        )
    }

    private fun snapshotSignature(s: NotificationSnapshot): String =
        "${s.title}|${s.body}|${s.isPaused}|${s.isTaskRunning}|${s.isSpeaking}"

    private fun updateNotificationIfNeeded(snapshot: NotificationSnapshot) {
        val sig = snapshotSignature(snapshot)
        if (sig == lastNotificationSignature) return
        lastNotificationSignature = sig
        try {
            val nm = getSystemService(NotificationManager::class.java)
            nm?.notify(NOTIFICATION_ID, buildNotification(snapshot))
        } catch (e: Exception) {
            Log.w(TAG, "Failed to update background voice notification", e)
        }
    }

    private fun buildNotification(snapshot: NotificationSnapshot): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_maya_mic)
            .setContentTitle(snapshot.title)
            .setContentText(snapshot.body)
            .setContentIntent(openPending)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

        when {
            snapshot.isPaused -> {
                builder.addAction(
                    0,
                    "Resume",
                    serviceActionIntent(ACTION_RESUME, 1)
                )
                builder.addAction(
                    0,
                    "Turn Off",
                    serviceActionIntent(ACTION_TURN_OFF, 2)
                )
            }
            snapshot.isTaskRunning -> {
                builder.addAction(
                    0,
                    "Stop Task",
                    serviceActionIntent(ACTION_STOP_TASK, 3)
                )
                builder.addAction(
                    0,
                    "Pause",
                    serviceActionIntent(ACTION_PAUSE, 4)
                )
            }
            snapshot.isSpeaking -> {
                builder.addAction(
                    0,
                    "Stop Voice",
                    serviceActionIntent(ACTION_STOP_SPEAKING, 5)
                )
                builder.addAction(
                    0,
                    "Pause",
                    serviceActionIntent(ACTION_PAUSE, 6)
                )
            }
            else -> {
                builder.addAction(
                    0,
                    "Pause",
                    serviceActionIntent(ACTION_PAUSE, 7)
                )
                builder.addAction(
                    0,
                    "Turn Off",
                    serviceActionIntent(ACTION_TURN_OFF, 8)
                )
            }
        }

        return builder.build()
    }

    private fun serviceActionIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, MayaVoiceForegroundService::class.java).apply {
            this.action = action
        }
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.bg_voice_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.bg_voice_channel_desc)
                setShowBadge(false)
                enableLights(false)
                enableVibration(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

    private fun stopForegroundSafely() {
        try {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {
        }
    }

    companion object {
        fun start(context: Context) {
            try {
                val intent = Intent(context.applicationContext, MayaVoiceForegroundService::class.java)
                ContextCompat.startForegroundService(context.applicationContext, intent)
            } catch (e: Exception) {
                Log.w(TAG, "Unable to start MayaVoiceForegroundService (likely background restriction)", e)
            }
        }

        fun stop(context: Context) {
            try {
                val intent = Intent(context.applicationContext, MayaVoiceForegroundService::class.java)
                context.applicationContext.stopService(intent)
            } catch (e: Exception) {
                Log.w(TAG, "Unable to stop MayaVoiceForegroundService", e)
            }
        }
    }
}
