package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.studio.CropAspectPreset
import com.example.studio.PhotoFilterPreset
import com.example.ui.HarshAppViewModel
import com.example.ui.components.CameraXCaptureDialog
import com.example.ui.components.FirebaseSetupGuideCard
import com.example.ui.components.HarshGlassCard
import com.example.ui.components.isFirebaseMissingMessage

@Composable
fun PhotoStudioScreen(viewModel: HarshAppViewModel) {
    val context = LocalContext.current
    val state by viewModel.photoState.collectAsStateWithLifecycle()

    var customAiPrompt by remember { mutableStateOf("") }
    var showCamera by remember { mutableStateOf(false) }

    androidx.compose.runtime.LaunchedEffect(state.pendingAiPrompt) {
        if (state.pendingAiPrompt.isNotBlank()) {
            customAiPrompt = state.pendingAiPrompt
            viewModel.clearPendingStudioInputs()
        }
    }

    val singlePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri -> uri?.let { viewModel.loadPhotoIntoStudio(it) } }

    val batchPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(10)
    ) { uris -> if (uris.isNotEmpty()) viewModel.runBatchPhotoEdit(uris) }

    val camPerm = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) showCamera = true }

    val aiQuickActions = listOf(
        "Remove BG" to "Remove the background completely and replace with a clean solid pure white professional studio backdrop.",
        "Luxury Studio BG" to "Replace only the background with a soft blurred warm luxury photography studio backdrop with subtle depth of field.",
        "Mountain Sunset BG" to "Replace only the background with a scenic Himalayan golden-hour mountain sunset, matching natural lighting on the subject.",
        "Formal Suit Outfit" to "Change only the person's clothing to a tailored charcoal navy formal blazer and crisp shirt, keeping head, hair, and face 100% untouched.",
        "Modern Hairstyle" to "Update only the hairstyle to a neat modern salon-styled haircut while keeping face, eyes, nose, lips, skin tone, and proportions 100% identical.",
        "Portrait Enhance" to "Enhance overall photo clarity, studio lighting balance, and color fidelity without altering any facial features or natural skin texture.",
        "Remove Clutter" to "Remove distracting background clutter and stray objects cleanly while preserving the main subject untouched."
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
                    Text("AI Photo Studio", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.VerifiedUser, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            "Strict Face Identity Preservation Active",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                }
                Row {
                    IconButton(
                        onClick = { viewModel.undoPhotoEdit() },
                        enabled = state.undoStack.isNotEmpty(),
                        modifier = Modifier.testTag("photo_undo_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo")
                    }
                    IconButton(
                        onClick = { viewModel.redoPhotoEdit() },
                        enabled = state.redoStack.isNotEmpty(),
                        modifier = Modifier.testTag("photo_redo_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Redo")
                    }
                }
            }
        }

        // Photo Picker / CameraX / Batch Bar
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        singlePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("photo_pick_button")
                ) {
                    Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Pick Photo")
                }
                OutlinedButton(
                    onClick = {
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                            showCamera = true
                        } else {
                            camPerm.launch(Manifest.permission.CAMERA)
                        }
                    },
                    modifier = Modifier.testTag("photo_camera_button")
                ) {
                    Icon(Icons.Default.CameraAlt, contentDescription = "Capture photo", modifier = Modifier.size(18.dp))
                }
                OutlinedButton(
                    onClick = {
                        batchPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    modifier = Modifier.testTag("photo_batch_button")
                ) {
                    Icon(Icons.Default.Collections, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Batch")
                }
            }
        }

        // Canvas Preview with Before/After Toggle & Shimmer Loading
        item {
            val shownBitmap = if (state.showBeforeComparison) state.originalBitmap else state.currentBitmap
            HarshGlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(280.dp),
                accentBorder = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
            ) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (shownBitmap != null) {
                        Image(
                            bitmap = shownBitmap.asImageBitmap(),
                            contentDescription = "Photo Studio Preview",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(8.dp)
                                .clip(RoundedCornerShape(12.dp))
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.background.copy(alpha = 0.78f),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(12.dp)
                        ) {
                            Text(
                                text = if (state.showBeforeComparison) "BEFORE (ORIGINAL)" else "AFTER (${shownBitmap.width}×${shownBitmap.height})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                        if (state.originalBitmap != null) {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(50),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(12.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 4.dp)
                                ) {
                                    IconButton(
                                        onClick = { viewModel.toggleBeforeAfterPhoto() },
                                        modifier = Modifier
                                            .size(38.dp)
                                            .testTag("photo_compare_button")
                                    ) {
                                        Icon(Icons.Default.Compare, contentDescription = "Toggle before/after", tint = MaterialTheme.colorScheme.onSecondaryContainer)
                                    }
                                }
                            }
                        }
                    } else {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(20.dp)) {
                            Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(44.dp), tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.height(8.dp))
                            Text("Pick a photo or capture via CameraX to start editing", style = MaterialTheme.typography.bodyMedium)
                            Text("Or enter a prompt below to generate a brand-new AI image", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }

                    if (state.isProcessingAi || state.isProcessingLocal) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.background.copy(alpha = 0.75f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator()
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = if (state.isProcessingAi) "Synthesizing AI Edit (20-60s)..." else "Processing Bitmap...",
                                    style = MaterialTheme.typography.titleSmall
                                )
                            }
                        }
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

        // Gemini Nano Banana 2.1 AI Tools
        item {
            HarshGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Gemini AI Editing (Face Identity Locked)", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(aiQuickActions) { (label, prompt) ->
                            AssistChip(
                                onClick = { viewModel.runAiPhotoEdit(prompt) },
                                enabled = !state.isProcessingAi && state.currentBitmap != null,
                                label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                                leadingIcon = { Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = customAiPrompt,
                            onValueChange = { customAiPrompt = it },
                            placeholder = { Text("Add/remove object, change background or outfit...") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("photo_ai_prompt_input")
                        )
                        Button(
                            onClick = {
                                if (customAiPrompt.isNotBlank()) {
                                    viewModel.runAiPhotoEdit(customAiPrompt)
                                    customAiPrompt = ""
                                }
                            },
                            enabled = customAiPrompt.isNotBlank() && !state.isProcessingAi,
                            modifier = Modifier.testTag("photo_ai_apply_button")
                        ) {
                            Text("Apply")
                        }
                    }
                }
            }
        }

        // Offline Pro Filters & Manual Sliders
        item {
            HarshGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Filters & Color Grading (Works Offline)", style = MaterialTheme.typography.titleSmall)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(PhotoFilterPreset.entries) { preset ->
                            FilterChip(
                                selected = state.selectedFilter == preset,
                                onClick = { viewModel.applyPhotoFilterAndSliders(filter = preset) },
                                enabled = state.originalBitmap != null,
                                label = { Text(preset.label, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                    Text("Brightness (${state.brightness.toInt()})", style = MaterialTheme.typography.labelSmall)
                    Slider(
                        value = state.brightness,
                        onValueChange = { viewModel.applyPhotoFilterAndSliders(brightness = it) },
                        valueRange = -80f..80f,
                        enabled = state.originalBitmap != null
                    )
                    Text("Contrast (${"%.2f".format(state.contrast)}x)", style = MaterialTheme.typography.labelSmall)
                    Slider(
                        value = state.contrast,
                        onValueChange = { viewModel.applyPhotoFilterAndSliders(contrast = it) },
                        valueRange = 0.5f..1.8f,
                        enabled = state.originalBitmap != null
                    )
                    Text("Saturation (${"%.2f".format(state.saturation)}x)", style = MaterialTheme.typography.labelSmall)
                    Slider(
                        value = state.saturation,
                        onValueChange = { viewModel.applyPhotoFilterAndSliders(saturation = it) },
                        valueRange = 0f..2.0f,
                        enabled = state.originalBitmap != null
                    )
                }
            }
        }

        // Crop, HD/4K Upscale & Passport Photo Suite
        item {
            HarshGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Crop, Passport & HD/4K Upscale", style = MaterialTheme.typography.titleSmall)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(CropAspectPreset.entries.filter { it != CropAspectPreset.FREE }) { preset ->
                            AssistChip(
                                onClick = { viewModel.cropPhoto(preset) },
                                enabled = state.currentBitmap != null,
                                label = { Text(preset.label, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { viewModel.createPassportPhoto(sheet8Copy = true) },
                            enabled = state.currentBitmap != null,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Badge, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("8× Passport", style = MaterialTheme.typography.labelSmall)
                        }
                        OutlinedButton(
                            onClick = { viewModel.upscalePhoto(2160) },
                            enabled = state.currentBitmap != null,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("HD 2K", style = MaterialTheme.typography.labelSmall)
                        }
                        OutlinedButton(
                            onClick = { viewModel.upscalePhoto(3840) },
                            enabled = state.currentBitmap != null,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("4K Upscale", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }

        // Export to Gallery & Share
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { viewModel.exportCurrentPhoto() },
                    enabled = state.currentBitmap != null && !state.isProcessingLocal,
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("photo_export_button")
                ) {
                    Icon(Icons.Default.SaveAlt, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Export to Gallery")
                }
                if (state.lastExportedFile != null) {
                    OutlinedButton(
                        onClick = { viewModel.deviceControl.shareFile(state.lastExportedFile!!, "image/jpeg") },
                        modifier = Modifier.height(50.dp)
                    ) {
                        Icon(Icons.Default.Share, contentDescription = "Share photo")
                    }
                }
            }
        }
    }

    if (showCamera) {
        CameraXCaptureDialog(
            onImageCaptured = { bmp -> viewModel.loadCapturedBitmapIntoStudio(bmp) },
            onDismiss = { showCamera = false }
        )
    }
}
