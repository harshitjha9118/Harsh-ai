package com.example

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.core.authStateFlow
import com.example.core.configureAppCheck
import com.example.ui.HarshAppViewModel
import com.example.ui.screens.AutonomousAgentScreen
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.DeviceControlScreen
import com.example.ui.screens.DocumentStudioScreen
import com.example.ui.screens.PersonalMemoryScreen
import com.example.ui.screens.PhotoStudioScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TaskHistoryScreen
import com.example.ui.screens.VideoStudioScreen
import com.example.ui.screens.VoiceScreen
import com.example.ui.theme.HarshAiTheme
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.auth
import kotlinx.coroutines.flow.flowOf

// Navigation Compose route IDs for all 10 Harsh AI screens
object HarshRoutes {
    const val CHAT = "chat_screen"
    const val VOICE = "voice_screen"
    const val AGENT = "autonomous_agent_screen"
    const val PHOTO_STUDIO = "photo_studio_screen"
    const val VIDEO_STUDIO = "video_studio_screen"
    const val DOCUMENT_STUDIO = "document_studio_screen"
    const val DEVICE_CONTROL = "device_control_screen"
    const val PERSONAL_MEMORY = "personal_memory_screen"
    const val TASK_HISTORY = "task_history_screen"
    const val SETTINGS = "settings_screen"
}

private data class PrimaryNavTab(
    val label: String,
    val icon: ImageVector,
    val route: String,
    val testTag: String,
    val matchedRoutes: Set<String>
)

class MainActivity : ComponentActivity() {

    private var sharedTextState = mutableStateOf<String?>(null)
    private var sharedImageUriState = mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Configure App Check safely before any Firebase call (gracefully no-ops if google-services.json is absent)
        configureAppCheck(this, intent)
        extractShareIntent(intent)

        val isFirebaseReady = runCatching { FirebaseApp.getApps(applicationContext).isNotEmpty() }
            .getOrDefault(false)

