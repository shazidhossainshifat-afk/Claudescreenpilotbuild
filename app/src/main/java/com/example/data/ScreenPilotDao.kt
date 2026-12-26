package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ScreenPilotDao {

    // Task Activity Records
    @Query("SELECT * FROM task_records ORDER BY timestampMs DESC LIMIT 120")
    fun observeTaskRecords(): Flow<List<TaskRecordEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTaskRecord(record: TaskRecordEntity): Long

    @Query("DELETE FROM task_records WHERE id = :id")
    suspend fun deleteTaskRecordById(id: Long)

    @Query("DELETE FROM task_records")
    suspend fun clearAllTaskRecords()

    // Quick Commands
    @Query("SELECT * FROM quick_commands ORDER BY createdAtMs ASC")
    fun observeQuickCommands(): Flow<List<QuickCommandEntity>>

    @Query("SELECT COUNT(*) FROM quick_commands")
    suspend fun countQuickCommands(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertQuickCommands(commands: List<QuickCommandEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertQuickCommand(command: QuickCommandEntity): Long

    @Query("DELETE FROM quick_commands WHERE id = :id")
    suspend fun deleteQuickCommandById(id: Long)

    // User Memories (Likes, Dislikes, Facts, Preferences)
    @Query("SELECT * FROM user_memories ORDER BY updatedAtMs DESC")
    fun observeMemories(): Flow<List<UserMemoryEntity>>

    @Query("SELECT * FROM user_memories ORDER BY updatedAtMs DESC")
    suspend fun getAllMemoriesOnce(): List<UserMemoryEntity>

    @Query("SELECT * FROM user_memories WHERE LOWER(TRIM(content)) = LOWER(TRIM(:content)) LIMIT 1")
    suspend fun findMemoryByContent(content: String): UserMemoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMemory(memory: UserMemoryEntity): Long

    @Update
    suspend fun updateMemory(memory: UserMemoryEntity)

    @Query("DELETE FROM user_memories WHERE id = :id")
    suspend fun deleteMemoryById(id: Long)

    @Query("DELETE FROM user_memories")
    suspend fun clearAllMemories()

    // Scheduled Tasks
    @Query("SELECT * FROM scheduled_tasks ORDER BY isEnabled DESC, triggerAtMs ASC")
    fun observeScheduledTasks(): Flow<List<ScheduledTaskEntity>>

    @Query("SELECT * FROM scheduled_tasks WHERE isEnabled = 1 ORDER BY triggerAtMs ASC")
    suspend fun getEnabledScheduledTasksOnce(): List<ScheduledTaskEntity>

    @Query("SELECT * FROM scheduled_tasks WHERE id = :id LIMIT 1")
    suspend fun getScheduledTaskById(id: Long): ScheduledTaskEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertScheduledTask(task: ScheduledTaskEntity): Long

    @Update
    suspend fun updateScheduledTask(task: ScheduledTaskEntity)

    @Query("DELETE FROM scheduled_tasks WHERE id = :id")
    suspend fun deleteScheduledTaskById(id: Long)

    // Task Records One-Shot Queries for AI Context Recall
    @Query("SELECT * FROM task_records ORDER BY timestampMs DESC LIMIT 60")
    suspend fun getRecentTaskRecordsOnce(): List<TaskRecordEntity>

    // Persistent Conversation History
    @Query("SELECT * FROM conversation_messages ORDER BY timestampMs DESC LIMIT 300")
    fun observeConversations(): Flow<List<ConversationMessageEntity>>

    @Query("SELECT * FROM conversation_messages ORDER BY timestampMs DESC LIMIT 200")
    suspend fun getRecentConversationsOnce(): List<ConversationMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertConversationMessage(message: ConversationMessageEntity): Long

    @Query("DELETE FROM conversation_messages WHERE id = :id")
    suspend fun deleteConversationMessageById(id: Long)

    @Query("DELETE FROM conversation_messages")
    suspend fun clearAllConversations()
}
