package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.platform.LocalContext
import com.example.voice.asr.AsrModelStore
import com.example.voice.asr.TinyAsrNative
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.agent.AssistantLanguage
import com.example.data.AgentSettings
import com.example.data.TtsEngineType
import com.example.voice.kokoro.KOKORO_VOICES
import com.example.voice.DEFAULT_GEMINI_TTS_MODEL
import com.example.voice.GEMINI_TTS_VOICES
import com.example.voice.GEMINI_VOICE_EXPRESSIONS
import com.example.voice.VoiceOutputState
import java.util.Locale

private val ASSISTANT_NAME_PRESETS = listOf("Maya", "Aria", "Nadia", "Priya")

@Composable
fun AssistantVoiceCard(
    settings: AgentSettings,
    voiceOutputState: VoiceOutputState,
    isBackgroundServiceRunning: Boolean = false,
    isBackgroundPaused: Boolean = false,
    onAssistantNameChange: (String) -> Unit,
    onOwnerNameChange: (String) -> Unit,
    onVoiceRepliesToggle: (Boolean) -> Unit,
    onHandsFreeToggle: (Boolean) -> Unit,
    onBackgroundListeningToggle: (Boolean) -> Unit = {},
    onOpenBatterySettings: () -> Unit = {},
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
    onSelectSpeechEngine: (Boolean) -> Unit,
    onSelectSpeechLanguage: (String) -> Unit,
    onDownloadKokoro: () -> Unit
) {
    var nameDraft by remember(settings.assistantName) { mutableStateOf(settings.assistantName) }
    var ownerDraft by remember(settings.ownerName) { mutableStateOf(settings.ownerName) }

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
                        imageVector = Icons.Rounded.RecordVoiceOver,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Column {
                        Text(
                            text = if (settings.usingKokoro) "Kokoro TTS" else "Gemini Live TTS",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (settings.usingKokoro) "on-device • English" else buildString {
                                append(voiceOutputState.lastModelUsed.ifBlank { DEFAULT_GEMINI_TTS_MODEL })
                                if (voiceOutputState.switchedFromModelId != null) append(" (auto)")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = if (voiceOutputState.isCoolingDown) {
                                MaterialTheme.colorScheme.tertiary
                            } else {
                                MaterialTheme.colorScheme.primary
                            }
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(50.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = settings.activeVoiceName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }

            SpeechInputOptions(settings, onSelectSpeechEngine, onSelectSpeechLanguage)

            // Which engine speaks the AI replies
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Reply Voice Engine",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                EngineOptionRow(
                    title = "Gemini Voice",
                    subtitle = "Online • Bengali, Hindi, English • uses API quota",
                    selected = !settings.usingKokoro,
                    onClick = { onSelectTtsEngine(TtsEngineType.GEMINI) },
                    testTag = "tts_engine_gemini"
                )
                EngineOptionRow(
                    title = "Kokoro TTS",
                    subtitle = "On-device • English only • no voice quota",
                    selected = settings.usingKokoro,
                    onClick = { onSelectTtsEngine(TtsEngineType.KOKORO) },
                    testTag = "tts_engine_kokoro"
                )
                if (settings.usingKokoro) {
                    val percent = voiceOutputState.kokoroDownloadPercent
                    when {
                        percent != null -> Text(
                            text = "Downloading Kokoro... $percent%",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        !voiceOutputState.kokoroInstalled -> Button(
                            onClick = onDownloadKokoro,
                            modifier = Modifier.fillMaxWidth().testTag("kokoro_download_button")
                        ) {
                            Text("Download Kokoro (about 97 MB)")
                        }
                        else -> Text(
                            text = "Kokoro is ready. AI replies will be in English.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                voiceOutputState.kokoroNote?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }

            if (!settings.usingKokoro) {
            Text(
                text = buildString {
                    append("Defaults to the highest-quota voice model (gemini-3.8-flash-lite-tts) with Speaker 1 — ")
                    append(settings.activeVoiceName)
                    append(", and auto-switches across free Gemini TTS models if one hits 429.")
                    if (voiceOutputState.cooldownModelIds.isNotEmpty()) {
                        append(" (${voiceOutputState.cooldownModelIds.size} cooling down)")
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            }

            // Assistant name + user greeting name
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = nameDraft,
                    onValueChange = {
                        nameDraft = it.take(18)
                        if (it.isNotBlank()) onAssistantNameChange(it)
                    },
                    label = { Text("Assistant Name") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("assistant_name_input")
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ASSISTANT_NAME_PRESETS.forEach { preset ->
                        val selected = settings.assistantName.equals(preset, ignoreCase = true)
                        Surface(
                            onClick = {
                                nameDraft = preset
                                onAssistantNameChange(preset)
                            },
                            shape = RoundedCornerShape(50.dp),
                            color = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLowest
                            },
                            border = BorderStroke(
                                1.dp,
                                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier
                                .heightIn(min = 40.dp)
                                .testTag("assistant_name_preset_${preset.lowercase()}")
                        ) {
                            Text(
                                text = preset,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = ownerDraft,
                    onValueChange = {
                        ownerDraft = it.take(20)
                        onOwnerNameChange(it)
                    },
                    label = { Text("Your Name (Greeting)") },
                    placeholder = { Text("e.g., Shazid") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("owner_name_input")
                )
            }

            VoiceToggleRow(
                title = "Speak replies (${settings.activeVoiceName})",
                subtitle = if (settings.usingKokoro) {
                    "On-device Kokoro voice"
                } else {
                    "Fast streaming Gemini 3.8 Flash TTS with ${settings.voiceExpression} expression"
                },
                checked = settings.voiceRepliesEnabled,
                onCheckedChange = onVoiceRepliesToggle,
                testTag = "toggle_voice_replies"
            )
            VoiceToggleRow(
                title = "Always-on hands-free mic",
                subtitle = "Keep mic live & interrupt naturally anytime while she speaks",
                checked = settings.handsFreeLiveMode,
                onCheckedChange = onHandsFreeToggle,
                testTag = "toggle_hands_free_live"
            )
            VoiceToggleRow(
                title = if (isBackgroundServiceRunning && !isBackgroundPaused) {
                    "Listen in background • Active"
                } else if (isBackgroundPaused) {
                    "Listen in background • Paused"
                } else {
                    "Listen in background"
                },
                subtitle = "Stay listening, reply, and run tasks even while using other apps (shows mic notification)",
                checked = settings.backgroundListeningEnabled,
                onCheckedChange = onBackgroundListeningToggle,
                testTag = "toggle_background_listening"
            )
            if (settings.backgroundListeningEnabled) {
                OutlinedButton(
                    onClick = onOpenBatterySettings,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("battery_optimization_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BatteryChargingFull,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Allow Unrestricted Battery")
                }
            }
            VoiceToggleRow(
                title = "Auto-run after speaking",
                subtitle = "Start executing immediately as soon as you finish speaking",
                checked = settings.voiceAutoRun,
                onCheckedChange = onVoiceAutoRunToggle,
                testTag = "toggle_voice_auto_run"
            )
            VoiceToggleRow(
                title = "Speak step updates",
                subtitle = "Also announce intermediate screen actions while working",
                checked = settings.speakProgressSteps,
                onCheckedChange = onSpeakProgressToggle,
                enabled = settings.voiceRepliesEnabled,
                testTag = "toggle_speak_progress"
            )

            if (!settings.usingKokoro) {
            // Expression chips (Default: Friendly)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Expression Style",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GEMINI_VOICE_EXPRESSIONS.forEach { expr ->
                        val selected = settings.voiceExpression.equals(expr.id, ignoreCase = true)
                        Surface(
                            onClick = { onVoiceExpressionSelect(expr.id) },
                            shape = RoundedCornerShape(50.dp),
                            color = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLowest
                            },
                            border = BorderStroke(
                                1.dp,
                                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier.testTag("voice_expr_${expr.id.lowercase()}")
                        ) {
                            Text(
                                text = expr.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                            )
                        }
                    }
                }
            }
            }

            if (!settings.usingKokoro) {
            // Language selector
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Reply Language",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AssistantLanguage.entries.forEach { lang ->
                        val selected = settings.voiceLanguage == lang
                        Surface(
                            onClick = { onVoiceLanguageSelect(lang) },
                            shape = RoundedCornerShape(50.dp),
                            color = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLowest
                            },
                            border = BorderStroke(
                                1.dp,
                                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier.testTag("voice_lang_${lang.name.lowercase()}")
                        ) {
                            Text(
                                text = lang.shortLabel,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                            )
                        }
                    }
                }
            }
            }

            if (settings.usingKokoro) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Kokoro Voice",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    KOKORO_VOICES.forEach { option ->
                        EngineOptionRow(
                            title = option.label,
                            subtitle = option.description,
                            selected = settings.kokoroVoice == option.id,
                            onClick = { onSelectKokoroVoice(option.id) },
                            testTag = "kokoro_voice_${option.id}"
                        )
                    }
                }
            } else {
            // Speaker list (Default: Lora)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Speaker Voice",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                GEMINI_TTS_VOICES.forEach { option ->
                    val selected = settings.selectedVoiceName.equals(option.name, ignoreCase = true)
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectVoice(option.name) }
                            .testTag("gemini_voice_${option.name.lowercase()}"),
                        shape = RoundedCornerShape(14.dp),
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
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                contentDescription = if (selected) "Selected" else "Not selected",
                                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = option.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (option.isDefault) {
                                        Surface(
                                            shape = RoundedCornerShape(50.dp),
                                            color = MaterialTheme.colorScheme.secondaryContainer
                                        ) {
                                            Text(
                                                text = "Default",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = option.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
            }

            // Playback speed slider (1.00x = pure natural Gemini voice)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Playback Speed",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = String.format(Locale.US, "%.2fx", settings.voiceRate),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Slider(
                    value = settings.voiceRate,
                    onValueChange = onVoiceRateChange,
                    valueRange = 0.80f..1.25f,
                    modifier = Modifier.testTag("slider_voice_rate")
                )
            }

            // Test voice button
            if (voiceOutputState.isSpeaking || voiceOutputState.isSynthesizing) {
                Button(
                    onClick = onStopSpeaking,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("stop_test_voice_button")
                ) {
                    if (voiceOutputState.isSynthesizing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onError
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Generating ${settings.activeVoiceName} voice...")
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Stop,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Stop Voice")
                    }
                }
            } else {
                Button(
                    onClick = onTestVoice,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("test_female_voice_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.VolumeUp,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Test ${settings.activeVoiceName}")
                }
            }

            voiceOutputState.errorMessage?.let { err ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
                ) {
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun EngineOptionRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).testTag(testTag),
        shape = RoundedCornerShape(14.dp),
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
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                contentDescription = if (selected) "Selected" else "Not selected",
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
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
        }
    }
}

@Composable
private fun VoiceToggleRow(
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

/** How your own speech is turned into text. */
@Composable
private fun SpeechInputOptions(
    settings: AgentSettings,
    onSelectEngine: (Boolean) -> Unit,
    onSelectLanguage: (String) -> Unit
) {
    val context = LocalContext.current
    val download by AsrModelStore.state.collectAsState()
    LaunchedEffect(Unit) { AsrModelStore.refresh(context) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Your Speech Recognition",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        EngineOptionRow(
            title = "Phone (Google)",
            subtitle = "The recognizer built into your phone",
            selected = !settings.useTinyAsr,
            onClick = { onSelectEngine(false) },
            testTag = "speech_engine_system"
        )
        EngineOptionRow(
            title = "TinyASR",
            subtitle = "On-device • বাংলা + English",
            selected = settings.useTinyAsr,
            onClick = { onSelectEngine(true) },
            testTag = "speech_engine_tinyasr"
        )
        if (settings.useTinyAsr) {
            val percent = download.percent
            when {
                percent != null -> Text(
                    text = "Downloading speech models... $percent%",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
                !download.installed -> Button(
                    onClick = { AsrModelStore.download(context) },
                    modifier = Modifier.fillMaxWidth().testTag("tinyasr_download_button")
                ) {
                    Text("Download speech models (about 75 MB)")
                }
                !TinyAsrNative.available -> Text(
                    text = "TinyASR is missing from this build. The phone recognizer is used.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
                else -> Text(
                    text = "TinyASR is ready.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            download.error?.let {
                Text(text = it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            listOf("bn" to "I speak বাংলা", "en" to "I speak English", "auto" to "Auto detect").forEach { (code, label) ->
                EngineOptionRow(
                    title = label,
                    subtitle = if (code == "auto") "Can guess wrong on very short commands" else "Most reliable",
                    selected = settings.speechLanguage == code,
                    onClick = { onSelectLanguage(code) },
                    testTag = "speech_language_$code"
                )
            }
        }
    }
}
