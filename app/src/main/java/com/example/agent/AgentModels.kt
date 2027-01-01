package com.example.agent

enum class ScrollDirection { UP, DOWN, LEFT, RIGHT }

enum class SystemGlobalAction { HOME, BACK, RECENTS, NOTIFICATIONS, QUICK_SETTINGS }

enum class AgentRunStatus {
    IDLE,
    OBSERVING,
    THINKING,
    ACTING,
    AWAITING_CONFIRM,
    COMPLETED,
    FAILED,
    STOPPED
}

enum class AssistantMood(val label: String) {
    HAPPY("Happy"),
    EXCITED("Excited"),
    LISTENING("Listening"),
    PROUD("Proud");

    companion object {
        fun fromString(raw: String): AssistantMood = when (raw.trim().lowercase()) {
            "excited", "joyful", "cheerful" -> EXCITED
            "proud", "confident", "calm" -> PROUD
            "listening", "curious", "thinking", "attentive" -> LISTENING
            else -> HAPPY
        }
    }
}

enum class AssistantLanguage(
    val displayName: String,
    val shortLabel: String,
    val speechTag: String,
    val promptInstruction: String
) {
    AUTO(
        displayName = "Auto Match",
        shortLabel = "Auto",
        speechTag = "",
        promptInstruction = "Match the user's language naturally: if the user speaks or writes Bengali OR Banglish (Bengali in Latin letters like 'kemon acho', 'youtube kholo', 'amake bolo'), write 'reply' and 'summary' in warm, natural Bengali script (বাংলা) so the female voice pronounces it cleanly. If Hindi/Hinglish, reply in natural Hindi (Devanagari). Otherwise reply in friendly English."
    ),
    BENGALI(
        displayName = "বাংলা (Bengali)",
        shortLabel = "বাংলা",
        speechTag = "bn-BD",
        promptInstruction = "Always write 'reply' and 'summary' in warm, polite, natural Bengali script (বাংলা) so the female voice pronounces it accurately."
    ),
    ENGLISH(
        displayName = "English",
        shortLabel = "English",
        speechTag = "en-US",
        promptInstruction = "Always write 'reply' and 'summary' in warm, friendly, natural English."
    ),
    HINDI(
        displayName = "हिन्दी (Hindi)",
        shortLabel = "हिन्दी",
        speechTag = "hi-IN",
        promptInstruction = "Always write 'reply' and 'summary' in warm, polite, natural Hindi (Devanagari script)."
    )
}

enum class AiProvider(val displayName: String) {
    GEMINI("Gemini"),
    OPENROUTER("OpenRouter"),
    LOCAL("Offline")
}

const val OPENROUTER_DEFAULT_MODEL_ID = "openrouter/free"

enum class GeminiModelOption(
    val modelId: String,
    val displayName: String,
    val shortName: String,
    val tagline: String,
    val freeTierLabel: String
) {
    HYDROGEN(
        modelId = "gemini-4-hydrogen",
        displayName = "Gemini 4 Hydrogen",
        shortName = "Hydrogen",
        tagline = "Smart reasoning with automatic Flash-Lite failover",
        freeTierLabel = "Free tier"
    ),
    FLASH_LITE(
        modelId = "gemini-3.5-flash-lite",
        displayName = "Gemini 3.5 Flash-Lite",
        shortName = "Flash-Lite",
        tagline = "Ultra-fast low-latency loop for quick taps",
        freeTierLabel = "Free tier"
    );

    companion object {
        fun fromId(id: String): GeminiModelOption =
            entries.firstOrNull { it.modelId == id } ?: HYDROGEN
    }
}

data class DiscoveredGeminiModel(
    val id: String,
    val displayName: String,
    val description: String = "",
    val tierHint: String = "Free tier",
    val inputTokenLimit: Int = 0
) {
    val shortName: String
        get() = id.removePrefix("gemini-").take(24)
}

sealed interface AgentAction {
    val label: String

    data class Tap(
        val x: Int,
        val y: Int,
        val targetId: Int? = null,
        override val label: String = "Tap"
    ) : AgentAction

    data class TypeText(
        val text: String,
        val targetId: Int? = null,
        val pressEnter: Boolean = false,
        override val label: String = "Type text"
    ) : AgentAction

    data class Scroll(
        val direction: ScrollDirection,
        override val label: String = "Scroll ${direction.name.lowercase()}"
    ) : AgentAction

    data class Swipe(
        val startX: Int,
        val startY: Int,
        val endX: Int,
        val endY: Int,
        val durationMs: Long = 380L,
        override val label: String = "Swipe"
    ) : AgentAction

    data class Global(
        val action: SystemGlobalAction,
        override val label: String = action.name.lowercase().replaceFirstChar { it.uppercase() }
    ) : AgentAction

    data class LaunchApp(
        val appName: String,
        override val label: String = "Open $appName"
    ) : AgentAction

    data class FileTask(
        val op: FileOp,
        val path: String,
        val destPath: String = "",
        val content: String = "",
        override val label: String = "File ${op.name.lowercase()}"
    ) : AgentAction

    data class Wait(
        val durationMs: Long = 1200L,
        override val label: String = "Wait"
    ) : AgentAction

    data class AskUser(
        val question: String,
        override val label: String = "Needs confirmation"
    ) : AgentAction

    data class Done(
        val summary: String,
        override val label: String = "Done"
    ) : AgentAction
}

