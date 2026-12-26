package com.example.ui.screens

import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.DateUtils
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.example.R
import com.example.data.ScheduledTaskEntity
import com.example.data.ScreenPilotRepository
import com.example.data.TaskRecordEntity
import com.example.schedule.TaskScheduler
import com.example.ui.ActivityFilter
import java.util.Calendar

enum class ActivitySubTab {
    FEED,
    SCHEDULES
}

private val REPEAT_OPTIONS = listOf(
    "ONCE" to "Once",
    "DAILY" to "Daily",
    "WEEKDAYS" to "Weekdays"
)

@Composable
fun ActivityScreen(
    records: List<TaskRecordEntity>,
    scheduledTasks: List<ScheduledTaskEntity>,
    memoryCount: Int,
    selectedFilter: ActivityFilter,
    selectedSubTab: ActivitySubTab,
    onSubTabSelected: (ActivitySubTab) -> Unit,
    onFilterSelected: (ActivityFilter) -> Unit,
    onRerun: (TaskRecordEntity) -> Unit,
    onDelete: (Long) -> Unit,
    onAddScheduledTask: (
        title: String,
        goal: String,
        triggerAtMs: Long,
        repeatMode: String,
        autoExecute: Boolean
    ) -> Unit,
    onToggleScheduledTask: (ScheduledTaskEntity, Boolean) -> Unit,
    onDeleteScheduledTask: (Long) -> Unit,
    onRunScheduledTaskNow: (ScheduledTaskEntity) -> Unit,
    onOpenMemoryTab: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showCreateScheduleDialog by remember { mutableStateOf(false) }

    val completedCount = remember(records) { records.count { it.status == "COMPLETED" && !it.isPlanOnly } }
    val activeScheduleCount = remember(scheduledTasks) { scheduledTasks.count { it.isEnabled } }
    var canExactAlarm by remember { mutableStateOf(TaskScheduler.canScheduleExactAlarms(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        canExactAlarm = TaskScheduler.canScheduleExactAlarms(context)
    }

    val filtered = remember(records, selectedFilter) {
        when (selectedFilter) {
            ActivityFilter.ALL -> records
            ActivityFilter.COMPLETED -> records.filter { it.status == "COMPLETED" && !it.isPlanOnly }
            ActivityFilter.FAILED -> records.filter { it.status == "FAILED" || it.status == "STOPPED" }
            ActivityFilter.PLANS -> records.filter { it.isPlanOnly }
        }
    }

    if (showCreateScheduleDialog) {
        CreateScheduleDialog(
            onDismiss = { showCreateScheduleDialog = false },
            onSave = { title, goal, triggerAtMs, repeatMode, autoExecute ->
                onAddScheduledTask(title, goal, triggerAtMs, repeatMode, autoExecute)
                showCreateScheduleDialog = false
            }
        )
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "header") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Activity",
                            style = MaterialTheme.typography.headlineLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        if (selectedSubTab == ActivitySubTab.SCHEDULES) {
                            Button(
                                onClick = { showCreateScheduleDialog = true },
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                modifier = Modifier.testTag("add_schedule_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Schedule")
                            }
                        }
                    }

                    // Live summary strip across Activity, Memories, and Schedules
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ActivitySummaryTile(
                            label = "Done",
                            count = completedCount,
                            icon = Icons.Rounded.CheckCircle,
                            accent = MaterialTheme.colorScheme.primary,
                            onClick = { onSubTabSelected(ActivitySubTab.FEED) },
                            modifier = Modifier.weight(1f),
                            tag = "summary_completed"
                        )
                        ActivitySummaryTile(
                            label = "Memories",
                            count = memoryCount,
                            icon = Icons.Rounded.Psychology,
                            accent = MaterialTheme.colorScheme.secondary,
                            onClick = onOpenMemoryTab,
                            modifier = Modifier.weight(1f),
                            tag = "summary_memories"
                        )
                        ActivitySummaryTile(
                            label = "Schedules",
                            count = activeScheduleCount,
                            icon = Icons.Rounded.Alarm,
                            accent = MaterialTheme.colorScheme.tertiary,
                            onClick = { onSubTabSelected(ActivitySubTab.SCHEDULES) },
                            modifier = Modifier.weight(1f),
                            tag = "summary_schedules"
                        )
                    }

                    // Segmented tab switcher
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            SubTabPill(
                                label = "Activity Feed",
                                selected = selectedSubTab == ActivitySubTab.FEED,
                                onClick = { onSubTabSelected(ActivitySubTab.FEED) },
                                modifier = Modifier.weight(1f),
                                tag = "tab_activity_feed"
                            )
                            SubTabPill(
                                label = if (activeScheduleCount > 0) "Schedules ($activeScheduleCount)" else "Schedules",
                                selected = selectedSubTab == ActivitySubTab.SCHEDULES,
                                onClick = { onSubTabSelected(ActivitySubTab.SCHEDULES) },
                                modifier = Modifier.weight(1f),
                                tag = "tab_activity_schedules"
                            )
                        }
                    }

                    if (selectedSubTab == ActivitySubTab.FEED) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(ActivityFilter.entries) { filter ->
                                FilterChip(
                                    selected = selectedFilter == filter,
                                    onClick = { onFilterSelected(filter) },
                                    label = { Text(filter.label) },
                                    modifier = Modifier.testTag("filter_${filter.name.lowercase()}")
                                )
                            }
                        }
                    }
                }
            }

            if (selectedSubTab == ActivitySubTab.FEED) {
                if (filtered.isEmpty()) {
                    item(key = "empty_feed") {
                        EmptyActivityCard()
                    }
                } else {
                    items(filtered, key = { "rec_${it.id}" }) { record ->
                        TaskRecordCard(
                            record = record,
                            onRerun = { onRerun(record) },
                            onDelete = { onDelete(record.id) }
                        )
                    }
                }
            } else {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !canExactAlarm) {
                    item(key = "exact_alarm_banner") {
                        ExactAlarmBanner(
                            onEnableClick = { openExactAlarmSettings(context) }
                        )
                    }
                }

                if (scheduledTasks.isEmpty()) {
                    item(key = "empty_schedules") {
                        EmptySchedulesCard(onCreateClick = { showCreateScheduleDialog = true })
                    }
                } else {
                    items(scheduledTasks, key = { "sched_${it.id}" }) { task ->
                        ScheduledTaskCard(
                            task = task,
                            onToggle = { enabled -> onToggleScheduledTask(task, enabled) },
                            onRunNow = { onRunScheduledTaskNow(task) },
                            onDelete = { onDeleteScheduledTask(task.id) }
                        )
                    }
                }
            }

            item(key = "spacer") { Spacer(modifier = Modifier.height(12.dp)) }
        }
    }
}

