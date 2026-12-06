package com.example.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.remote.AgentTaskStatus
import com.example.device.ContactEntry
import com.example.device.HarshAccessibilityService
import com.example.device.HarshNotificationListenerService
import com.example.device.InstalledAppInfo
import com.example.ui.HarshAppViewModel
import com.example.ui.components.HarshGlassCard
import com.example.voice.VoiceAssistantForegroundService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class PendingSensitiveOp { CALL, SMS }

@Composable
fun DeviceControlScreen(viewModel: HarshAppViewModel) {
    val scope = rememberCoroutineScope()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val deviceLogs by viewModel.deviceLogs.collectAsStateWithLifecycle()
    val agentState by viewModel.agentState.collectAsStateWithLifecycle()

    val accessibilityConnected by HarshAccessibilityService.isConnected.collectAsStateWithLifecycle()
    val screenSummary by HarshAccessibilityService.screenSummary.collectAsStateWithLifecycle()
    val notifConnected by HarshNotificationListenerService.isConnected.collectAsStateWithLifecycle()
    val capturedNotifs by HarshNotificationListenerService.notifications.collectAsStateWithLifecycle()
    val voiceSvcRunning by VoiceAssistantForegroundService.isRunning.collectAsStateWithLifecycle()

    var installedApps by remember { mutableStateOf<List<InstalledAppInfo>>(emptyList()) }
    var appSearch by remember { mutableStateOf("") }
    var contactQuery by remember { mutableStateOf("") }
    var contacts by remember { mutableStateOf<List<ContactEntry>>(emptyList()) }
    var volumePct by remember { mutableFloatStateOf(viewModel.deviceControl.getMediaVolumePercent().toFloat()) }
    var actionFeedback by remember { mutableStateOf<String?>(null) }

    // Confirmation-gated Call / SMS state
    var pendingOp by remember { mutableStateOf<PendingSensitiveOp?>(null) }
    var pendingTarget by remember { mutableStateOf("") }
    var pendingSmsBody by remember { mutableStateOf("") }

    val singlePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshPermissions()
    }

    LaunchedEffect(Unit) {
        viewModel.refreshPermissions()
        installedApps = withContext(Dispatchers.IO) {
            viewModel.deviceControl.getInstalledLauncherApps()
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshPermissions()
    }

    val grantedCount = permissions.count { it.granted }
    val missingCount = permissions.size - grantedCount
    val filteredApps = remember(installedApps, appSearch) {
        val q = appSearch.trim().lowercase()
        if (q.isBlank()) installedApps.take(16)
        else installedApps.filter { it.label.lowercase().contains(q) }.take(20)
    }
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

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
                    Text(
                        "Device Control Center",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Owner-authorized Android hardware, services & permissions",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(
                    onClick = { viewModel.refreshPermissions() },
                    modifier = Modifier.testTag("device_refresh_permissions_button")
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh permissions")
                }
            }
        }

        // Emergency Stop Banner
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "EMERGENCY STOP",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Text(
                            "Immediately halts agent queues, voice listener & TTS.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            viewModel.emergencyStopAll()
                            actionFeedback = "Emergency Stop executed: all tasks & services halted."
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        modifier = Modifier.testTag("device_emergency_stop_button")
                    ) {
                        Icon(Icons.Default.StopCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("STOP")
                    }
                }
            }
        }

        if (actionFeedback != null) {
            item {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = actionFeedback!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }

        // Status Telemetry Summary
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StatusMetricChip("Granted", "$grantedCount/${permissions.size}", MaterialTheme.colorScheme.tertiary, Modifier.weight(1f))
                StatusMetricChip("Missing", "$missingCount", MaterialTheme.colorScheme.secondary, Modifier.weight(1f))
                val runningCount = if (agentState.status == AgentTaskStatus.RUNNING || agentState.status == AgentTaskStatus.PLANNING) 1 else 0
                StatusMetricChip(
                    "Active Tasks",
                    "${runningCount + agentState.queue.size}",
                    MaterialTheme.colorScheme.primary,
                    Modifier.weight(1f)
                )
            }
        }

        // Permissions Audit
        item {
            HarshGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Permissions & Special Services", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    }

                    permissions.forEach { item ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = if (item.granted) Icons.Default.CheckCircle else Icons.Default.Warning,
                                        contentDescription = null,
                                        tint = if (item.granted) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(item.title, style = MaterialTheme.typography.titleSmall)
                                }
                                Text(
                                    item.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (!item.granted) {
                                OutlinedButton(
                                    onClick = {
                                        if (item.isSpecialSetting) {
                                            actionFeedback = when (item.permission) {
                                                "ACCESSIBILITY_SERVICE" -> viewModel.deviceControl.openAccessibilitySettings().message
                                                "NOTIFICATION_LISTENER" -> viewModel.deviceControl.openNotificationListenerSettings().message
                                                else -> viewModel.deviceControl.openAppDetailsSettings().message
                                            }
                                        } else {
                                            singlePermissionLauncher.launch(item.permission)
                                        }
                                    },
                                    modifier = Modifier.padding(start = 8.dp)
                                ) {
                                    Text(if (item.isSpecialSetting) "Enable" else "Grant")
                                }
                            } else {
                                Text(
                                    "ACTIVE",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.tertiary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }

        // Active Services & Owner Accessibility Controls
        item {
            HarshGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.AccessibilityNew, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Active Services & Screen Context", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    }
                    Text(
                        "Accessibility: ${if (accessibilityConnected) "Connected" else "Off"} • Notifications: ${if (notifConnected) "Connected" else "Off"} • Voice Bar: ${if (voiceSvcRunning) "Running" else "Idle"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = screenSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val globalActions = listOf("HOME", "BACK", "RECENTS", "NOTIFICATIONS", "SCREENSHOT")
                        items(globalActions) { act ->
                            AssistChip(
                                onClick = {
                                    val ok = HarshAccessibilityService.performOwnerGlobalAction(act)
                                    actionFeedback = if (ok) "Performed $act" else "Enable Harsh AI Accessibility Service first."
                                },
                                label = { Text(act) }
                            )
                        }
                    }
                    if (capturedNotifs.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.secondary)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Recent Notifications (${capturedNotifs.size})", style = MaterialTheme.typography.labelLarge)
                        }
                        capturedNotifs.take(3).forEach { n ->
                            Text(
                                "• ${n.title}: ${n.text}",
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // Volume, Media, Connectivity & Quick System Actions
        item {
            HarshGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Media Volume (${volumePct.toInt()}%)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    }
                    Slider(
                        value = volumePct,
                        onValueChange = { volumePct = it },
                        onValueChangeFinished = {
                            scope.launch {
                                viewModel.deviceControl.setMediaVolumePercent(volumePct.toInt())
                                actionFeedback = "Media volume set to ${volumePct.toInt()}%."
                            }
                        },
                        valueRange = 0f..100f
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { scope.launch { actionFeedback = viewModel.deviceControl.controlMediaPlayback("PREVIOUS").message } }) {
                            Icon(Icons.Default.SkipPrevious, contentDescription = "Previous track")
                        }
                        Button(onClick = { scope.launch { actionFeedback = viewModel.deviceControl.controlMediaPlayback("PLAY_PAUSE").message } }) {
                            Icon(Icons.Default.PlayArrow, contentDescription = "Play or pause")
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Play/Pause")
                        }
                        OutlinedButton(onClick = { scope.launch { actionFeedback = viewModel.deviceControl.controlMediaPlayback("NEXT").message } }) {
                            Icon(Icons.Default.SkipNext, contentDescription = "Next track")
                        }
                    }

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            AssistChip(
                                onClick = { viewModel.deviceControl.openWifiControlPanel() },
                                label = { Text("Wi-Fi Panel") },
                                leadingIcon = { Icon(Icons.Default.Wifi, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            )
                        }
                        item {
                            AssistChip(
                                onClick = { viewModel.deviceControl.openBluetoothSettings() },
                                label = { Text("Bluetooth") },
                                leadingIcon = { Icon(Icons.Default.Bluetooth, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            )
                        }
                        item {
                            AssistChip(
                                onClick = {
                                    scope.launch {
                                        actionFeedback = viewModel.deviceControl.setAlarm(7, 0, "Harsh AI Alarm").message
                                    }
                                },
                                label = { Text("7:00 AM Alarm") },
                                leadingIcon = { Icon(Icons.Default.Alarm, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            )
                        }
                        item {
                            AssistChip(
                                onClick = {
                                    scope.launch {
                                        actionFeedback = viewModel.deviceControl.setTimer(300, "5 Min Focus Timer").message
                                    }
                                },
                                label = { Text("5m Timer") },
                                leadingIcon = { Icon(Icons.Default.Timer, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            )
                        }
                        item {
                            AssistChip(
                                onClick = {
                                    scope.launch {
                                        actionFeedback = viewModel.deviceControl.createCalendarReminder(
                                            "Harsh AI Reminder",
                                            "Scheduled from Device Control",
                                            System.currentTimeMillis() + 3600_000L
                                        ).message
                                    }
                                },
                                label = { Text("Reminder") },
                                leadingIcon = { Icon(Icons.Default.Event, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            )
                        }
                    }
                }
            }
        }

        // Confirmation-Gated Contacts, Call & SMS
        item {
            HarshGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Contacts, Calls & SMS (Confirmation-Gated)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = contactQuery,
                            onValueChange = { contactQuery = it },
                            placeholder = { Text("Contact name or phone number...") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    contacts = withContext(Dispatchers.IO) {
                                        viewModel.deviceControl.searchContacts(contactQuery)
                                    }
                                    if (contacts.isEmpty()) {
                                        actionFeedback = "No matching contacts found (ensure Contacts permission is granted)."
                                    }
                                }
                            }
                        ) {
                            Text("Search")
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                if (contactQuery.isNotBlank()) {
                                    pendingTarget = contactQuery.trim()
                                    pendingOp = PendingSensitiveOp.CALL
                                }
                            },
                            enabled = contactQuery.isNotBlank(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Call, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Call")
                        }
                        OutlinedButton(
                            onClick = {
                                if (contactQuery.isNotBlank()) {
                                    pendingTarget = contactQuery.trim()
                                    pendingSmsBody = ""
                                    pendingOp = PendingSensitiveOp.SMS
                                }
                            },
                            enabled = contactQuery.isNotBlank(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Sms, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("SMS")
                        }
                    }
                    contacts.take(5).forEach { c ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { contactQuery = c.phoneNumber }
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(c.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(c.phoneNumber, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }

        // Installed Applications Launcher
        item {
            HarshGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Apps, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Installed Apps (${installedApps.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedTextField(
                        value = appSearch,
                        onValueChange = { appSearch = it },
                        placeholder = { Text("Filter installed apps...") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(filteredApps, key = { it.packageName }) { app ->
                            AssistChip(
                                onClick = {
                                    scope.launch {
                                        actionFeedback = viewModel.deviceControl.openInstalledApp(app.label).message
                                    }
                                },
                                label = { Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            )
                        }
                    }
                }
            }
        }

        // Live Execution Logs
        item {
            Text("Device Execution Logs", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        if (deviceLogs.isEmpty()) {
            item {
                Text(
                    "No device actions logged yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(deviceLogs.take(25), key = { it.id }) { log ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "${log.action} • ${log.status}",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (log.status == "SUCCESS") MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.secondary
                            )
                            Text(log.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(
                            timeFmt.format(Date(log.timestamp)),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    // Explicit confirmation dialog for Call / SMS
    if (pendingOp != null) {
        AlertDialog(
            onDismissRequest = { pendingOp = null },
            icon = { Icon(Icons.Default.Security, contentDescription = null, tint = MaterialTheme.colorScheme.secondary) },
            title = {
                Text(if (pendingOp == PendingSensitiveOp.CALL) "Confirm Phone Call" else "Confirm SMS Message")
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Recipient: $pendingTarget")
                    if (pendingOp == PendingSensitiveOp.SMS) {
                        OutlinedTextField(
                            value = pendingSmsBody,
                            onValueChange = { pendingSmsBody = it },
                            label = { Text("SMS Message") },
                            minLines = 2,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val op = pendingOp
                        val target = pendingTarget
                        val body = pendingSmsBody
                        pendingOp = null
                        scope.launch {
                            actionFeedback = if (op == PendingSensitiveOp.CALL) {
                                viewModel.deviceControl.placeCall(target).message
                            } else {
                                viewModel.deviceControl.sendOrComposeSms(target, body, directSendApproved = true).message
                            }
                        }
                    }
                ) {
                    Text("Approve")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingOp = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun StatusMetricChip(
    label: String,
    value: String,
    accent: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, style = MaterialTheme.typography.titleLarge, color = accent, fontWeight = FontWeight.Bold)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
