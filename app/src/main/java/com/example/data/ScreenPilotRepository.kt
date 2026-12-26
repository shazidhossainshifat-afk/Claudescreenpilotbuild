package com.example.data

import com.example.agent.AgentStepLog
import com.example.schedule.TaskScheduler
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ScreenPilotRepository(private val dao: ScreenPilotDao) {

    val taskRecords: Flow<List<TaskRecordEntity>> = dao.observeTaskRecords()
    val quickCommands: Flow<List<QuickCommandEntity>> = dao.observeQuickCommands()
    val memories: Flow<List<UserMemoryEntity>> = dao.observeMemories()
    val scheduledTasks: Flow<List<ScheduledTaskEntity>> = dao.observeScheduledTasks()
    val conversations: Flow<List<ConversationMessageEntity>> = dao.observeConversations()

    suspend fun ensureSeedQuickCommands() {
        if (dao.countQuickCommands() == 0) {
            dao.insertQuickCommands(
                listOf(
                    QuickCommandEntity(
                        title = "Wi-Fi Settings",
                        prompt = "Open Settings and go to Wi-Fi networks",
                        iconName = "wifi"
                    ),
                    QuickCommandEntity(
                        title = "Check Battery",
                        prompt = "Open Settings and check my battery percentage",
                        iconName = "battery"
                    ),
                    QuickCommandEntity(
                        title = "Dark Theme",
                        prompt = "Open Settings and navigate to Display dark theme toggle",
                        iconName = "dark_mode"
                    ),
                    QuickCommandEntity(
                        title = "Open Calculator",
                        prompt = "Open Calculator and calculate 24 times 15",
                        iconName = "calculate"
                    ),
                    QuickCommandEntity(
                        title = "Scroll & Read",
                        prompt = "Scroll down on the current screen and tell me what you see",
                        iconName = "swipe"
                    ),
                    QuickCommandEntity(
                        title = "Go Home",
                        prompt = "Take me back to the Home screen",
                        iconName = "home"
                    )
                )
            )
        }
    }

    suspend fun saveTaskRun(
        goal: String,
        status: String,
        isPlanOnly: Boolean,
        modelUsed: String,
        summary: String,
        steps: List<AgentStepLog>
    ) {
        val array = JSONArray()
        steps.forEach { step ->
            array.put(
                JSONObject().apply {
                    put("stepNumber", step.stepNumber)
                    put("thought", step.thought)
                    put("actionType", step.actionType)
                    put("actionLabel", step.actionLabel)
                    put("resultMessage", step.resultMessage)
                    put("success", step.success)
                    put("modelUsed", step.modelUsed)
                    put("timestampMs", step.timestampMs)
                }
            )
        }
        dao.insertTaskRecord(
            TaskRecordEntity(
                goal = goal,
                status = status,
                isPlanOnly = isPlanOnly,
                modelUsed = modelUsed,
                stepCount = steps.size,
                summary = summary,
                stepsJson = array.toString()
            )
        )
    }

    suspend fun deleteTask(id: Long) = dao.deleteTaskRecordById(id)

    suspend fun clearHistory() = dao.clearAllTaskRecords()

    suspend fun addQuickCommand(title: String, prompt: String, iconName: String = "bolt") {
        dao.insertQuickCommand(
            QuickCommandEntity(
                title = title.trim(),
                prompt = prompt.trim(),
                iconName = iconName
            )
        )
    }

    suspend fun deleteQuickCommand(id: Long) = dao.deleteQuickCommandById(id)

    // User Memories
    suspend fun getAllMemoriesOnce(): List<UserMemoryEntity> = dao.getAllMemoriesOnce()

    suspend fun saveMemory(
        category: String,
        content: String,
        source: String = "USER"
    ): UserMemoryEntity? {
        val cleaned = content.trim()
        if (cleaned.isEmpty()) return null
        val normalizedCat = normalizeMemoryCategory(category)
        val existing = dao.findMemoryByContent(cleaned)
        return if (existing != null) {
            val updated = existing.copy(
                category = normalizedCat,
                updatedAtMs = System.currentTimeMillis()
            )
            dao.updateMemory(updated)
            updated
        } else {
            val newItem = UserMemoryEntity(
                category = normalizedCat,
                content = cleaned,
                source = source,
                updatedAtMs = System.currentTimeMillis()
            )
            val id = dao.insertMemory(newItem)
            newItem.copy(id = id)
        }
    }

    suspend fun updateMemory(memory: UserMemoryEntity) {
        dao.updateMemory(
            memory.copy(
                category = normalizeMemoryCategory(memory.category),
                content = memory.content.trim(),
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun deleteMemory(id: Long) = dao.deleteMemoryById(id)

    suspend fun clearAllMemories() = dao.clearAllMemories()

    // Scheduled Tasks
    suspend fun getEnabledScheduledTasksOnce(): List<ScheduledTaskEntity> =
        dao.getEnabledScheduledTasksOnce()

    suspend fun getScheduledTaskById(id: Long): ScheduledTaskEntity? =
        dao.getScheduledTaskById(id)

    suspend fun saveScheduledTask(task: ScheduledTaskEntity): ScheduledTaskEntity {
        val id = dao.insertScheduledTask(task)
        return task.copy(id = id)
    }

    suspend fun updateScheduledTask(task: ScheduledTaskEntity) = dao.updateScheduledTask(task)

    suspend fun deleteScheduledTask(id: Long) = dao.deleteScheduledTaskById(id)

    // Persistent Conversation History
    suspend fun logConversationMessage(
        role: String,
        text: String,
        mood: String? = null,
        relatedStatus: String? = null
    ) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        dao.insertConversationMessage(
            ConversationMessageEntity(
                role = role.uppercase(),
                text = cleaned.take(1000),
                mood = mood,
                relatedStatus = relatedStatus,
                timestampMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun deleteConversationMessage(id: Long) = dao.deleteConversationMessageById(id)

    suspend fun clearAllConversations() = dao.clearAllConversations()

    suspend fun formatMemoriesForPrompt(): String {
        val items = dao.getAllMemoriesOnce()
        if (items.isEmpty()) return ""
        val likes = items.filter { it.category == "LIKE" }.take(15)
        val dislikes = items.filter { it.category == "DISLIKE" }.take(15)
        val facts = items.filter { it.category == "FACT" }.take(15)
        val prefs = items.filter { it.category == "PREFERENCE" }.take(15)
        return buildString {
            if (likes.isNotEmpty()) {
                appendLine("Likes: " + likes.joinToString("; ") { it.content })
            }
            if (dislikes.isNotEmpty()) {
                appendLine("Dislikes: " + dislikes.joinToString("; ") { it.content })
            }
            if (facts.isNotEmpty()) {
                appendLine("Personal Facts: " + facts.joinToString("; ") { it.content })
            }
            if (prefs.isNotEmpty()) {
                appendLine("Preferences: " + prefs.joinToString("; ") { it.content })
            }
        }.trim()
    }

    /**
     * Builds a compact, high-recall long-term context combining:
     * - Saved user memories (likes, dislikes, facts, preferences)
     * - Active/upcoming scheduled tasks (future plans)
     * - Recent task activities (past executions & reminders)
     * - Recent conversations (chronological continuity)
     * - Keyword-matched older conversations & activities when referencing past topics
     */
    suspend fun buildFullContextForPrompt(currentGoal: String): String {
        val timeFormat = SimpleDateFormat("EEE, MMM d, yyyy h:mm a", Locale.getDefault())
        val shortTime = SimpleDateFormat("MMM d h:mm a", Locale.getDefault())
        val keywords = extractRecallKeywords(currentGoal)

        val memoriesBlock = formatMemoriesForPrompt()
        val schedules = dao.getEnabledScheduledTasksOnce()
        val allConversationsDesc = dao.getRecentConversationsOnce()
        val allTasksDesc = dao.getRecentTaskRecordsOnce()

        // Exclude the exact current request if it was just logged moments ago
        val cleanedGoal = currentGoal.trim()
        val filteredConvsDesc = if (allConversationsDesc.firstOrNull()?.let {
                it.role == "USER" && it.text.equals(cleanedGoal, ignoreCase = true)
            } == true
        ) {
            allConversationsDesc.drop(1)
        } else {
            allConversationsDesc
        }

        val recentConvs = filteredConvsDesc.take(14).reversed()
        val olderConvs = filteredConvsDesc.drop(14)
        val matchedOlderConvs = if (keywords.isNotEmpty()) {
            olderConvs.filter { msg ->
                val lower = msg.text.lowercase()
                keywords.any { kw -> kw in lower }
            }.take(6).reversed()
        } else {
            emptyList()
        }

        val recentTasks = allTasksDesc.take(8)
        val olderTasks = allTasksDesc.drop(8)
        val matchedOlderTasks = if (keywords.isNotEmpty()) {
            olderTasks.filter { t ->
                val combined = "${t.goal} ${t.summary}".lowercase()
                keywords.any { kw -> kw in combined }
            }.take(4)
        } else {
            emptyList()
        }

        return buildString {
            appendLine("CURRENT LOCAL TIME: ${timeFormat.format(Date())}")

            if (memoriesBlock.isNotBlank()) {
                appendLine()
                appendLine("USER MEMORY & PREFERENCES (ALWAYS REMEMBER):")
                appendLine(memoriesBlock)
            }

            if (schedules.isNotEmpty()) {
                appendLine()
                appendLine("UPCOMING SCHEDULED TASKS & REMINDERS:")
                schedules.take(8).forEach { s ->
                    val mode = if (s.autoExecute) "auto-run" else "reminder"
                    val repeat = s.repeatMode.lowercase()
                    appendLine("- ${s.title}: \"${s.goal}\" at ${TaskScheduler.formatDateTime(s.triggerAtMs)} ($repeat, $mode)")
                }
            }

            if (recentTasks.isNotEmpty()) {
                appendLine()
                appendLine("RECENT PAST ACTIVITIES:")
                recentTasks.forEach { t ->
                    val summarySnippet = t.summary.replace('\n', ' ').take(90)
                    appendLine("- [${shortTime.format(Date(t.timestampMs))}] (${t.status}) ${t.goal.take(70)} -> $summarySnippet")
                }
            }

            if (matchedOlderTasks.isNotEmpty()) {
                appendLine()
                appendLine("EARLIER MATCHING ACTIVITIES:")
                matchedOlderTasks.forEach { t ->
                    val summarySnippet = t.summary.replace('\n', ' ').take(90)
                    appendLine("- [${shortTime.format(Date(t.timestampMs))}] (${t.status}) ${t.goal.take(70)} -> $summarySnippet")
                }
            }

            if (matchedOlderConvs.isNotEmpty()) {
                appendLine()
                appendLine("EARLIER MATCHING CONVERSATIONS:")
                matchedOlderConvs.forEach { m ->
                    val speaker = when (m.role) {
                        "USER" -> "User"
                        "ASSISTANT" -> "You"
                        else -> "Event"
                    }
                    appendLine("- [${shortTime.format(Date(m.timestampMs))}] $speaker: ${m.text.replace('\n', ' ').take(130)}")
                }
            }

            if (recentConvs.isNotEmpty()) {
                appendLine()
                appendLine("RECENT CONVERSATION HISTORY (oldest to newest):")
                recentConvs.forEach { m ->
                    val speaker = when (m.role) {
                        "USER" -> "User"
                        "ASSISTANT" -> "You"
                        else -> "Event"
                    }
                    appendLine("- [${shortTime.format(Date(m.timestampMs))}] $speaker: ${m.text.replace('\n', ' ').take(150)}")
                }
            }
        }.trim()
    }

    private fun extractRecallKeywords(text: String): List<String> {
        val stopWords = setOf(
            "the", "and", "for", "with", "that", "this", "what", "when", "where", "who",
            "why", "how", "you", "your", "have", "had", "was", "were", "are", "did", "does",
            "can", "will", "would", "could", "should", "from", "into", "about", "please",
            "tell", "show", "give", "make", "open", "remember", "before", "after", "today",
            "yesterday", "tomorrow", "amar", "ami", "tumi", "tomar", "koro", "kore", "dao",
            "bolo", "bollam", "bolechilam", "ki", "kemon", "ekta", "eta", "oita", "age", "pore",
            "somoy", "mone", "rakho", "rakhe", "ache", "chilo", "hobe", "sob", "ar", "ta", "te"
        )
        return text.lowercase()
            .split(Regex("[^a-z0-9\\u0980-\\u09FF]+"))
            .map { it.trim() }
            .filter { it.length >= 3 && it !in stopWords }
            .distinct()
            .take(8)
    }

    companion object {
        fun normalizeMemoryCategory(raw: String): String = when (raw.trim().uppercase()) {
            "LIKE", "LIKES", "FAVORITE", "FAVOURITE" -> "LIKE"
            "DISLIKE", "DISLIKES", "HATE", "AVOID" -> "DISLIKE"
            "PREFERENCE", "PREF", "HABIT", "ROUTINE" -> "PREFERENCE"
            else -> "FACT"
        }

        fun parseSteps(stepsJson: String): List<AgentStepLog> {
            return try {
                val array = JSONArray(stepsJson)
                buildList {
                    for (i in 0 until array.length()) {
                        val o = array.getJSONObject(i)
                        add(
                            AgentStepLog(
                                stepNumber = o.optInt("stepNumber", i + 1),
                                thought = o.optString("thought", ""),
                                actionType = o.optString("actionType", "action"),
                                actionLabel = o.optString("actionLabel", ""),
                                resultMessage = o.optString("resultMessage", ""),
                                success = o.optBoolean("success", true),
                                modelUsed = o.optString("modelUsed", ""),
                                timestampMs = o.optLong("timestampMs", 0L)
                            )
                        )
                    }
                }
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
}
