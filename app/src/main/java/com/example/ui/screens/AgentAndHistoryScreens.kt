package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.agent.StepExecutionState
import com.example.data.remote.AgentTaskStatus
import com.example.ui.HarshAppViewModel
import com.example.ui.components.FirebaseSetupGuideCard
import com.example.ui.components.HarshGlassCard
import com.example.ui.components.isFirebaseMissingMessage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AutonomousAgentScreen(
    viewModel: HarshAppViewModel,
    onNavigateToStudio: (String) -> Unit,
    onOpenTaskHistory: () -> Unit
) {
    val agentState by viewModel.agentState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val firebaseStatus by viewModel.firebaseStatus.collectAsStateWithLifecycle()
    var commandInput by remember { mutableStateOf("") }

    LaunchedEffect(agentState.studioNavigationTarget) {
        val target = agentState.studioNavigationTarget
        if (target != null) {
            viewModel.agentEngine.clearNavigationTarget()
            onNavigateToStudio(target)
        }
    }

    val workflowTemplates = listOf(
        "Create a royal wedding invitation PDF for Vikram & Meera in Jaipur and save a memory about it",
        "Research top 3 Android 16 Jetpack Compose features and export a PDF summary",
        "Set a 10 minute timer, lower media volume, and generate a GST invoice for App Design 25000",
        "Create an Excel sheet for Monthly Home Budget (Rent 18000, Groceries 8000, Electricity 2400)"
    )

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Autonomous Agent",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Continuous Task Mode • Plan • Execute • Verify",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                OutlinedButton(
                    onClick = onOpenTaskHistory,
                    modifier = Modifier.testTag("open_task_history_button")
                ) {
                    Text("History")
                }
            }
        }

        if (viewModel.shouldShowFirebaseSetupGuide(settings, firebaseStatus) || isFirebaseMissingMessage(agentState.errorMessage)) {
            item {
                FirebaseSetupGuideCard(
                    packageName = firebaseStatus.packageName,
                    onUseOfflineMode = { viewModel.switchToOfflineMode() },
                    onOpenSettings = { viewModel.navigateToSettings() },
                    compact = true
                )
            }
        }

        // Command Input Card
        item {
            HarshGlassCard(
                modifier = Modifier.fillMaxWidth(),
                accentBorder = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = commandInput,
                        onValueChange = { commandInput = it },
                        label = { Text("Multi-step Hindi / Hinglish / English command") },
                        placeholder = { Text("e.g. Create wedding invite PDF, save memory & share...") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("agent_command_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                if (commandInput.isNotBlank()) {
                                    viewModel.runAutonomousCommand(commandInput)
                                    commandInput = ""
                                }
                            },
                            enabled = commandInput.isNotBlank(),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("agent_execute_button")
                        ) {
                            Icon(Icons.Default.SmartToy, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (agentState.status == AgentTaskStatus.RUNNING) "Add to Queue" else "Execute Plan")
                        }

                        if (agentState.status == AgentTaskStatus.RUNNING || agentState.status == AgentTaskStatus.PAUSED) {
                            OutlinedButton(
                                onClick = {
                                    if (agentState.isPaused) viewModel.agentEngine.resumeExecution()
                                    else viewModel.agentEngine.pauseExecution()
                                },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("agent_pause_resume_button")
                            ) {
                                Icon(
                                    if (agentState.isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                    contentDescription = "Pause or resume"
                                )
                            }
                            Button(
                                onClick = { viewModel.emergencyStopAll() },
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("agent_stop_button")
                            ) {
                                Icon(Icons.Default.Stop, contentDescription = "Emergency stop")
                            }
                        }
                    }
                }
            }
        }

        // Queued Continuous Tasks
        if (agentState.queue.isNotEmpty()) {
            item {
                HarshGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("TASK QUEUE (${agentState.queue.size})", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
                        Spacer(modifier = Modifier.height(6.dp))
                        agentState.queue.forEachIndexed { idx, q ->
                            Text("${idx + 1}. $q", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }

        // Live Execution Plan & Step Progress
        if (agentState.activeTaskId != null) {
            item {
                HarshGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "STATUS: ${agentState.status.label.uppercase()}",
                                style = MaterialTheme.typography.labelMedium,
                                color = when (agentState.status) {
                                    AgentTaskStatus.COMPLETED -> MaterialTheme.colorScheme.tertiary
                                    AgentTaskStatus.FAILED, AgentTaskStatus.CANCELLED -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.primary
                                }
                            )
                            if (agentState.steps.isNotEmpty()) {
                                val done = agentState.steps.count { it.state == StepExecutionState.COMPLETED }
                                Text("$done / ${agentState.steps.size} steps", style = MaterialTheme.typography.labelSmall)
                            }
                        }

                        if (agentState.intentSummary.isNotBlank()) {
                            Text(agentState.intentSummary, style = MaterialTheme.typography.titleSmall)
                        }
                        if (agentState.plannerSource.isNotBlank()) {
                            Text(
                                text = "Planner: ${agentState.plannerSource}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        if (agentState.steps.isNotEmpty()) {
                            val progress = agentState.steps.count {
                                it.state == StepExecutionState.COMPLETED || it.state == StepExecutionState.SKIPPED
                            }.toFloat() / agentState.steps.size.coerceAtLeast(1)
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        if (agentState.missingInputPrompt.isNotBlank()) {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Missing input needed: ${agentState.missingInputPrompt}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }

                        if (agentState.errorMessage != null && !isFirebaseMissingMessage(agentState.errorMessage)) {
                            Text(
                                text = agentState.errorMessage!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }

                        agentState.steps.forEach { step ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        when (step.state) {
                                            StepExecutionState.RUNNING -> CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                            StepExecutionState.COMPLETED -> Icon(Icons.Default.CheckCircle, null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(18.dp))
                                            StepExecutionState.FAILED -> Icon(Icons.Default.Error, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                                            StepExecutionState.AWAITING_CONFIRMATION -> Icon(Icons.Default.Security, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(18.dp))
                                            else -> Icon(Icons.Default.Schedule, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(step.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                        Text(step.tool, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                    }
                                    if (step.output.isNotBlank()) {
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = step.output,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }

                        val artifact = agentState.lastArtifactFile
                        val mime = agentState.lastArtifactMime
                        if (artifact != null && mime != null && artifact.exists()) {
                            Button(
                                onClick = { viewModel.deviceControl.shareFile(artifact, mime) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("agent_share_artifact_button")
                            ) {
                                Icon(Icons.Default.Share, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Share Generated Output (${artifact.name})")
                            }
                        }
                    }
                }
            }
        }

        // Quick Multi-Step Templates
        item {
            Text("Continuous Multi-Step Workflows", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        items(workflowTemplates) { template ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { viewModel.runAutonomousCommand(template) }
            ) {
                Text(
                    text = template,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }
    }

    // Confirmation Gate Dialog for Sensitive Actions (Calls, SMS, Deletions)
    agentState.pendingConfirmation?.let { req ->
        AlertDialog(
            onDismissRequest = { viewModel.agentEngine.respondToConfirmation(false) },
            icon = { Icon(Icons.Default.Security, contentDescription = null, tint = MaterialTheme.colorScheme.secondary) },
            title = { Text("Confirm Sensitive Action") },
            text = {
                Text(
                    "Harsh AI requires your explicit approval before executing:\n\nTool: ${req.tool}\n${req.description}"
                )
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.agentEngine.respondToConfirmation(true) },
                    modifier = Modifier.testTag("agent_confirm_approve_button")
                ) {
                    Text("Approve & Execute")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { viewModel.agentEngine.respondToConfirmation(false) },
                    modifier = Modifier.testTag("agent_confirm_deny_button")
                ) {
                    Text("Deny")
                }
            }
        )
    }
}

@Composable
fun TaskHistoryScreen(
    viewModel: HarshAppViewModel,
    onRerunInAgent: (String) -> Unit
) {
    val tasks by viewModel.taskHistory.collectAsStateWithLifecycle()
    val dateFmt = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Task Execution History", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(
                "Cloud-synced & offline-cached record of every autonomous workflow.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (tasks.isEmpty()) {
            item {
                HarshGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "No tasks executed yet. Run any command in the Autonomous Agent to see detailed step logs here.",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(18.dp)
                    )
                }
            }
        } else {
            items(tasks, key = { it.id }) { task ->
                HarshGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = task.status,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (task.status == "COMPLETED") MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.secondary
                            )
                            Text(
                                text = dateFmt.format(Date(task.updatedAt)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(task.command, style = MaterialTheme.typography.titleSmall)
                        if (task.outputSummary.isNotBlank()) {
                            Text(
                                text = task.outputSummary.take(260),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(onClick = { onRerunInAgent(task.command) }) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Re-run")
                            }
                            IconButton(onClick = { viewModel.deleteTaskHistoryItem(task.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete task", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }
}
