package com.example.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

private const val TAG = "ActivityNotifier"
private const val CHANNEL_ID = "maya_activity_alerts"

const val EXTRA_OPEN_TAB = "extra_open_tab"
const val TAB_HOME = "home"
const val TAB_ACTIVITY = "activity"
const val TAB_SCHEDULES = "schedules"
const val TAB_MEMORY = "memory"

/**
 * Posts rich status notifications for every meaningful assistant activity:
 * task completion/failure, scheduled task triggers, and newly saved memories.
 */
object ActivityNotifier {

    private const val NOTIF_BASE_TASK = 5200
    private const val NOTIF_BASE_MEMORY = 5400
    private const val NOTIF_BASE_SCHEDULE = 5600

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) != null) return
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.activity_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.activity_channel_desc)
                enableVibration(true)
            }
            nm.createNotificationChannel(channel)
        }
    }

    fun notifyTaskResult(
        context: Context,
        enabled: Boolean,
        goal: String,
        status: String,
        summary: String,
        stepCount: Int
    ) {
        if (!enabled || !canPost(context)) return
        val isSuccess = status == "COMPLETED"
        val isStopped = status == "STOPPED"
        val title = when {
            isSuccess -> "Task completed ($stepCount step${if (stepCount == 1) "" else "s"})"
            isStopped -> "Task stopped"
            else -> "Task failed"
        }
        val body = buildString {
            append(goal.take(60))
            if (summary.isNotBlank()) {
                append(" — ")
                append(summary.take(120))
            }
        }
        post(
            context = context,
            notificationId = NOTIF_BASE_TASK + ((System.currentTimeMillis() / 1000L) % 90).toInt(),
            title = title,
            body = body,
            targetTab = TAB_ACTIVITY,
            isImportant = !isSuccess
        )
    }

    fun notifyMemorySaved(
        context: Context,
        enabled: Boolean,
        category: String,
        content: String
    ) {
        if (!enabled || !canPost(context)) return
        val catLabel = when (category.uppercase()) {
            "LIKE" -> "Like"
            "DISLIKE" -> "Dislike"
            "PREFERENCE" -> "Preference"
            else -> "Memory"
        }
        post(
            context = context,
            notificationId = NOTIF_BASE_MEMORY + ((System.currentTimeMillis() / 1000L) % 50).toInt(),
            title = "Remembered new $catLabel",
            body = content.take(140),
            targetTab = TAB_MEMORY,
            isImportant = false
        )
    }

    fun notifyScheduledTask(
        context: Context,
        enabled: Boolean,
        taskId: Long,
        title: String,
        message: String,
        isCompleted: Boolean = false
    ) {
        if (!enabled && !isCompleted) return
        if (!canPost(context)) return
        post(
            context = context,
            notificationId = NOTIF_BASE_SCHEDULE + (taskId % 100).toInt(),
            title = if (isCompleted) "Scheduled done: $title" else "Scheduled task: $title",
            body = message.take(140),
            targetTab = TAB_SCHEDULES,
            isImportant = true
        )
    }

    private fun canPost(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun post(
        context: Context,
        notificationId: Int,
        title: String,
        body: String,
        targetTab: String,
        isImportant: Boolean
    ) {
        try {
            ensureChannel(context)
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_TAB, targetTab)
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                notificationId,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_maya_mic)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .setPriority(
                    if (isImportant) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT
                )
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .build()

            val nm = context.getSystemService(NotificationManager::class.java)
            nm?.notify(notificationId, notification)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to post activity notification", e)
        }
    }
}