data class UiNodeInfo(
    val id: Int,
    val text: String,
    val contentDesc: String,
    val className: String,
    val isClickable: Boolean,
    val isEditable: Boolean,
    val isScrollable: Boolean,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val isCheckable: Boolean = false,
    val isChecked: Boolean = false,
    val isSelected: Boolean = false,
    val stateDescription: String = "",
    val viewIdHint: String = ""
) {
    val centerX: Int get() = (left + right) / 2
    val centerY: Int get() = (top + bottom) / 2

    val bestLabel: String
        get() = when {
            text.isNotBlank() -> text.trim()
            contentDesc.isNotBlank() -> contentDesc.trim()
            else -> className.substringAfterLast('.')
        }

    val isToggleLike: Boolean
        get() = isCheckable ||
            className.contains("Switch", ignoreCase = true) ||
            className.contains("Toggle", ignoreCase = true) ||
            className.contains("CheckBox", ignoreCase = true) ||
            stateDescription.equals("On", ignoreCase = true) ||
            stateDescription.equals("Off", ignoreCase = true)

    fun toCompactLine(): String {
        val shortType = className.substringAfterLast('.').ifBlank { "View" }
        val flags = buildList {
            if (isClickable) add("click")
            if (isEditable) add("input")
            if (isScrollable) add("scroll")
            if (isToggleLike) {
                add(if (isChecked || stateDescription.equals("On", ignoreCase = true)) "toggle:ON" else "toggle:OFF")
            } else if (isChecked) {
                add("checked")
            }
            if (isSelected) add("selected")
        }.joinToString(",")
        val flagPart = if (flags.isNotEmpty()) " [$flags]" else ""
        val descPart = when {
            text.isNotBlank() && contentDesc.isNotBlank() && text != contentDesc ->
                "\"${text.take(60)}\" (desc: \"${contentDesc.take(40)}\")"
            text.isNotBlank() -> "\"${text.take(60)}\""
            contentDesc.isNotBlank() -> "(desc: \"${contentDesc.take(60)}\")"
            else -> ""
        }
        val statePart = if (stateDescription.isNotBlank()) " state=\"${stateDescription.take(30)}\"" else ""
        val idPart = if (viewIdHint.isNotBlank()) " id:${viewIdHint.take(28)}" else ""
        return "#$id $shortType $descPart$statePart$idPart$flagPart @($centerX,$centerY)"
    }
}

data class ScreenSnapshot(
    val packageName: String,
    val width: Int,
    val height: Int,
    val elements: List<UiNodeInfo>,
    val screenshotJpeg: ByteArray? = null,
    val installedApps: List<String> = emptyList(),
    val capturedAtMs: Long = System.currentTimeMillis()
) {
    fun screenSignature(): String {
        val summary = elements.take(25).joinToString("|") {
            "${it.text}:${it.contentDesc}:${it.isChecked}:${it.stateDescription}"
        }
        return "$packageName#$summary"
    }

    fun toPromptSummary(): String = buildString {
        appendLine("Current app package: $packageName")
        appendLine("Screen size: ${width}x${height} px")
        if (installedApps.isNotEmpty()) {
            appendLine("Available apps sample: ${installedApps.take(40).joinToString(", ")}")
        }
        appendLine("Visible UI elements (${elements.size}):")
        if (elements.isEmpty()) {
            appendLine("(No accessible nodes exposed — rely on screenshot or launch_app/global action)")
        } else {
            elements.forEach { appendLine(it.toCompactLine()) }
        }
    }
}

data class ScheduledTaskRequest(
    val title: String,
    val goal: String,
    val inMinutes: Int? = null,
    val atTimeHhMm: String? = null,
    val repeatMode: String = "ONCE",
    val autoExecute: Boolean = true
)

data class PlannerDecision(
    val thought: String,
    val action: AgentAction,
    val isSensitive: Boolean,
    val modelUsed: String,
    val rawActionType: String,
    val reply: String = "",
    val mood: AssistantMood = AssistantMood.HAPPY,
    val memoryToSave: String? = null,
    val memoryCategory: String = "FACT",
    val scheduleRequest: ScheduledTaskRequest? = null
)

data class AgentStepLog(
    val stepNumber: Int,
    val thought: String,
    val actionType: String,
    val actionLabel: String,
    val resultMessage: String,
    val success: Boolean,
    val modelUsed: String,
    val timestampMs: Long = System.currentTimeMillis()
)

data class ActionExecutionResult(
    val success: Boolean,
    val message: String
)

data class AgentRunState(
    val status: AgentRunStatus = AgentRunStatus.IDLE,
    val goal: String = "",
    val isPlanOnly: Boolean = false,
    val currentStep: Int = 0,
    val maxSteps: Int = 15,
    val isUnlimitedSteps: Boolean = true,
    val activePackage: String = "",
    val currentThought: String = "",
    val currentActionLabel: String = "",
    val summary: String = "",
    val assistantReply: String = "",
    val assistantMood: AssistantMood = AssistantMood.HAPPY,
    val errorMessage: String? = null,
    val pendingQuestion: String? = null,
    val pendingAction: AgentAction? = null,
    val steps: List<AgentStepLog> = emptyList(),
    val modelUsed: String = GeminiModelOption.HYDROGEN.displayName
) {
    val isActive: Boolean
        get() = status == AgentRunStatus.OBSERVING ||
            status == AgentRunStatus.THINKING ||
            status == AgentRunStatus.ACTING ||
            status == AgentRunStatus.AWAITING_CONFIRM
}
