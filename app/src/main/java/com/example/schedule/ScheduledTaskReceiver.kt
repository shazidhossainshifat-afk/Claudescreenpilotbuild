package com.example.schedule

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.voice.MayaAssistantEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private const val TAG = "ScheduledTaskReceiver"

/**
 * Triggers scheduled tasks right on time and reschedules enabled tasks after reboot.
 */
class ScheduledTaskReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        val action = intent.action ?: return
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.Main.immediate).launch {
            try {
                val engine = MayaAssistantEngine.getInstance(appContext)
                when (action) {
                    TaskScheduler.ACTION_RUN_SCHEDULED_TASK -> {
                        val taskId = intent.getLongExtra(TaskScheduler.EXTRA_TASK_ID, -1L)
                        if (taskId > 0L) {
                            Log.i(TAG, "Firing scheduled task #$taskId")
                            engine.executeScheduledTaskById(taskId)
                        }
                    }
                    Intent.ACTION_BOOT_COMPLETED -> {
                        Log.i(TAG, "Boot completed — rescheduling saved tasks")
                        engine.rescheduleAllEnabledTasks()
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error handling broadcast action=$action", e)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
