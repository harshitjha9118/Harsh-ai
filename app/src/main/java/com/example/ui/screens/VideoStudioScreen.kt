package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.ui.HarshAppViewModel
import com.example.ui.components.FirebaseSetupGuideCard
import com.example.ui.components.HarshGlassCard
import com.example.ui.components.isFirebaseMissingMessage

@Composable
fun VideoStudioScreen(viewModel: HarshAppViewModel) {
    val context = LocalContext.current
    val state by viewModel.videoState.collectAsStateWithLifecycle()

    var nlCommand by remember { mutableStateOf("") }
    var seedancePrompt by remember { mutableStateOf("") }
    var seedanceApiKey by remember { mutableStateOf("") }
    var seedanceDuration by remember { mutableStateOf(5) }
    var seedanceRatio by remember { mutableStateOf("16:9") }
    var seedanceAudio by remember { mutableStateOf(true) }
    var seedanceKeyMessage by remember { mutableStateOf("") }

    LaunchedEffect(state.pendingNlCommand) {
        if (state.pendingNlCommand.isNotBlank()) {
            nlCommand = state.pendingNlCommand
            viewModel.clearPendingStudioInputs()
        }
    }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(6)
    ) { uris -> if (uris.isNotEmpty()) viewModel.setSelectedVideos(uris) }

    val exoPlayer = remember(context) {
        ExoPlayer.Builder(context).build()
    }

    LaunchedEffect(state.selectedUris) {
        exoPlayer.clearMediaItems()
        state.selectedUris.forEach { uri ->
            exoPlayer.addMediaItem(MediaItem.fromUri(uri))
        }
        if (state.selectedUris.isNotEmpty()) {
            exoPlayer.prepare()
        }
    }

    DisposableEffect(Unit) {
        onDispose { exoPlayer.release() }
    }

    val nlExamples = listOf(
        "Is video ko cinematic bana do",
        "Isme Hindi subtitles laga do",
        "Is video ko 30 second ki reel bana do",
        "Slow motion aur warm gold look kar do"
    )

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("AI Video Studio", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "Media3 Transformer • Trim • Merge • Reels • Hindi Subtitles",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Button(
                    onClick = {
                        videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                    },
                    modifier = Modifier.testTag("video_pick_button")
                ) {
                    Icon(Icons.Default.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Pick Clips")
                }
            }
        }

        item {
            HarshGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Seedance 2.5 AI Video Generator", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        "BytePlus ModelArk • Text-to-video • MP4",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    OutlinedTextField(
                        value = seedanceApiKey,
                        onValueChange = { seedanceApiKey = it },
                        label = { Text("BytePlus ModelArk API key") },
                        placeholder = { Text("Paste your API key") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(
                            onClick = {
                                viewModel.saveSeedanceApiKey(seedanceApiKey) { saved ->
                                    seedanceKeyMessage = if (saved) "API key securely saved on this device." else "Could not encrypt/save API key."
                                    if (saved) seedanceApiKey = ""
                                }
                            },
                            enabled = seedanceApiKey.isNotBlank()
                        ) { Text("Save API Key") }
                        if (seedanceKeyMessage.isNotBlank()) {
                            Text(seedanceKeyMessage, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    OutlinedTextField(
                        value = seedancePrompt,
                        onValueChange = { seedancePrompt = it },
                        label = { Text("Describe your video") },
                        placeholder = { Text("A cinematic drone shot over a misty Himalayan valley at sunrise…") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Aspect ratio", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("16:9", "9:16", "1:1").forEach { ratio ->
                            FilterChip(
                                selected = seedanceRatio == ratio,
                                onClick = { seedanceRatio = ratio },
                                label = { Text(ratio) }
                            )
                        }
                    }
                    Text("Duration", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(5, 10, 15, 20, 30).forEach { seconds ->
                            FilterChip(
                                selected = seedanceDuration == seconds,
                                onClick = { seedanceDuration = seconds },
                                label = { Text("${seconds}s") }
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Generate synchronized audio")
                        Switch(checked = seedanceAudio, onCheckedChange = { seedanceAudio = it })
                    }
                    Button(
                        onClick = {
                            viewModel.generateSeedanceVideo(seedancePrompt, seedanceDuration, seedanceRatio, seedanceAudio)
                        },
                        enabled = seedancePrompt.isNotBlank() && !state.isGeneratingSeedance,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (state.isGeneratingSeedance) "Generating…" else "Generate with Seedance")
                    }
                    if (state.isGeneratingSeedance) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    state.seedanceStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    state.seedanceError?.let {
                        Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(10.dp)) {
                            Text(it, modifier = Modifier.padding(10.dp), color = MaterialTheme.colorScheme.onErrorContainer)
                        }
                    }
                    state.lastSeedanceVideo?.let { file ->
                        Text("Saved: ${file.name}", style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(
                            onClick = { viewModel.deviceControl.shareFile(file, "video/mp4") },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Share generated MP4")
                        }
                    }
                    Text(
                        "Note: Seedance API usage may be charged by BytePlus. The API key is encrypted in Android app storage; for production multi-user use, move API calls behind a secure backend.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }
        }

        // Live ExoPlayer Preview
        item {
            HarshGlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(230.dp),
                accentBorder = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
            ) {
                if (state.selectedUris.isNotEmpty()) {
                    AndroidView(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(16.dp)),
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                player = exoPlayer
                                useController = true
                            }
                        }
                    )
                } else {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(16.dp)) {
                            Icon(Icons.Default.Movie, contentDescription = null, modifier = Modifier.size(44.dp), tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.height(8.dp))
                            Text("Pick 1 or more clips to trim, merge & export MP4", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }

        // Natural Language Hindi/Hinglish Video Command Bar
        item {
            HarshGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Natural Language AI Director", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.secondary)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = nlCommand,
                            onValueChange = { nlCommand = it },
                            placeholder = { Text("Is video ko 30 second ki cinematic reel bana do...") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("video_nl_input")
                        )
                        Button(
                            onClick = {
                                if (nlCommand.isNotBlank()) {
                                    viewModel.applyNaturalLanguageVideoCommand(nlCommand)
                                    nlCommand = ""
                                }
                            },
                            enabled = nlCommand.isNotBlank() && !state.isParsingCommand,
                            modifier = Modifier.testTag("video_nl_apply_button")
                        ) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(nlExamples) { sample ->
                            AssistChip(
                                onClick = { viewModel.applyNaturalLanguageVideoCommand(sample) },
                                label = { Text(sample, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }
            }
        }

        // Timeline Trim, Speed, Filters & Reels Aspect Ratio
        item {
            HarshGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val maxDur = (state.primaryDurationMs / 1000f).coerceAtLeast(10f)
                    val safeEnd = state.endSec.coerceIn(0f, maxDur).let { if (it <= state.startSec) maxDur else it }
                    val safeStart = state.startSec.coerceIn(0f, safeEnd)

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Timeline Trim", style = MaterialTheme.typography.titleSmall)
                        Text("${safeStart.toInt()}s → ${safeEnd.toInt()}s", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    }
                    RangeSlider(
                        value = safeStart..safeEnd,
                        onValueChange = { range ->
                            viewModel.updateVideoConfig { it.copy(startSec = range.start, endSec = range.endInclusive) }
                        },
                        valueRange = 0f..maxDur,
                        enabled = state.selectedUris.isNotEmpty()
                    )

                    Text("Speed / Slow Motion", style = MaterialTheme.typography.titleSmall)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(listOf(0.5f to "0.5× Slow-Mo", 1.0f to "1.0× Normal", 1.5f to "1.5× Fast", 2.0f to "2.0× Hyper")) { (spd, lbl) ->
                            FilterChip(
                                selected = state.speed == spd,
                                onClick = { viewModel.updateVideoConfig { it.copy(speed = spd) } },
                                label = { Text(lbl, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }

                    Text("Color Grade & Visual Effects", style = MaterialTheme.typography.titleSmall)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(listOf("NONE", "CINEMATIC", "VIVID", "WARM_GOLD", "NOIR")) { f ->
                            FilterChip(
                                selected = state.filterPreset == f,
                                onClick = { viewModel.updateVideoConfig { it.copy(filterPreset = f) } },
                                label = { Text(f, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }

                    Text("Reels / Shorts Format & Export Resolution", style = MaterialTheme.typography.titleSmall)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(listOf("ORIGINAL" to "Original", "REEL_9_16" to "9:16 Reel", "SQUARE_1_1" to "1:1 Square", "LANDSCAPE_16_9" to "16:9 YouTube")) { (key, lbl) ->
                            FilterChip(
                                selected = state.aspectPreset == key,
                                onClick = { viewModel.updateVideoConfig { it.copy(aspectPreset = key) } },
                                label = { Text(lbl, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(720 to "720p", 1080 to "1080p HD", 2160 to "4K UHD").forEach { (h, lbl) ->
                            FilterChip(
                                selected = state.targetHeight == h,
                                onClick = { viewModel.updateVideoConfig { it.copy(targetHeight = h) } },
                                label = { Text(lbl, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = state.subtitleText,
                        onValueChange = { txt -> viewModel.updateVideoConfig { it.copy(subtitleText = txt) } },
                        label = { Text("Burn-In Subtitle Overlay (Hindi / English)") },
                        placeholder = { Text("हर्ष AI स्टूडियो • Enter caption to burn onto video") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("AI Contrast Enhancement", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = state.enhanceContrast,
                            onCheckedChange = { on -> viewModel.updateVideoConfig { it.copy(enhanceContrast = on) } }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Mute Original Audio Track", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = state.muteAudio,
                            onCheckedChange = { on -> viewModel.updateVideoConfig { it.copy(muteAudio = on) } }
                        )
                    }
                }
            }
        }

        if (state.isExporting) {
            item {
                HarshGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Exporting MP4 via Media3 Transformer (${state.exportProgress}%)...", style = MaterialTheme.typography.titleSmall)
                        LinearProgressIndicator(
                            progress = { state.exportProgress / 100f },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        if (state.statusMessage != null) {
            item {
                Text(state.statusMessage!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
            }
        }
        if (state.errorMessage != null) {
            item {
                if (isFirebaseMissingMessage(state.errorMessage)) {
                    FirebaseSetupGuideCard(
                        onUseOfflineMode = { viewModel.switchToOfflineMode() },
                        onOpenSettings = { viewModel.navigateToSettings() },
                        compact = true
                    )
                } else {
                    Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(state.errorMessage!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.padding(10.dp))
                    }
                }
            }
        }

        // Export MP4 + Extract Audio + Share
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { viewModel.exportEditedVideo() },
                    enabled = state.selectedUris.isNotEmpty() && !state.isExporting,
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("video_export_button")
                ) {
                    Icon(Icons.Default.SaveAlt, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Export MP4")
                }
                OutlinedButton(
                    onClick = { viewModel.extractVideoAudio() },
                    enabled = state.selectedUris.isNotEmpty() && !state.isExporting,
                    modifier = Modifier
                        .height(50.dp)
                        .testTag("video_extract_audio_button")
                ) {
                    Icon(Icons.Default.Audiotrack, contentDescription = null)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Audio")
                }
                state.lastExportedVideo?.let { file ->
                    OutlinedButton(
                        onClick = { viewModel.deviceControl.shareFile(file, "video/mp4") },
                        modifier = Modifier.height(50.dp)
                    ) {
                        Icon(Icons.Default.Share, contentDescription = "Share exported video")
                    }
                }
            }
        }
    }
}
