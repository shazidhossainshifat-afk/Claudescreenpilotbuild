package com.example.schedule

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.example.data.ScheduledTaskEntity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private const val TAG = "TaskScheduler"

/**
 * Schedules on-time tasks using Android AlarmManager. Uses exact alarms when
 * permitted (Android 12+ canScheduleExactAlarms) and falls back safely to
 * setAndAllowWhileIdle so tasks never crash or get dropped silently.
 */
object TaskScheduler {

    const val ACTION_RUN_SCHEDULED_TASK = "com.example.schedule.ACTION_RUN_SCHEDULED_TASK"
    const val EXTRA_TASK_ID = "extra_scheduled_task_id"

    fun canScheduleExactAlarms(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = context.getSystemService(AlarmManager::class.java) ?: return false
        return am.canScheduleExactAlarms()
    }

    fun schedule(context: Context, task: ScheduledTaskEntity) {
        if (!task.isEnabled || task.id <= 0L) {
            cancel(context, task.id)
            return
        }
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val triggerAt = maxOf(task.triggerAtMs, System.currentTimeMillis() + 3_000L)
        val pendingIntent = buildPendingIntent(context, task.id)

        try {
            if (canScheduleExactAlarms(context)) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
            }
            Log.i(TAG, "Scheduled task #${task.id} '${task.title}' for ${formatDateTime(triggerAt)}")
        } catch (e: SecurityException) {
            Log.w(TAG, "Exact alarm denied; falling back to inexact allowWhileIdle", e)
            try {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
            } catch (fallbackErr: Exception) {
                Log.e(TAG, "Failed to schedule fallback alarm for task #${task.id}", fallbackErr)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to schedule task #${task.id}", e)
        }
    }

    fun cancel(context: Context, taskId: Long) {
        if (taskId <= 0L) return
        try {
            val am = context.getSystemService(AlarmManager::class.java) ?: return
            am.cancel(buildPendingIntent(context, taskId))
        } catch (e: Exception) {
            Log.w(TAG, "Error cancelling scheduled task #$taskId", e)
        }
    }

    private fun buildPendingIntent(context: Context, taskId: Long): PendingIntent {
        val intent = Intent(context.applicationContext, ScheduledTaskReceiver::class.java).apply {
            action = ACTION_RUN_SCHEDULED_TASK
            putExtra(EXTRA_TASK_ID, taskId)
        }
        return PendingIntent.getBroadcast(
            context.applicationContext,
            (taskId % Int.MAX_VALUE).toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun computeNextTriggerMs(currentTriggerMs: Long, repeatMode: String): Long? {
        val now = System.currentTimeMillis()
        val cal = Calendar.getInstance().apply {
            timeInMillis = currentTriggerMs
        }
        return when (repeatMode.uppercase()) {
            "DAILY" -> {
                do {
                    cal.add(Calendar.DAY_OF_YEAR, 1)
                } while (cal.timeInMillis <= now + 5_000L)
                cal.timeInMillis
            }
            "WEEKDAYS" -> {
                do {
                    cal.add(Calendar.DAY_OF_YEAR, 1)
                    val dow = cal.get(Calendar.DAY_OF_WEEK)
                } while (
                    cal.timeInMillis <= now + 5_000L ||
                    dow == Calendar.SATURDAY ||
                    dow == Calendar.SUNDAY
                )
                cal.timeInMillis
            }
            else -> null
        }
    }

    fun computeTimeOfDayTrigger(hour24: Int, minute: Int): Long {
        val now = System.currentTimeMillis()
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour24.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= now + 5_000L) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return cal.timeInMillis
    }

    fun formatDateTime(timeMs: Long): String {
        val now = Calendar.getInstance()
        val target = Calendar.getInstance().apply { timeInMillis = timeMs }
        val sameDay = now.get(Calendar.YEAR) == target.get(Calendar.YEAR) &&
            now.get(Calendar.DAY_OF_YEAR) == target.get(Calendar.DAY_OF_YEAR)
        val tomorrow = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }
        val isTomorrow = tomorrow.get(Calendar.YEAR) == target.get(Calendar.YEAR) &&
            tomorrow.get(Calendar.DAY_OF_YEAR) == target.get(Calendar.DAY_OF_YEAR)

        val timeStr = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(timeMs))
        return when {
            sameDay -> "Today, $timeStr"
            isTomorrow -> "Tomorrow, $timeStr"
            else -> SimpleDateFormat("EEE, MMM d • h:mm a", Locale.getDefault()).format(Date(timeMs))
        }
    }
}
