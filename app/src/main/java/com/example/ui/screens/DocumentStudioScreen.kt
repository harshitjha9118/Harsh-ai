package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.studio.DocumentFormatType
import com.example.ui.HarshAppViewModel
import com.example.ui.components.FirebaseSetupGuideCard
import com.example.ui.components.HarshGlassCard
import com.example.ui.components.isFirebaseMissingMessage
import java.io.File

@Composable
fun DocumentStudioScreen(viewModel: HarshAppViewModel) {
    val state by viewModel.docState.collectAsStateWithLifecycle()
    val artifacts by viewModel.studioArtifacts.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Document & Creative Studio", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(
                "Real PDF • Wedding Cards • GST Invoices • Word • Excel • PowerPoint • Posters • Logos • Thumbnails",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }

        // Format Selector
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(DocumentFormatType.entries) { fmt ->
                    FilterChip(
                        selected = state.selectedFormat == fmt,
                        onClick = { viewModel.updateDocState { it.copy(selectedFormat = fmt) } },
                        label = { Text(fmt.label, style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }
        }

        // Editor Card
        item {
            HarshGlassCard(
                modifier = Modifier.fillMaxWidth(),
                accentBorder = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = state.title,
                        onValueChange = { v -> viewModel.updateDocState { it.copy(title = v) } },
                        label = { Text("Title / Brand / Couple Name") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("doc_title_input")
                    )

                    OutlinedTextField(
                        value = state.subtitle,
                        onValueChange = { v -> viewModel.updateDocState { it.copy(subtitle = v) } },
                        label = { Text("Subtitle / Date / Client / Tagline") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = state.bodyContent,
                        onValueChange = { v -> viewModel.updateDocState { it.copy(bodyContent = v) } },
                        label = {
                            Text(
                                when (state.selectedFormat) {
                                    DocumentFormatType.INVOICE -> "Items (format: Item Name: Amount)"
                                    DocumentFormatType.EXCEL_XLSX -> "CSV Table Rows (comma separated)"
                                    else -> "Content / Script / Invitation Copy"
                                }
                            )
                        },
                        minLines = 5,
                        maxLines = 10,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("doc_body_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { viewModel.draftDocumentWithAi("${state.selectedFormat.label}: ${state.title} — ${state.subtitle}") },
                            enabled = !state.isDraftingAi,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("doc_ai_draft_button")
                        ) {
                            if (state.isDraftingAi) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("AI Draft")
                            }
                        }

                        Button(
                            onClick = { viewModel.exportDocument() },
                            enabled = !state.isExporting && state.title.isNotBlank(),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("doc_export_button")
                        ) {
                            Icon(Icons.Default.SaveAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Create .${state.selectedFormat.extension}")
                        }
                    }
                }
            }
        }

        if (state.statusMessage != null) {
            item {
                HarshGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    accentBorder = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f)
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Ready to Share", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                            Text(state.statusMessage!!, style = MaterialTheme.typography.bodySmall)
                        }
                        state.lastCreated?.let { created ->
                            Button(
                                onClick = { viewModel.deviceControl.shareFile(created.file, created.format.mimeType) },
                                modifier = Modifier.testTag("doc_share_latest_button")
                            ) {
                                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Share")
                            }
                        }
                    }
                }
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

        // Exported Files Library
        item {
            Text("Saved Creations (${artifacts.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        items(artifacts.take(15), key = { it.id }) { item ->
            HarshGlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Description, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(item.title, style = MaterialTheme.typography.titleSmall)
                        Text("${item.studioType} • ${item.mimeType}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { viewModel.deviceControl.shareFile(File(item.filePath), item.mimeType) }) {
                        Icon(Icons.Default.Share, contentDescription = "Share creation")
                    }
                }
            }
        }
    }
}
