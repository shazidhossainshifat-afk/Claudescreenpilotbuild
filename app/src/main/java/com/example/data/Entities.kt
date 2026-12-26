package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "task_records")
data class TaskRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val goal: String,
    val status: String,
    val isPlanOnly: Boolean,
    val modelUsed: String,
    val stepCount: Int,
    val summary: String,
    val stepsJson: String,
    val timestampMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "quick_commands")
data class QuickCommandEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val prompt: String,
    val iconName: String,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "user_memories")
data class UserMemoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val category: String, // "LIKE", "DISLIKE", "FACT", "PREFERENCE"
    val content: String,
    val source: String = "USER", // "USER" or "AUTO"
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "scheduled_tasks")
data class ScheduledTaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val goal: String,
    val triggerAtMs: Long,
    val repeatMode: String = "ONCE", // "ONCE", "DAILY", "WEEKDAYS"
    val isEnabled: Boolean = true,
    val autoExecute: Boolean = true,
    val lastRunAtMs: Long? = null,
    val lastRunStatus: String? = null, // "COMPLETED", "FAILED", "REMINDED", "MISSED"
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "conversation_messages")
data class ConversationMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val role: String, // "USER", "ASSISTANT", "EVENT"
    val text: String,
    val mood: String? = null,
    val relatedStatus: String? = null, // "COMPLETED", "FAILED", "STOPPED", "SCHEDULED", "MEMORY", "REMINDER"
    val timestampMs: Long = System.currentTimeMillis()
)
