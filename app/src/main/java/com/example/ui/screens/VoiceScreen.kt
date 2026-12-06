package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.HarshAppViewModel
import com.example.ui.components.AnimatedHarshOrb
import com.example.ui.components.FirebaseSetupGuideCard
import com.example.ui.components.HarshGlassCard
import com.example.ui.components.OrbMode
import com.example.ui.components.isFirebaseMissingMessage
import com.example.voice.VoiceAssistantForegroundService
import kotlinx.coroutines.launch

@Composable
fun VoiceScreen(viewModel: HarshAppViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val voiceState by viewModel.voiceState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val firebaseStatus by viewModel.firebaseStatus.collectAsStateWithLifecycle()
    val (badgeLabel, badgeIsError) = viewModel.resolveConnectionBadge(isOnline, settings, firebaseStatus)
    val isStreaming by viewModel.isChatStreaming.collectAsStateWithLifecycle()
    val chatError by viewModel.chatError.collectAsStateWithLifecycle()
    val lastReply by viewModel.lastVoiceReply.collectAsStateWithLifecycle()
    val isServiceActive by VoiceAssistantForegroundService.isRunning.collectAsStateWithLifecycle()

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        viewModel.refreshPermissions()
        if (grants[Manifest.permission.RECORD_AUDIO] == true) {
            viewModel.voiceManager.startListening(
                localeTag = settings.voiceLocaleTag,
                requireWakeWord = settings.wakeWordEnabled,
                continuous = settings.continuousVoiceMode
            )
        }
    }

    fun requestMicAndRun(action: () -> Unit) {
        val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (hasMic) {
            action()
        } else {
            val perms = buildList {
                add(Manifest.permission.RECORD_AUDIO)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    add(Manifest.permission.POST_NOTIFICATIONS)
                }
            }.toTypedArray()
            micPermLauncher.launch(perms)
        }
    }

    val orbMode = when {
        voiceState.errorMessage != null -> OrbMode.ERROR
        voiceState.isListening -> OrbMode.LISTENING
        isStreaming -> OrbMode.THINKING
        voiceState.isSpeaking -> OrbMode.SPEAKING
        else -> OrbMode.IDLE
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        item {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Voice Assistant",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Say \"Hey Harsh AI\" • Hindi • Hinglish • English",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(6.dp))
                com.example.ui.components.ConnectivityBadge(
                    isOnline = isOnline,
                    providerLabel = badgeLabel,
                    isError = badgeIsError
                )
            }
        }

        // Interactive Audio-Reactive Orb
        item {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(216.dp)
                        .clip(CircleShape)
                        .clickable {
                            if (voiceState.isListening) {
                                viewModel.voiceManager.stopListening()
                            } else {
                                requestMicAndRun {
                                    viewModel.voiceManager.startListening(
                                        localeTag = settings.voiceLocaleTag,
                                        requireWakeWord = false,
                                        continuous = settings.continuousVoiceMode
                                    )
                                }
                            }
                        }
                        .testTag("voice_orb_button")
                ) {
                    AnimatedHarshOrb(mode = orbMode, rmsDb = voiceState.rmsDb, size = 210.dp)
                    Icon(
                        imageVector = if (voiceState.isListening) Icons.Default.GraphicEq else Icons.Default.Mic,
                        contentDescription = "Toggle voice listening",
                        tint = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.size(44.dp)
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = when {
                        voiceState.isListening -> "Listening (${settings.voiceLocaleTag})..."
                        isStreaming -> "Harsh AI is thinking..."
                        voiceState.isSpeaking -> "Speaking response..."
                        else -> "Tap orb to speak a command or question"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )

                val transcript = voiceState.partialTranscript.ifBlank { voiceState.lastFinalTranscript }
                if (transcript.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    HarshGlassCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text("YOU SAID", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(transcript, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }

                if (lastReply.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    HarshGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        accentBorder = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text("HARSH AI RESPONSE", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(lastReply, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }

                val showFirebaseGuide = viewModel.shouldShowFirebaseSetupGuide(settings, firebaseStatus) ||
                    isFirebaseMissingMessage(chatError)
                val visibleError = voiceState.errorMessage ?: chatError?.takeUnless { isFirebaseMissingMessage(it) }
                if (showFirebaseGuide) {
                    Spacer(modifier = Modifier.height(8.dp))
                    FirebaseSetupGuideCard(
                        packageName = firebaseStatus.packageName,
                        onUseOfflineMode = { viewModel.switchToOfflineMode() },
                        onOpenSettings = { viewModel.navigateToSettings() },
                        compact = true
                    )
                }
                if (visibleError != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = visibleError,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        }

        // Action Buttons (Stop Speaking / Listen / Stop)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        if (voiceState.isListening) {
                            viewModel.voiceManager.stopListening()
                        } else {
                            requestMicAndRun {
                                viewModel.voiceManager.startListening(
                                    localeTag = settings.voiceLocaleTag,
                                    requireWakeWord = false,
                                    continuous = settings.continuousVoiceMode
                                )
                            }
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("voice_listen_toggle_button")
                ) {
                    Icon(if (voiceState.isListening) Icons.Default.MicOff else Icons.Default.Mic, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (voiceState.isListening) "Stop Mic" else "Speak Now")
                }

                OutlinedButton(
                    onClick = { viewModel.voiceManager.stopSpeaking() },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("voice_stop_speaking_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.VolumeOff, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Stop Speaking")
                }
            }
        }

        // Recognition Language Selector
        item {
            HarshGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("Speech Recognition Language", style = MaterialTheme.typography.titleSmall)
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("hi-IN" to "Hindi / Hinglish", "en-IN" to "English (India)", "en-US" to "English (US)").forEach { (tag, label) ->
                            FilterChip(
                                selected = settings.voiceLocaleTag == tag,
                                onClick = { scope.launch { viewModel.settingsStore.setVoiceLocale(tag) } },
                                label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Speaking Speed
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Speaking Speed", style = MaterialTheme.typography.titleSmall)
                        Text("${"%.2f".format(settings.voiceSpeechRate)}x", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(
                        value = settings.voiceSpeechRate,
                        onValueChange = { rate -> scope.launch { viewModel.settingsStore.setVoiceSpeechRate(rate) } },
                        valueRange = 0.6f..1.8f,
                        modifier = Modifier.testTag("voice_speed_slider")
                    )

                    if (voiceState.availableVoices.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("TTS Voice Selection", style = MaterialTheme.typography.titleSmall)
                        Spacer(modifier = Modifier.height(6.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(voiceState.availableVoices) { voiceLabel ->
                                FilterChip(
                                    selected = voiceState.selectedVoiceName == voiceLabel,
                                    onClick = { viewModel.voiceManager.selectVoiceByDisplayLabel(voiceLabel) },
                                    label = { Text(voiceLabel, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Hands-free Wake Word & Continuous Mode Controls
        item {
            HarshGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Hands-Free \"Hey Harsh AI\" Mode", style = MaterialTheme.typography.titleSmall)
                            Text(
                                if (isServiceActive) "Foreground microphone service active (persistent notification)"
                                else "Starts explicit Android foreground voice service with mic permission",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = isServiceActive,
                            onCheckedChange = { enabled ->
                                if (enabled) {
                                    requestMicAndRun { viewModel.toggleHandsFreeForegroundService(true) }
                                } else {
                                    viewModel.toggleHandsFreeForegroundService(false)
                                }
                            },
                            modifier = Modifier.testTag("hands_free_wake_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Continuous Conversation", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Automatically resume listening after Harsh AI finishes speaking",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.continuousVoiceMode,
                            onCheckedChange = { enabled ->
                                scope.launch { viewModel.settingsStore.setContinuousVoice(enabled) }
                            },
                            modifier = Modifier.testTag("continuous_voice_switch")
                        )
                    }

                    if (isServiceActive) {
                        OutlinedButton(
                            onClick = { viewModel.toggleHandsFreeForegroundService(false) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.StopCircle, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Stop Background Voice Service")
                        }
                    }
                }
            }
        }
    }
}