        setContent {
            val authFlow = remember(isFirebaseReady) {
                if (isFirebaseReady) {
                    runCatching { Firebase.auth.authStateFlow() }.getOrElse { flowOf(null) }
                } else {
                    flowOf(null)
                }
            }
            val initialUser = remember(isFirebaseReady) {
                if (isFirebaseReady) runCatching { Firebase.auth.currentUser }.getOrNull() else null
            }
            val currentUser by authFlow.collectAsStateWithLifecycle(initialValue = initialUser)

            // Direct app launch with zero login wall — optional Google Sign-In for cloud sync lives in Settings
            val activeSessionKey = currentUser?.uid ?: "local_owner"
            key(activeSessionKey) {
                HarshAiAppShell(
                    userId = activeSessionKey,
                    sharedText = sharedTextState.value,
                    sharedImageUri = sharedImageUriState.value,
                    onConsumeShare = {
                        sharedTextState.value = null
                        sharedImageUriState.value = null
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        extractShareIntent(intent)
    }

    private fun extractShareIntent(intent: Intent?) {
        try {
            if (intent?.action != Intent.ACTION_SEND) return
            val type = intent.type ?: return
            if (type.startsWith("text/")) {
                sharedTextState.value = intent.getStringExtra(Intent.EXTRA_TEXT)
            } else if (type.startsWith("image/")) {
                sharedImageUriState.value = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
            }
        } catch (_: Exception) {
        }
    }
}

@Composable
private fun HarshAiAppShell(
    userId: String,
    sharedText: String?,
    sharedImageUri: Uri?,
    onConsumeShare: () -> Unit
) {
    val context = LocalContext.current
    val viewModel: HarshAppViewModel = viewModel(
        key = userId,
        factory = HarshAppViewModel.provideFactory(context.applicationContext, userId)
    )
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val pendingNavRoute by viewModel.pendingNavigationRoute.collectAsStateWithLifecycle()
    val topAgentState by viewModel.agentState.collectAsStateWithLifecycle()
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    LaunchedEffect(sharedText, sharedImageUri) {
        if (!sharedText.isNullOrBlank()) {
            viewModel.sendChatMessage(sharedText)
            onConsumeShare()
        } else if (sharedImageUri != null) {
            viewModel.loadPhotoIntoStudio(sharedImageUri)
            navController.navigate(HarshRoutes.PHOTO_STUDIO) { launchSingleTop = true }
            onConsumeShare()
        }
    }

    LaunchedEffect(pendingNavRoute) {
        val route = pendingNavRoute
        if (route != null) {
            viewModel.consumePendingNavigation()
            navController.navigate(route) { launchSingleTop = true }
        }
    }

    LaunchedEffect(topAgentState.studioNavigationTarget) {
        val target = topAgentState.studioNavigationTarget
        if (target != null) {
            viewModel.agentEngine.clearNavigationTarget()
            val mappedRoute = when (target.uppercase()) {
                "PHOTO", "PHOTO_STUDIO" -> HarshRoutes.PHOTO_STUDIO
                "VIDEO", "VIDEO_STUDIO" -> HarshRoutes.VIDEO_STUDIO
                "DOCUMENT", "DOCUMENT_STUDIO" -> HarshRoutes.DOCUMENT_STUDIO
                else -> null
            }
            if (mappedRoute != null) {
                navController.navigate(mappedRoute) { launchSingleTop = true }
            }
        }
    }

    val studiosRoutes = remember {
        setOf(HarshRoutes.PHOTO_STUDIO, HarshRoutes.VIDEO_STUDIO, HarshRoutes.DOCUMENT_STUDIO)
    }
    val hubRoutes = remember {
        setOf(HarshRoutes.DEVICE_CONTROL, HarshRoutes.PERSONAL_MEMORY, HarshRoutes.TASK_HISTORY, HarshRoutes.SETTINGS)
    }

    val primaryTabs = remember {
        listOf(
            PrimaryNavTab("Chat", Icons.Default.AutoAwesome, HarshRoutes.CHAT, "nav_tab_chat", setOf(HarshRoutes.CHAT)),
            PrimaryNavTab("Voice", Icons.Default.Mic, HarshRoutes.VOICE, "nav_tab_voice", setOf(HarshRoutes.VOICE)),
            PrimaryNavTab("Agent", Icons.Default.SmartToy, HarshRoutes.AGENT, "nav_tab_agent", setOf(HarshRoutes.AGENT)),
            PrimaryNavTab("Studios", Icons.Default.PhotoCamera, HarshRoutes.PHOTO_STUDIO, "nav_tab_studios", studiosRoutes),
            PrimaryNavTab("Hub", Icons.Default.Tune, HarshRoutes.DEVICE_CONTROL, "nav_tab_hub", hubRoutes)
        )
    }

    fun navigateTopLevel(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    val inStudiosGroup = currentRoute in studiosRoutes
    val inHubGroup = currentRoute in hubRoutes

    HarshAiTheme(darkTheme = settings.darkTheme) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavigationRail = maxWidth >= 600.dp

            val contentArea: @Composable (Modifier) -> Unit = { mod ->
                Column(modifier = mod.fillMaxSize()) {
                    if (inStudiosGroup) {
                        SubSectionRibbon(
                            items = listOf(
                                Triple("Photo Studio", Icons.Default.PhotoCamera, HarshRoutes.PHOTO_STUDIO),
                                Triple("Video Studio", Icons.Default.Movie, HarshRoutes.VIDEO_STUDIO),
                                Triple("Document Studio", Icons.Default.Description, HarshRoutes.DOCUMENT_STUDIO)
                            ),
                            currentRoute = currentRoute,
                            onSelect = { route ->
                                navController.navigate(route) { launchSingleTop = true }
                            }
                        )
                    } else if (inHubGroup) {
                        SubSectionRibbon(
                            items = listOf(
                                Triple("Device Control", Icons.Default.Tune, HarshRoutes.DEVICE_CONTROL),
                                Triple("Memory", Icons.Default.Memory, HarshRoutes.PERSONAL_MEMORY),
                                Triple("History", Icons.Default.History, HarshRoutes.TASK_HISTORY),
                                Triple("Settings", Icons.Default.Settings, HarshRoutes.SETTINGS)
                            ),
                            currentRoute = currentRoute,
                            onSelect = { route ->
                                navController.navigate(route) { launchSingleTop = true }
                            }
                        )
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        NavHost(
                            navController = navController,
                            startDestination = HarshRoutes.CHAT
                        ) {
                            composable(HarshRoutes.CHAT) {
                                ChatScreen(
                                    viewModel = viewModel,
                                    onLaunchAgentWithCommand = { cmd ->
                                        viewModel.runAutonomousCommand(cmd)
                                        navigateTopLevel(HarshRoutes.AGENT)
                                    }
                                )
                            }
                            composable(HarshRoutes.VOICE) {
                                VoiceScreen(viewModel = viewModel)
                            }
                            composable(HarshRoutes.AGENT) {
                                AutonomousAgentScreen(
                                    viewModel = viewModel,
                                    onNavigateToStudio = { target ->
                                        when (target.uppercase()) {
                                            "PHOTO", "PHOTO_STUDIO" -> navController.navigate(HarshRoutes.PHOTO_STUDIO) { launchSingleTop = true }
                                            "VIDEO", "VIDEO_STUDIO" -> navController.navigate(HarshRoutes.VIDEO_STUDIO) { launchSingleTop = true }
                                            "DOCUMENT", "DOCUMENT_STUDIO" -> navController.navigate(HarshRoutes.DOCUMENT_STUDIO) { launchSingleTop = true }
                                        }
                                    },
                                    onOpenTaskHistory = {
                                        navController.navigate(HarshRoutes.TASK_HISTORY) { launchSingleTop = true }
                                    }
                                )
                            }
                            composable(HarshRoutes.PHOTO_STUDIO) {
                                PhotoStudioScreen(viewModel = viewModel)
                            }
                            composable(HarshRoutes.VIDEO_STUDIO) {
                                VideoStudioScreen(viewModel = viewModel)
                            }
                            composable(HarshRoutes.DOCUMENT_STUDIO) {
                                DocumentStudioScreen(viewModel = viewModel)
                            }
                            composable(HarshRoutes.DEVICE_CONTROL) {
                                DeviceControlScreen(viewModel = viewModel)
                            }
                            composable(HarshRoutes.PERSONAL_MEMORY) {
                                PersonalMemoryScreen(viewModel = viewModel)
                            }
                            composable(HarshRoutes.TASK_HISTORY) {
                                TaskHistoryScreen(
                                    viewModel = viewModel,
                                    onRerunInAgent = { cmd ->
                                        viewModel.runAutonomousCommand(cmd)
                                        navigateTopLevel(HarshRoutes.AGENT)
                                    }
                                )
                            }
                            composable(HarshRoutes.SETTINGS) {
                                SettingsScreen(viewModel = viewModel)
                            }
                        }
                    }
                }
            }

            if (useNavigationRail) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .statusBarsPadding()
                ) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        primaryTabs.forEach { tab ->
                            NavigationRailItem(
                                selected = currentRoute in tab.matchedRoutes,
                                onClick = { navigateTopLevel(tab.route) },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                    contentArea(
                        Modifier
                            .weight(1f)
                            .navigationBarsPadding()
                            .imePadding()
                    )
                }
            } else {
                Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    bottomBar = {
                        NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                            primaryTabs.forEach { tab ->
                                NavigationBarItem(
                                    selected = currentRoute in tab.matchedRoutes,
                                    onClick = { navigateTopLevel(tab.route) },
                                    icon = { Icon(tab.icon, contentDescription = tab.label) },
                                    label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) },
                                    modifier = Modifier.testTag(tab.testTag)
                                )
                            }
                        }
                    }
                ) { innerPadding ->
                    contentArea(
                        Modifier
                            .padding(innerPadding)
                            .consumeWindowInsets(innerPadding)
                            .imePadding()
                    )
                }
            }
        }
    }
}

@Composable
private fun SubSectionRibbon(
    items: List<Triple<String, ImageVector, String>>,
    currentRoute: String?,
    onSelect: (String) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(items) { (label, icon, route) ->
                FilterChip(
                    selected = currentRoute == route,
                    onClick = { onSelect(route) },
                    label = { Text(label) },
                    leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp)) }
                )
            }
        }
    }
}