@Composable
private fun ActivitySummaryTile(
    label: String,
    count: Int,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tag: String
) {
    Surface(
        modifier = modifier
            .clickable(onClick = onClick)
            .testTag(tag),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = accent,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = count.toString(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun SubTabPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tag: String
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        modifier = modifier.testTag(tag)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 11.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ExactAlarmBanner(onEnableClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(22.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Allow exact alarms for on-time runs",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Without it, Android may delay scheduled tasks by a few minutes.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(
                onClick = onEnableClick,
                modifier = Modifier.testTag("enable_exact_alarm_button")
            ) {
                Text("Enable")
            }
        }
    }
}

@Composable
private fun EmptySchedulesCard(onCreateClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 20.dp),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f),
                modifier = Modifier.size(64.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Alarm,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(32.dp)
                    )
                }
            }
            Text(
                text = "No scheduled tasks yet",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Schedule daily reminders or automatic tasks — or just say \"Tomorrow at 8 AM remind me to drink water\".",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Button(
                onClick = onCreateClick,
                modifier = Modifier.testTag("empty_add_schedule_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Schedule First Task")
            }
        }
    }
}

@Composable
private fun ScheduledTaskCard(
    task: ScheduledTaskEntity,
    onToggle: (Boolean) -> Unit,
    onRunNow: () -> Unit,
    onDelete: () -> Unit
) {
    val nextTimeLabel = remember(task.triggerAtMs) { TaskScheduler.formatDateTime(task.triggerAtMs) }
    val repeatLabel = when (task.repeatMode.uppercase()) {
        "DAILY" -> "Daily"
        "WEEKDAYS" -> "Weekdays"
        else -> "Once"
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("scheduled_task_card_${task.id}"),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            width = 1.dp,
            color = if (task.isEnabled) {
                MaterialTheme.colorScheme.outlineVariant
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
            }
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (task.isEnabled) {
                        MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    },
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (task.autoExecute) Icons.Rounded.Alarm else Icons.Rounded.NotificationsActive,
                            contentDescription = if (task.autoExecute) "Auto-run task" else "Reminder",
                            tint = if (task.isEnabled) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = task.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (task.isEnabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = task.goal,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Switch(
                    checked = task.isEnabled,
                    onCheckedChange = onToggle,
                    modifier = Modifier.testTag("toggle_schedule_${task.id}")
                )
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item(key = "time") {
                    ScheduleBadge(
                        icon = Icons.Rounded.Schedule,
                        label = nextTimeLabel,
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                item(key = "repeat") {
                    ScheduleBadge(
                        icon = Icons.Rounded.Repeat,
                        label = repeatLabel,
                        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
                item(key = "mode") {
                    ScheduleBadge(
                        icon = if (task.autoExecute) Icons.Rounded.PlayArrow else Icons.Rounded.NotificationsActive,
                        label = if (task.autoExecute) "Auto-run" else "Reminder",
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                task.lastRunStatus?.let { status ->
                    item(key = "last") {
                        ScheduleBadge(
                            icon = Icons.Rounded.CheckCircle,
                            label = "Last: $status",
                            containerColor = if (status == "FAILED") {
                                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f)
                            } else {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            },
                            contentColor = if (status == "FAILED") {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.primary
                            }
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = onRunNow,
                    modifier = Modifier.testTag("run_schedule_now_${task.id}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Run Now")
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("delete_schedule_${task.id}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete scheduled task",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
private fun ScheduleBadge(
    icon: ImageVector,
    label: String,
    containerColor: Color,
    contentColor: Color
) {
    Surface(
        shape = RoundedCornerShape(50.dp),
        color = containerColor
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = contentColor,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun CreateScheduleDialog(
    onDismiss: () -> Unit,
    onSave: (title: String, goal: String, triggerAtMs: Long, repeatMode: String, autoExecute: Boolean) -> Unit
) {
    val context = LocalContext.current
    var title by remember { mutableStateOf("") }
    var goal by remember { mutableStateOf("") }
    var triggerAtMs by remember { mutableLongStateOf(System.currentTimeMillis() + 15 * 60_000L) }
    var repeatMode by remember { mutableStateOf("ONCE") }
    var autoExecute by remember { mutableStateOf(true) }

    val openTimePicker = {
        val cal = Calendar.getInstance().apply { timeInMillis = triggerAtMs }
        TimePickerDialog(
            context,
            { _, hour, minute ->
                triggerAtMs = TaskScheduler.computeTimeOfDayTrigger(hour, minute)
            },
            cal.get(Calendar.HOUR_OF_DAY),
            cal.get(Calendar.MINUTE),
            false
        ).show()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Schedule Task") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    placeholder = { Text("e.g., Morning Check") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("schedule_title_input")
                )
                OutlinedTextField(
                    value = goal,
                    onValueChange = { goal = it },
                    label = { Text(if (autoExecute) "Task command for Maya" else "Reminder message") },
                    placeholder = {
                        Text(if (autoExecute) "e.g., Open YouTube and play morning news" else "e.g., Drink water and stretch")
                    },
                    minLines = 2,
                    maxLines = 3,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("schedule_goal_input")
                )

                Text(
                    text = "When: ${TaskScheduler.formatDateTime(triggerAtMs)}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )

                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item(key = "p1m") {
                        FilterChip(
                            selected = false,
                            onClick = { triggerAtMs = System.currentTimeMillis() + 60_000L },
                            label = { Text("In 1m") }
                        )
                    }
                    item(key = "p15m") {
                        FilterChip(
                            selected = false,
                            onClick = { triggerAtMs = System.currentTimeMillis() + 15 * 60_000L },
                            label = { Text("In 15m") }
                        )
                    }
                    item(key = "p1h") {
                        FilterChip(
                            selected = false,
                            onClick = { triggerAtMs = System.currentTimeMillis() + 60 * 60_000L },
                            label = { Text("In 1h") }
                        )
                    }
                    item(key = "p8am") {
                        FilterChip(
                            selected = false,
                            onClick = { triggerAtMs = TaskScheduler.computeTimeOfDayTrigger(8, 0) },
                            label = { Text("8:00 AM") }
                        )
                    }
                }

                OutlinedButton(
                    onClick = openTimePicker,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("schedule_pick_time_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Schedule,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Pick Custom Time")
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(REPEAT_OPTIONS) { (key, label) ->
                        FilterChip(
                            selected = repeatMode == key,
                            onClick = { repeatMode = key },
                            label = { Text(label) },
                            modifier = Modifier.testTag("schedule_repeat_${key.lowercase()}")
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (autoExecute) "Auto-run on screen" else "Voice reminder only",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (autoExecute) "Runs the task automatically when due" else "Announces & notifies without tapping",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = autoExecute,
                        onCheckedChange = { autoExecute = it },
                        modifier = Modifier.testTag("schedule_auto_run_switch")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val safeGoal = goal.trim()
                    val safeTitle = title.trim().ifBlank { safeGoal.take(36) }
                    onSave(safeTitle, safeGoal, triggerAtMs, repeatMode, autoExecute)
                },
                enabled = goal.isNotBlank(),
                modifier = Modifier.testTag("schedule_save_button")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun EmptyActivityCard() {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 24.dp),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 40.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                modifier = Modifier.size(64.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(32.dp)
                    )
                }
            }
            Text(
                text = stringResource(R.string.empty_activity_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = stringResource(R.string.empty_activity_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun TaskRecordCard(
    record: TaskRecordEntity,
    onRerun: () -> Unit,
    onDelete: () -> Unit
) {
    var expanded by remember(record.id) { mutableStateOf(false) }
    val steps = remember(record.stepsJson) { ScreenPilotRepository.parseSteps(record.stepsJson) }
    val relativeTime = remember(record.timestampMs) {
        DateUtils.getRelativeTimeSpanString(
            record.timestampMs,
            System.currentTimeMillis(),
            DateUtils.MINUTE_IN_MILLIS
        ).toString()
    }

    val (statusIcon, statusColor, statusLabel) = when {
        record.isPlanOnly && record.status == "COMPLETED" ->
            Triple(Icons.Rounded.AutoAwesome, MaterialTheme.colorScheme.secondary, "Plan Preview")
        record.status == "COMPLETED" ->
            Triple(Icons.Rounded.CheckCircle, MaterialTheme.colorScheme.primary, "Completed")
        record.status == "STOPPED" ->
            Triple(Icons.Rounded.StopCircle, MaterialTheme.colorScheme.tertiary, "Stopped")
        else ->
            Triple(Icons.Rounded.ErrorOutline, MaterialTheme.colorScheme.error, "Failed")
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded }
            .testTag("task_record_card_${record.id}"),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = statusIcon,
                    contentDescription = statusLabel,
                    tint = statusColor,
                    modifier = Modifier.size(22.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = record.goal,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "$statusLabel • ${record.stepCount} step(s) • $relativeTime",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Collapse details" else "Expand details",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (record.summary.isNotBlank()) {
                Text(
                    text = record.summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (expanded) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.padding(top = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "MODEL: ${record.modelUsed}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            if (steps.isEmpty()) {
                                Text(
                                    text = "No actions executed.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                steps.forEach { step ->
                                    Text(
                                        text = "${step.stepNumber}. [${step.actionType}] ${step.actionLabel} — ${step.resultMessage}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (step.success) {
                                            MaterialTheme.colorScheme.onSurface
                                        } else {
                                            MaterialTheme.colorScheme.error
                                        }
                                    )
                                }
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = onRerun,
                            modifier = Modifier.testTag("rerun_task_${record.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Replay,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Re-run")
                        }
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier.testTag("delete_task_${record.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete log",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun openExactAlarmSettings(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        try {
            val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = Uri.fromParts("package", context.packageName, null)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)
            return
        } catch (_: Exception) {
        }
    }
    try {
        val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(fallback)
    } catch (_: Exception) {
    }
}
