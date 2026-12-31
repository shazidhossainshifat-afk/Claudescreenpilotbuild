package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.agent.AgentRunState
import com.example.agent.AgentRunStatus
import com.example.agent.AssistantMood
import com.example.data.AgentSettings
import com.example.data.QuickCommandEntity
import com.example.ui.components.AddQuickCommandDialog
import com.example.ui.components.CompanionPortraitStage
import com.example.ui.components.MoodHeartIcon
import com.example.ui.components.TopCompanionHeader
import com.example.ui.components.iconForQuickCommand
import com.example.voice.VoiceInputState
import com.example.voice.VoiceOutputState
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun AgentHomeScreen(
    commandInput: String,
    isPlanOnlyMode: Boolean,
    isComposerExpanded: Boolean,
    isServiceConnected: Boolean,
    settings: AgentSettings,
    runState: AgentRunState,
    voiceState: VoiceInputState,
    voiceOutputState: VoiceOutputState,
    mouthOpenness: Float = 0f,
    isBackgroundServiceRunning: Boolean = false,
    isBackgroundPaused: Boolean = false,
    quickCommands: List<QuickCommandEntity>,
    onCommandChange: (String) -> Unit,
    onPlanModeChange: (Boolean) -> Unit,
    onComposerExpandedChange: (Boolean) -> Unit,
    onToggleVoiceReplies: (Boolean) -> Unit,
    onToggleHandsFree: (Boolean) -> Unit = {},
    onRunClicked: () -> Unit,
    onStopClicked: () -> Unit,
    onMicClicked: () -> Unit,
    onReplayReply: () -> Unit,
    onStopSpeaking: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenApiKeySettings: () -> Unit,
    onConfirmSensitive: (Boolean) -> Unit,
    onDismissRunBanner: () -> Unit,
    onQuickCommandClick: (QuickCommandEntity) -> Unit,
    onAddQuickCommand: (String, String) -> Unit,
    onDeleteQuickCommand: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    var showAddDialog by remember { mutableStateOf(false) }

    if (showAddDialog) {
        AddQuickCommandDialog(
            onDismiss = { showAddDialog = false },
            onAdd = onAddQuickCommand
        )
    }

    val currentMood = remember(
        voiceState.isListening,
        voiceOutputState.isSpeaking,
        runState.status,
        runState.assistantMood
    ) {
        when {
            voiceState.isListening -> AssistantMood.LISTENING
            runState.status == AgentRunStatus.THINKING || runState.status == AgentRunStatus.OBSERVING ->
                AssistantMood.LISTENING
            runState.status == AgentRunStatus.AWAITING_CONFIRM -> AssistantMood.LISTENING
            voiceOutputState.isSpeaking -> {
                if (runState.assistantMood == AssistantMood.LISTENING) AssistantMood.HAPPY else runState.assistantMood
            }
            runState.status == AgentRunStatus.COMPLETED -> runState.assistantMood
            runState.status == AgentRunStatus.FAILED -> AssistantMood.LISTENING
            else -> AssistantMood.HAPPY
        }
    }

    val statusWord = remember(
        voiceState.isListening,
        settings.handsFreeLiveMode,
        settings.backgroundListeningEnabled,
        isBackgroundServiceRunning,
        isBackgroundPaused,
        voiceOutputState.isSynthesizing,
        voiceOutputState.isSpeaking,
        runState.status,
        isServiceConnected
    ) {
        when {
            voiceOutputState.isSynthesizing -> "Voicing"
            voiceOutputState.isSpeaking -> "Speaking"
            isBackgroundPaused -> "Paused"
            voiceState.isListening && isBackgroundServiceRunning -> "BG Live"
            voiceState.isListening && settings.handsFreeLiveMode -> "Mic Live"
            voiceState.isListening -> "Listening"
            runState.status == AgentRunStatus.OBSERVING -> "Reading"
            runState.status == AgentRunStatus.THINKING -> "Thinking"
            runState.status == AgentRunStatus.ACTING -> "Acting"
            runState.status == AgentRunStatus.AWAITING_CONFIRM -> "Confirm"
            isServiceConnected -> "Ready"
            else -> "Voice Ready"
        }
    }

    val statusLine = remember(
        settings.assistantName,
        settings.handsFreeLiveMode,
        isBackgroundServiceRunning,
        isBackgroundPaused,
        voiceState.isListening,
        voiceOutputState.isSynthesizing,
        voiceOutputState.isSpeaking,
        runState.status,
        runState.currentActionLabel
    ) {
        when {
            voiceOutputState.isSynthesizing -> "Generating ${settings.activeVoiceName} voice..."
            voiceOutputState.isSpeaking && settings.handsFreeLiveMode -> "Speaking — talk anytime to interrupt"
            voiceOutputState.isSpeaking -> "${settings.assistantName} is speaking..."
            isBackgroundPaused -> "Background listening paused"
            voiceState.isListening && isBackgroundServiceRunning -> "Listening everywhere — even in other apps!"
            voiceState.isListening && settings.handsFreeLiveMode -> "Mic is always open — just speak!"
            voiceState.isListening -> "${settings.assistantName} is listening..."
            runState.status == AgentRunStatus.ACTING -> runState.currentActionLabel
            runState.status == AgentRunStatus.THINKING -> "${settings.assistantName} is thinking..."
            runState.status == AgentRunStatus.OBSERVING -> "Reading your screen..."
            runState.status == AgentRunStatus.AWAITING_CONFIRM -> "Waiting for your permission..."
            else -> "${settings.assistantName} is ready for your command"
        }
    }

    val greetingText = remember(settings.ownerName) {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val prefix = when (hour) {
            in 5..11 -> "Good morning"
            in 12..16 -> "Good afternoon"
            in 17..20 -> "Good evening"
            else -> "Good night"
        }
        if (settings.ownerName.isNotBlank()) "$prefix, ${settings.ownerName}" else "$prefix!"
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "top_bar") {
                TopCompanionHeader(
                    assistantName = settings.assistantName,
                    statusLabel = statusWord,
                    currentMood = currentMood,
                    isActive = voiceState.isListening || voiceOutputState.isSpeaking || runState.isActive,
                    onMenuClick = onOpenApiKeySettings,
                    onAvatarClick = onMicClicked
                )
            }

            item(key = "greeting_row") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = greetingText,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            voiceState.isListening -> MaterialTheme.colorScheme.error
                                            voiceOutputState.isSpeaking || runState.isActive -> MaterialTheme.colorScheme.primary
                                            else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
                                        }
                                    )
                            )
                            Text(
                                text = statusLine,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Surface(
                            onClick = onOpenApiKeySettings,
                            shape = RoundedCornerShape(50.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                            modifier = Modifier.padding(top = 2.dp)
                        ) {
                            Text(
                                text = if (settings.voiceRepliesEnabled) {
                                    if (settings.usingKokoro) "${settings.activeVoiceName} • Kokoro" else "${settings.activeVoiceName} • ${settings.voiceExpression}"
                                } else {
                                    "Muted"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    // Streak flame badge matching reference screenshot
                    Surface(
                        shape = RoundedCornerShape(50.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)),
                        modifier = Modifier.testTag("streak_badge")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.LocalFireDepartment,
                                contentDescription = "Daily streak",
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = settings.interactionStreak.toString(),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                    }
                }
            }

            item(key = "avatar_stage") {
                CompanionPortraitStage(
                    assistantName = settings.assistantName,
                    currentMood = currentMood,
                    isListening = voiceState.isListening,
                    isSpeaking = voiceOutputState.isSpeaking,
                    isWorking = runState.isActive,
                    mouthOpenness = mouthOpenness,
                    isHandsFree = settings.handsFreeLiveMode,
                    onAvatarTap = onMicClicked
                )
            }

            item(key = "spoken_caption") {
                val captionText = when {
                    voiceState.isListening && voiceState.partialText.isNotBlank() -> voiceState.partialText
                    voiceState.errorMessage != null -> voiceState.errorMessage
                    runState.status == AgentRunStatus.FAILED -> runState.errorMessage ?: "Could not complete request."
                    voiceOutputState.isCoolingDown && runState.assistantReply.isNotBlank() -> runState.assistantReply
                    voiceOutputState.errorMessage != null -> voiceOutputState.errorMessage
                    runState.assistantReply.isNotBlank() -> runState.assistantReply
                    runState.currentThought.isNotBlank() -> runState.currentThought
                    else -> "Tap the mic and tell me anything to do!"
                }
                val isError = voiceState.errorMessage != null ||
                    (voiceOutputState.errorMessage != null && !voiceOutputState.isCoolingDown) ||
                    runState.status == AgentRunStatus.FAILED

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(horizontal = 8.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Text(
                                text = settings.assistantName.uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                        Text(
                            text = captionText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = when {
                                isError -> MaterialTheme.colorScheme.error
                                voiceOutputState.isCoolingDown && runState.assistantReply.isBlank() -> MaterialTheme.colorScheme.tertiary
                                else -> MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (runState.assistantReply.isNotBlank() && !isError) {
                            IconButton(
                                onClick = if (voiceOutputState.isSpeaking) onStopSpeaking else onReplayReply,
                                modifier = Modifier.testTag("caption_replay_button")
                            ) {
                                Icon(
                                    imageVector = if (voiceOutputState.isSpeaking) Icons.Rounded.Stop else Icons.Rounded.VolumeUp,
                                    contentDescription = if (voiceOutputState.isSpeaking) "Stop speaking" else "Replay voice reply",
                                    tint = if (voiceOutputState.isSpeaking) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                    }

                    if (runState.isActive && runState.status != AgentRunStatus.AWAITING_CONFIRM) {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth(0.7f)
                                .height(3.dp)
                                .clip(RoundedCornerShape(50)),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.outlineVariant
                        )
                    }
                }
            }

            // Contextual alerts only when action is needed
            item(key = "alerts") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AnimatedVisibility(
                        visible = runState.status == AgentRunStatus.FAILED ||
                            runState.status == AgentRunStatus.AWAITING_CONFIRM,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        ContextualAlertCard(
                            runState = runState,
                            onConfirm = onConfirmSensitive,
                            onDismiss = onDismissRunBanner,
                            onOpenApiKeySettings = onOpenApiKeySettings
                        )
                    }

                    if (!isServiceConnected && runState.status != AgentRunStatus.FAILED) {
                        CompactAccessibilityBanner(
                            onEnable = onOpenAccessibilitySettings,
                            onAskMode = {
                                onPlanModeChange(true)
                                onComposerExpandedChange(true)
                            }
                        )
                    }
                }
            }

            // Horizontal Quick Action pills row (mirrors Music / Study / Vent / Photo)
            item(key = "quick_chips") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    quickCommands.forEach { cmd ->
                        Surface(
                            onClick = { onQuickCommandClick(cmd) },
                            shape = RoundedCornerShape(50.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .heightIn(min = 44.dp)
                                .testTag("quick_cmd_card_${cmd.id}")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = iconForQuickCommand(cmd.iconName),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = cmd.title,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    Surface(
                        onClick = { showAddDialog = true },
                        shape = RoundedCornerShape(50.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .heightIn(min = 44.dp)
                            .testTag("add_quick_task_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = "Add quick task",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Add",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            // 3-card companion dashboard row (MODEL / TODAY / MOOD — 100% real live values)
            item(key = "info_tiles") {
                val now = remember { Date() }
                val dayNumber = remember(now) { SimpleDateFormat("d", Locale.getDefault()).format(now) }
                val dayMonth = remember(now) { SimpleDateFormat("EEE MMM", Locale.getDefault()).format(now) }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Model tile
                    Surface(
                        onClick = onOpenApiKeySettings,
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "MODEL",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = settings.activeModelShortLabel,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = when {
                                    settings.usingOpenRouter -> "OpenRouter"
                                    settings.usingCustomApiKey -> "API Key"
                                    else -> "Firebase"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    // Today tile (real device date)
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "TODAY",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = dayNumber,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CalendarToday,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(11.dp)
                                )
                                Text(
                                    text = dayMonth,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    // Mood tile (live companion mood)
                    Surface(
                        onClick = onMicClicked,
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "MOOD",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            MoodHeartIcon(
                                mood = currentMood,
                                modifier = Modifier.size(22.dp)
                            )
                            Text(
                                text = currentMood.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Bottom Voice-first bar / Expandable command composer (mirrors reference "Voice-only mode active")
            item(key = "voice_bar") {
                VoiceCommandBar(
                    commandInput = commandInput,
                    isPlanOnlyMode = isPlanOnlyMode,
                    isExpanded = isComposerExpanded,
                    isAgentRunning = runState.isActive,
                    voiceState = voiceState,
                    settings = settings,
                    onCommandChange = onCommandChange,
                    onPlanModeChange = onPlanModeChange,
                    onToggleExpanded = { onComposerExpandedChange(!isComposerExpanded) },
                    onToggleVoiceReplies = { onToggleVoiceReplies(!settings.voiceRepliesEnabled) },
                    onToggleHandsFree = { onToggleHandsFree(!settings.handsFreeLiveMode) },
                    onRunClicked = onRunClicked,
                    onStopClicked = onStopClicked,
                    onMicClicked = onMicClicked
                )
            }

            item(key = "bottom_space") { Spacer(modifier = Modifier.height(6.dp)) }
        }
    }
}

@Composable
private fun VoiceCommandBar(
    commandInput: String,
    isPlanOnlyMode: Boolean,
    isExpanded: Boolean,
    isAgentRunning: Boolean,
    voiceState: VoiceInputState,
    settings: AgentSettings,
    onCommandChange: (String) -> Unit,
    onPlanModeChange: (Boolean) -> Unit,
    onToggleExpanded: () -> Unit,
    onToggleVoiceReplies: () -> Unit,
    onToggleHandsFree: () -> Unit,
    onRunClicked: () -> Unit,
    onStopClicked: () -> Unit,
    onMicClicked: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            width = 1.dp,
            color = if (voiceState.isListening) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        )
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = onToggleVoiceReplies,
                    modifier = Modifier.testTag("toggle_voice_bar_mute")
                ) {
                    Icon(
                        imageVector = if (settings.voiceRepliesEnabled) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff,
                        contentDescription = if (settings.voiceRepliesEnabled) "Mute voice replies" else "Unmute voice replies",
                        tint = if (settings.voiceRepliesEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(onClick = onToggleExpanded)
                ) {
                    Text(
                        text = when {
                            voiceState.isListening && settings.handsFreeLiveMode -> "Hands-free LIVE"
                            voiceState.isListening -> "Listening..."
                            isExpanded -> "Type a task or chat"
                            settings.handsFreeLiveMode -> "Always-on mic ready"
                            else -> "Tap mic to speak"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${settings.voiceLanguage.displayName} • ${if (isPlanOnlyMode) "Ask mode" else "Screen control"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Hands-free LIVE toggle chip (min 48dp touch target)
                Surface(
                    onClick = onToggleHandsFree,
                    shape = RoundedCornerShape(50.dp),
                    color = if (settings.handsFreeLiveMode) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLowest
                    },
                    border = BorderStroke(
                        1.dp,
                        if (settings.handsFreeLiveMode) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        }
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("hands_free_live_pill")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(
                                    if (settings.handsFreeLiveMode) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                )
                        )
                        Text(
                            text = if (settings.handsFreeLiveMode) "LIVE" else "OFF",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (settings.handsFreeLiveMode) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }

                Surface(
                    onClick = onMicClicked,
                    shape = CircleShape,
                    color = if (voiceState.isListening) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("voice_mic_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (voiceState.isListening) Icons.Rounded.GraphicEq else Icons.Rounded.Mic,
                            contentDescription = if (voiceState.isListening) "Stop listening" else "Speak command",
                            tint = if (voiceState.isListening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }

                IconButton(
                    onClick = onToggleExpanded,
                    modifier = Modifier.testTag("expand_composer_button")
                ) {
                    Icon(
                        imageVector = if (isExpanded) Icons.Rounded.KeyboardArrowDown else Icons.Rounded.KeyboardArrowUp,
                        contentDescription = if (isExpanded) "Hide keyboard box" else "Open keyboard box",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            AnimatedVisibility(
                visible = isExpanded,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = commandInput,
                        onValueChange = onCommandChange,
                        placeholder = {
                            Text(
                                text = stringResource(R.string.command_placeholder),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        minLines = 1,
                        maxLines = 3,
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("command_input_field")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Surface(
                            shape = RoundedCornerShape(50.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Row(modifier = Modifier.padding(3.dp)) {
                                ModePillTab(
                                    label = "Run",
                                    selected = !isPlanOnlyMode,
                                    onClick = { onPlanModeChange(false) },
                                    modifier = Modifier.testTag("mode_run_tab")
                                )
                                ModePillTab(
                                    label = "Ask",
                                    selected = isPlanOnlyMode,
                                    onClick = { onPlanModeChange(true) },
                                    modifier = Modifier.testTag("mode_plan_tab")
                                )
                            }
                        }

                        if (isAgentRunning) {
                            Button(
                                onClick = onStopClicked,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError
                                ),
                                modifier = Modifier.testTag("stop_agent_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Stop,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Stop")
                            }
                        } else {
                            Button(
                                onClick = onRunClicked,
                                enabled = commandInput.isNotBlank(),
                                modifier = Modifier.testTag("launch_command_button")
                            ) {
                                Icon(
                                    imageVector = if (isPlanOnlyMode) Icons.Rounded.AutoAwesome else Icons.AutoMirrored.Rounded.Send,
                                    contentDescription = null,
                                    modifier = Modifier.size(17.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (isPlanOnlyMode) "Ask" else "Start")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModePillTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        modifier = modifier
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ContextualAlertCard(
    runState: AgentRunState,
    onConfirm: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    onOpenApiKeySettings: () -> Unit
) {
    val accent = if (runState.status == AgentRunStatus.FAILED) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.tertiary
    }
    val isKeyOrAppCheckError = runState.status == AgentRunStatus.FAILED &&
        (runState.errorMessage?.contains("app check", ignoreCase = true) == true ||
            runState.errorMessage?.contains("api key", ignoreCase = true) == true)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("live_console_card"),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.55f))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (runState.status == AgentRunStatus.FAILED) Icons.Rounded.ErrorOutline else Icons.Rounded.Security,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = if (runState.status == AgentRunStatus.FAILED) "Could not run" else "Confirmation needed",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                if (!runState.isActive) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("dismiss_console_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Dismiss",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            if (isKeyOrAppCheckError) {
                Button(
                    onClick = onOpenApiKeySettings,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("open_api_key_settings_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Key,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Add Gemini API Key")
                }
            }

            if (runState.status == AgentRunStatus.AWAITING_CONFIRM) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { onConfirm(true) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("confirm_proceed_button")
                    ) {
                        Text(stringResource(R.string.btn_confirm_action))
                    }
                    OutlinedButton(
                        onClick = { onConfirm(false) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("confirm_cancel_button")
                    ) {
                        Text(stringResource(R.string.btn_cancel_action))
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactAccessibilityBanner(
    onEnable: () -> Unit,
    onAskMode: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.AccessibilityNew,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = "Turn on Accessibility to control apps",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = onEnable,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.tertiary,
                    contentColor = MaterialTheme.colorScheme.onTertiary
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier.testTag("enable_accessibility_button")
            ) {
                Text("Enable", style = MaterialTheme.typography.labelLarge)
            }
            OutlinedButton(
                onClick = onAskMode,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier.testTag("try_plan_mode_button")
            ) {
                Text("Chat", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
