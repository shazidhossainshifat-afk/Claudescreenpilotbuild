package com.example.ui.screens

import android.os.Build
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.TtsEngineType
import com.example.agent.AiProvider
import com.example.agent.AssistantLanguage
import com.example.agent.GeminiModelOption
import com.example.agent.OPENROUTER_DEFAULT_MODEL_ID
import com.example.data.AgentSettings
import com.example.ui.components.StatusPill
import com.example.voice.ApiKeyUiState
import com.example.voice.VoiceOutputState
import kotlin.math.roundToInt

@Composable
fun ControlsScreen(
    isServiceConnected: Boolean,
    hasMicPermission: Boolean,
    settings: AgentSettings,
    apiKeyState: ApiKeyUiState,
    openRouterKeyState: ApiKeyUiState = ApiKeyUiState(),
    voiceOutputState: VoiceOutputState,
    isBackgroundServiceRunning: Boolean = false,
    isBackgroundPaused: Boolean = false,
    taskCount: Int,
    onOpenAccessibilitySettings: () -> Unit,
    onRequestMicPermission: () -> Unit,
    onOpenBatterySettings: () -> Unit = {},
    onAssistantNameChange: (String) -> Unit,
    onOwnerNameChange: (String) -> Unit,
    onVoiceRepliesToggle: (Boolean) -> Unit,
    onHandsFreeToggle: (Boolean) -> Unit,
    onBackgroundListeningToggle: (Boolean) -> Unit = {},
    onSpeakProgressToggle: (Boolean) -> Unit,
    onVoiceAutoRunToggle: (Boolean) -> Unit,
    onVoiceLanguageSelect: (AssistantLanguage) -> Unit,
    onSelectVoice: (String) -> Unit,
    onVoiceExpressionSelect: (String) -> Unit,
    onVoiceRateChange: (Float) -> Unit,
    onTestVoice: () -> Unit,
    onStopSpeaking: () -> Unit,
    onSelectTtsEngine: (TtsEngineType) -> Unit,
    onSelectKokoroVoice: (String) -> Unit,
    onDownloadKokoro: () -> Unit,
    onSelectAiProvider: (AiProvider) -> Unit = {},
    onSaveOpenRouterApiKey: (String) -> Unit = {},
    onClearOpenRouterApiKey: () -> Unit = {},
    onSelectModel: (GeminiModelOption) -> Unit,
    onSaveAndLoadApiKey: (String) -> Unit,
    onClearApiKey: () -> Unit,
    onSelectDirectModel: (String) -> Unit,
    onAutoRotateToggle: (Boolean) -> Unit,
    onRefreshCooldowns: () -> Unit,
    onVisionToggle: (Boolean) -> Unit,
    onConfirmSensitiveToggle: (Boolean) -> Unit,
    onOverlayToggle: (Boolean) -> Unit,
    onRunUntilDoneToggle: (Boolean) -> Unit,
    onMaxStepsChange: (Int) -> Unit,
    onStepDelayChange: (Long) -> Unit,
    onDarkThemeToggle: (Boolean) -> Unit,
    onActivityNotificationsToggle: (Boolean) -> Unit = {},
    onClearHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    var confirmClear by remember { mutableStateOf(false) }
    var apiKeyDraft by remember { mutableStateOf(settings.geminiApiKey) }
    var showApiKey by remember { mutableStateOf(false) }
    var openRouterKeyDraft by remember { mutableStateOf(settings.openRouterApiKey) }
    var showOpenRouterKey by remember { mutableStateOf(false) }

    LaunchedEffect(settings.geminiApiKey) {
        if (apiKeyDraft != settings.geminiApiKey && settings.geminiApiKey.isBlank()) {
            apiKeyDraft = ""
        } else if (apiKeyDraft.isBlank() && settings.geminiApiKey.isNotBlank()) {
            apiKeyDraft = settings.geminiApiKey
        }
    }

    LaunchedEffect(settings.openRouterApiKey) {
        if (openRouterKeyDraft != settings.openRouterApiKey && settings.openRouterApiKey.isBlank()) {
            openRouterKeyDraft = ""
        } else if (openRouterKeyDraft.isBlank() && settings.openRouterApiKey.isNotBlank()) {
            openRouterKeyDraft = settings.openRouterApiKey
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear Task History?") },
            text = { Text("This deletes all $taskCount saved run logs from this device.") },
            confirmButton = {
                Button(
                    onClick = {
                        onClearHistory()
                        confirmClear = false
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("confirm_clear_history_button")
                ) {
                    Text("Clear")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("Cancel") }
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
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item(key = "header") {
                Text(
                    text = "Controls",
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            item(key = "permissions") {
                SectionCard(title = "System Permissions") {
                    PermissionRow(
                        icon = Icons.Rounded.AccessibilityNew,
                        title = "Accessibility Service",
                        subtitle = if (isServiceConnected) "Connected and ready to read & tap" else "Required to control other apps",
                        isGranted = isServiceConnected,
                        actionLabel = if (isServiceConnected) "Manage" else "Enable",
                        onClick = onOpenAccessibilitySettings,
                        testTag = "controls_accessibility_button"
                    )
                    PermissionRow(
                        icon = Icons.Rounded.Mic,
                        title = "Microphone Input",
                        subtitle = if (hasMicPermission) "Voice commands enabled" else "Needed for hands-free voice tasks",
                        isGranted = hasMicPermission,
                        actionLabel = if (hasMicPermission) "Ready" else "Grant",
                        onClick = onRequestMicPermission,
                        testTag = "controls_mic_button"
                    )
                }
            }

            item(key = "voice_assistant") {
                AssistantVoiceCard(
                    settings = settings,
                    voiceOutputState = voiceOutputState,
                    isBackgroundServiceRunning = isBackgroundServiceRunning,
                    isBackgroundPaused = isBackgroundPaused,
                    onAssistantNameChange = onAssistantNameChange,
                    onOwnerNameChange = onOwnerNameChange,
                    onVoiceRepliesToggle = onVoiceRepliesToggle,
                    onSpeakProgressToggle = onSpeakProgressToggle,
                    onHandsFreeToggle = onHandsFreeToggle,
                    onBackgroundListeningToggle = onBackgroundListeningToggle,
                    onOpenBatterySettings = onOpenBatterySettings,
                    onVoiceAutoRunToggle = onVoiceAutoRunToggle,
                    onVoiceLanguageSelect = onVoiceLanguageSelect,
                    onSelectVoice = onSelectVoice,
                    onSelectTtsEngine = onSelectTtsEngine,
                    onSelectKokoroVoice = onSelectKokoroVoice,
                    onDownloadKokoro = onDownloadKokoro,
                    onVoiceExpressionSelect = onVoiceExpressionSelect,
                    onVoiceRateChange = onVoiceRateChange,
                    onTestVoice = onTestVoice,
                    onStopSpeaking = onStopSpeaking
                )
            }

            item(key = "ai_provider") {
                SectionCard(title = "AI Provider") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AiProvider.entries.forEach { provider ->
                            val selected = settings.aiProvider == provider
                            Surface(
                                onClick = { onSelectAiProvider(provider) },
                                shape = RoundedCornerShape(16.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLowest
                                },
                                border = BorderStroke(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant
                                    }
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("provider_${provider.name.lowercase()}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                        contentDescription = if (selected) "Selected" else "Not selected",
                                        tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = provider.displayName,
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        text = if (settings.aiProvider == AiProvider.LOCAL) {
                            "Runs on this phone without internet. English only. Each step can take minutes on a slow phone."
                        } else if (settings.aiProvider == AiProvider.OPENROUTER) {
                            "Using OpenRouter for replies & screen tasks. Gemini Live TTS remains active for spoken voice if your Gemini key is saved."
                        } else {
                            "Using Google Gemini for replies, screen tasks, and live voice."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (settings.aiProvider == AiProvider.LOCAL) {
                item(key = "local_model") {
                    SectionCard(title = "Offline Model") {
                        OfflineModelControls()
                    }
                }
            }

            if (settings.aiProvider == AiProvider.OPENROUTER) {
                item(key = "openrouter_config") {
                    SectionCard(title = "OpenRouter API Key") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Key,
                                contentDescription = null,
                                tint = if (settings.openRouterApiKey.isNotBlank()) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.tertiary
                                },
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = if (settings.openRouterApiKey.isNotBlank()) {
                                    "OpenRouter connected — running Free Models Router."
                                } else {
                                    "Paste your OpenRouter API key (sk-or-...) from openrouter.ai/keys."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        OutlinedTextField(
                            value = openRouterKeyDraft,
                            onValueChange = { openRouterKeyDraft = it },
                            label = { Text("OpenRouter API Key") },
                            placeholder = { Text("sk-or-v1-...") },
                            singleLine = true,
                            visualTransformation = if (showOpenRouterKey) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            trailingIcon = {
                                IconButton(
                                    onClick = { showOpenRouterKey = !showOpenRouterKey },
                                    modifier = Modifier.testTag("toggle_openrouter_key_visibility")
                                ) {
                                    Icon(
                                        imageVector = if (showOpenRouterKey) {
                                            Icons.Rounded.VisibilityOff
                                        } else {
                                            Icons.Rounded.Visibility
                                        },
                                        contentDescription = if (showOpenRouterKey) "Hide OpenRouter key" else "Show OpenRouter key",
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            },
                            shape = RoundedCornerShape(16.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("openrouter_api_key_input")
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = { onSaveOpenRouterApiKey(openRouterKeyDraft) },
                                enabled = !openRouterKeyState.isLoadingModels && openRouterKeyDraft.isNotBlank(),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("save_openrouter_key_button")
                            ) {
                                if (openRouterKeyState.isLoadingModels) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Verifying...")
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        modifier = Modifier.size(17.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Save & Connect", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            if (settings.openRouterApiKey.isNotBlank()) {
                                OutlinedButton(
                                    onClick = {
                                        openRouterKeyDraft = ""
                                        onClearOpenRouterApiKey()
                                    },
                                    enabled = !openRouterKeyState.isLoadingModels,
                                    modifier = Modifier.testTag("clear_openrouter_key_button")
                                ) {
                                    Text("Clear")
                                }
                            }
                        }

                        openRouterKeyState.statusMessage?.let { status ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            ) {
                                Text(
                                    text = status,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }

                        openRouterKeyState.errorMessage?.let { error ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
                            ) {
                                Text(
                                    text = error,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }

                        // Single locked default model matching user's screenshot
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("openrouter_default_model_card"),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = "Default model",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = "Free Models Router",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Surface(
                                            shape = RoundedCornerShape(50.dp),
                                            color = MaterialTheme.colorScheme.secondaryContainer
                                        ) {
                                            Text(
                                                text = "Default",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = OPENROUTER_DEFAULT_MODEL_ID,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = "Automatically routes across free OpenRouter models with vision & JSON support.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (settings.aiProvider == AiProvider.GEMINI) {
                item(key = "api_key") {
                    SectionCard(title = "Gemini API Key") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Key,
                            contentDescription = null,
                            tint = if (settings.usingCustomApiKey) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.tertiary
                            },
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (settings.usingCustomApiKey) {
                                "Direct API mode active — bypasses App Check on real devices."
                            } else {
                                "Paste your free key from aistudio.google.com to run on any phone without App Check errors."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    OutlinedTextField(
                        value = apiKeyDraft,
                        onValueChange = { apiKeyDraft = it },
                        label = { Text("Gemini API Key") },
                        placeholder = { Text("AIza...") },
                        singleLine = true,
                        visualTransformation = if (showApiKey) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            IconButton(
                                onClick = { showApiKey = !showApiKey },
                                modifier = Modifier.testTag("toggle_api_key_visibility")
                            ) {
                                Icon(
                                    imageVector = if (showApiKey) {
                                        Icons.Rounded.VisibilityOff
                                    } else {
                                        Icons.Rounded.Visibility
                                    },
                                    contentDescription = if (showApiKey) "Hide API key" else "Show API key",
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        },
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("gemini_api_key_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = { onSaveAndLoadApiKey(apiKeyDraft) },
                            enabled = !apiKeyState.isLoadingModels && apiKeyDraft.isNotBlank(),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("load_models_button")
                        ) {
                            if (apiKeyState.isLoadingModels) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Loading...")
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(17.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Save & Load Models", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        if (settings.usingCustomApiKey) {
                            OutlinedButton(
                                onClick = {
                                    apiKeyDraft = ""
                                    onClearApiKey()
                                },
                                enabled = !apiKeyState.isLoadingModels,
                                modifier = Modifier.testTag("clear_api_key_button")
                            ) {
                                Text("Clear")
                            }
                        }
                    }

                    Text(
                        text = "Stored locally on your device. Create a free key at aistudio.google.com.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    apiKeyState.statusMessage?.let { status ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        ) {
                            Text(
                                text = status,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }

                    apiKeyState.errorMessage?.let { error ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
                        ) {
                            Text(
                                text = error,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }

                    ToggleRow(
                        title = "Auto-switch on limit",
                        subtitle = "Automatically rotate to the next free Gemini model if one hits quota (429/503)",
                        checked = settings.autoRotateModels,
                        onCheckedChange = onAutoRotateToggle,
                        testTag = "toggle_auto_rotate"
                    )
                }
            }

                item(key = "models") {
                    SectionCard(title = "Gemini Free Model") {
                    if (settings.usingCustomApiKey) {
                        if (apiKeyState.cooldownModelIds.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${apiKeyState.cooldownModelIds.size} model(s) cooling down",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                                TextButton(
                                    onClick = onRefreshCooldowns,
                                    modifier = Modifier.testTag("refresh_cooldowns_button")
                                ) {
                                    Text("Refresh")
                                }
                            }
                        }

                        if (settings.discoveredModels.isEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Text(
                                    text = "Tap \"Save & Load Models\" above to fetch all available free Gemini models for your key.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(14.dp)
                                )
                            }
                        } else {
                            settings.discoveredModels.forEach { model ->
                                val selected = settings.selectedDirectModelId == model.id
                                val isCooling = model.id in apiKeyState.cooldownModelIds
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onSelectDirectModel(model.id) }
                                        .testTag("direct_model_${model.id}"),
                                    shape = RoundedCornerShape(16.dp),
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerLowest
                                    },
                                    border = BorderStroke(
                                        width = if (selected) 1.5.dp else 1.dp,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.outlineVariant
                                        }
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier.padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                            contentDescription = if (selected) "Selected" else "Not selected",
                                            tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = model.displayName,
                                                    style = MaterialTheme.typography.titleMedium,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false)
                                                )
                                                if (isCooling) {
                                                    Surface(
                                                        shape = RoundedCornerShape(50.dp),
                                                        color = MaterialTheme.colorScheme.tertiaryContainer
                                                    ) {
                                                        Row(
                                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.Rounded.Schedule,
                                                                contentDescription = null,
                                                                tint = MaterialTheme.colorScheme.tertiary,
                                                                modifier = Modifier.size(11.dp)
                                                            )
                                                            Text(
                                                                text = "Cooling",
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = MaterialTheme.colorScheme.onTertiaryContainer
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                            Text(
                                                text = model.id,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = FontFamily.Monospace,
                                                color = MaterialTheme.colorScheme.primary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Surface(
                                                    shape = RoundedCornerShape(50.dp),
                                                    color = MaterialTheme.colorScheme.secondaryContainer
                                                ) {
                                                    Text(
                                                        text = model.tierHint,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                                    )
                                                }
                                                if (model.description.isNotBlank()) {
                                                    Text(
                                                        text = model.description,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "${settings.discoveredModels.size} models discovered from your API key.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        GeminiModelOption.entries.forEach { option ->
                            val selected = settings.selectedModel == option
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectModel(option) }
                                    .testTag("model_option_${option.name.lowercase()}"),
                                shape = RoundedCornerShape(16.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLowest
                                },
                                border = BorderStroke(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                )
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Icon(
                                        imageVector = if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                        contentDescription = if (selected) "Selected" else "Not selected",
                                        tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text(
                                                text = option.displayName,
                                                style = MaterialTheme.typography.titleMedium,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Surface(
                                                shape = RoundedCornerShape(50.dp),
                                                color = MaterialTheme.colorScheme.secondaryContainer
                                            ) {
                                                Text(
                                                    text = option.freeTierLabel,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                        Text(
                                            text = option.tagline,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "Firebase AI Logic mode (emulator). Add your free API key above on standalone phones.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            }

            item(key = "safety") {
                SectionCard(title = "Safety & Execution") {
                    ToggleRow(
                        title = "Confirm sensitive actions",
                        subtitle = "Pause before payments, deletes, or sending messages",
                        checked = settings.confirmSensitiveActions,
                        onCheckedChange = onConfirmSensitiveToggle,
                        testTag = "toggle_confirm_sensitive"
                    )
                    ToggleRow(
                        title = "Visual screen capture",
                        subtitle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            "Send downscaled screenshot to Gemini for visual context"
                        } else {
                            "Requires Android 11+ (uses UI element tree on this device)"
                        },
                        checked = settings.visionEnabled,
                        enabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R,
                        onCheckedChange = onVisionToggle,
                        testTag = "toggle_vision"
                    )
                    ToggleRow(
                        title = "Floating Stop pill",
                        subtitle = "Show a compact overlay with Stop button while active",
                        checked = settings.showFloatingOverlay,
                        onCheckedChange = onOverlayToggle,
                        testTag = "toggle_overlay"
                    )
                    ToggleRow(
                        title = "Activity & Task Alerts",
                        subtitle = "Notify when tasks finish, fail, save memories, or run on schedule",
                        checked = settings.activityNotificationsEnabled,
                        onCheckedChange = onActivityNotificationsToggle,
                        testTag = "toggle_activity_notifications"
                    )
                    ToggleRow(
                        title = "Dark Obsidian theme",
                        subtitle = "Use high-contrast dark command center styling",
                        checked = settings.darkTheme,
                        onCheckedChange = onDarkThemeToggle,
                        testTag = "toggle_dark_theme"
                    )
                    ToggleRow(
                        title = "Run until finished",
                        subtitle = "Keep executing steps until the goal is complete or stopped",
                        checked = settings.runUntilDone,
                        onCheckedChange = onRunUntilDoneToggle,
                        testTag = "toggle_run_until_done"
                    )

                    if (!settings.runUntilDone) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Max steps per task",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "${settings.maxSteps} steps",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Slider(
                                value = settings.maxSteps.toFloat(),
                                onValueChange = { onMaxStepsChange(it.roundToInt()) },
                                valueRange = 5f..50f,
                                modifier = Modifier.testTag("slider_max_steps")
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Pause between actions",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${String.format(java.util.Locale.US, "%.1f", settings.stepDelayMs / 1000f)}s",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Slider(
                            value = settings.stepDelayMs.toFloat(),
                            onValueChange = { onStepDelayChange(it.roundToInt().toLong()) },
                            valueRange = 600f..2500f,
                            modifier = Modifier.testTag("slider_step_delay")
                        )
                    }
                }
            }

            item(key = "privacy") {
                SectionCard(title = "Privacy & Data") {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PrivacyTip,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "ScreenPilot only reads screen content while you actively run a task. Run history is stored locally on your device.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(
                        onClick = { confirmClear = true },
                        enabled = taskCount > 0,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("clear_history_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteSweep,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Clear Task History ($taskCount)")
                    }
                }
            }

            item(key = "spacer") { Spacer(modifier = Modifier.height(12.dp)) }
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            content()
        }
    }
}

@Composable
private fun PermissionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    isGranted: Boolean,
    actionLabel: String,
    onClick: () -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = if (isGranted) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.tertiaryContainer
            },
            modifier = Modifier.size(44.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (isGranted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (isGranted) {
            StatusPill(
                label = actionLabel,
                dotColor = MaterialTheme.colorScheme.primary,
                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.clickable(onClick = onClick)
            )
        } else {
            Button(
                onClick = onClick,
                modifier = Modifier.testTag(testTag)
            ) {
                Text(actionLabel)
            }
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
    enabled: Boolean = true
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            modifier = Modifier.testTag(testTag)
        )
    }
}
