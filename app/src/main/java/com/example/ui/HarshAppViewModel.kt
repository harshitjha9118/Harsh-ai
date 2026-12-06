package com.example.ui

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.HarshRoutes
import com.example.agent.AutonomousAgentEngine
import com.example.agent.CommandRouter
import com.example.agent.LiveAgentUiState
import com.example.agent.RoutedCommand
import com.example.ai.HarshAiEngine
import com.example.ai.OpenAiEndpointConfig
import com.example.ai.PlannedAgentStep
import com.example.ai.PlannedAgentWorkflow
import com.example.ai.WebResearchService
import com.example.core.ConnectivityObserver
import com.example.core.FirebaseConfigStatus
import com.example.core.FirebaseStatusSnapshot
import com.example.data.local.AiProviderOption
import com.example.data.local.HarshDatabase
import com.example.data.local.HarshSettings
import com.example.data.local.LocalAgentTaskEntity
import com.example.data.local.LocalConversationEntity
import com.example.data.local.LocalDeviceLogEntity
import com.example.data.local.LocalMemoryEntity
import com.example.data.local.LocalMessageEntity
import com.example.data.local.LocalStudioArtifactEntity
import com.example.data.local.SettingsDataStore
import com.example.data.remote.AgentTaskStatus
import com.example.data.remote.FirestoreRepository
import com.example.data.remote.MemoryCategory
import com.example.device.DeviceControlManager
import com.example.device.PermissionStatusItem
import com.example.studio.CropAspectPreset
import com.example.studio.CreatedDocumentResult
import com.example.studio.DocumentFormatType
import com.example.studio.DocumentStudioEngine
import com.example.studio.PhotoFilterPreset
import com.example.studio.PhotoStudioEngine
import com.example.studio.VideoEditConfig
import com.example.studio.VideoStudioEngine
import com.example.studio.SeedanceRequest
import com.example.studio.SeedanceVideoService
import com.example.voice.VoiceAssistantForegroundService
import com.example.voice.VoiceAssistantManager
import com.example.voice.VoiceUiSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

private const val VM_TAG = "HarshAppVM"

data class PhotoStudioUiState(
    val originalBitmap: Bitmap? = null,
    val currentBitmap: Bitmap? = null,
    val undoStack: List<Bitmap> = emptyList(),
    val redoStack: List<Bitmap> = emptyList(),
    val selectedFilter: PhotoFilterPreset = PhotoFilterPreset.ORIGINAL,
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val saturation: Float = 1f,
    val showBeforeComparison: Boolean = false,
    val strictFaceLock: Boolean = true,
    val isProcessingAi: Boolean = false,
    val isProcessingLocal: Boolean = false,
    val pendingAiPrompt: String = "",
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val lastExportedFile: File? = null
)

data class VideoStudioUiState(
    val selectedUris: List<Uri> = emptyList(),
    val primaryDurationMs: Long = 0L,
    val startSec: Float = 0f,
    val endSec: Float = 0f,
    val speed: Float = 1.0f,
    val filterPreset: String = "NONE",
    val aspectPreset: String = "ORIGINAL",
    val targetHeight: Int = 1080,
    val muteAudio: Boolean = false,
    val enhanceContrast: Boolean = false,
    val subtitleText: String = "",
    val pendingNlCommand: String = "",
    val isParsingCommand: Boolean = false,
    val isExporting: Boolean = false,
    val exportProgress: Int = 0,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val lastExportedVideo: File? = null,
    val lastExtractedAudio: File? = null,
    val isGeneratingSeedance: Boolean = false,
    val seedanceStatus: String? = null,
    val seedanceError: String? = null,
    val lastSeedanceVideo: File? = null,
    val lastSeedanceTaskId: String? = null
)

data class DocumentStudioUiState(
    val selectedFormat: DocumentFormatType = DocumentFormatType.WEDDING_CARD,
    val title: String = "Aarav & Ananya Wedding",
    val subtitle: String = "Saturday, 18 December 2026 • 7:00 PM • Jaipur Palace",
    val bodyContent: String = "With the blessings of our elders,\nwe warmly invite you and your family\nto celebrate the auspicious wedding ceremony.\n\nVenue: Royal Heritage Courtyard, Jaipur\nDinner & Reception: 8:30 PM onwards\nRSVP: +91 98765 43210",
    val isDraftingAi: Boolean = false,
    val isExporting: Boolean = false,
    val lastCreated: CreatedDocumentResult? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class HarshAppViewModel(
    private val appContext: Context,
    val currentUserId: String,
    private val firestoreRepository: FirestoreRepository,
    private val database: HarshDatabase,
    val settingsStore: SettingsDataStore,
    private val connectivityObserver: ConnectivityObserver,
    val deviceControl: DeviceControlManager,
    private val aiEngine: HarshAiEngine,
    private val photoEngine: PhotoStudioEngine,
    private val videoEngine: VideoStudioEngine,
    private val documentEngine: DocumentStudioEngine,
    val agentEngine: AutonomousAgentEngine
) : ViewModel() {

    val isOnline: StateFlow<Boolean> = connectivityObserver.observeOnlineStatus()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), connectivityObserver.isOnlineNow())

    val settings: StateFlow<HarshSettings> = settingsStore.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), HarshSettings())

    private val _firebaseStatus = MutableStateFlow(FirebaseConfigStatus.inspect(appContext))
    val firebaseStatus: StateFlow<FirebaseStatusSnapshot> = _firebaseStatus.asStateFlow()

    private val _pendingNavigationRoute = MutableStateFlow<String?>(null)
    val pendingNavigationRoute: StateFlow<String?> = _pendingNavigationRoute.asStateFlow()

    private val _openAiTestStatus = MutableStateFlow<Pair<Boolean, String>?>(null)
    val openAiTestStatus: StateFlow<Pair<Boolean, String>?> = _openAiTestStatus.asStateFlow()

    private val _isTestingOpenAi = MutableStateFlow(false)
    val isTestingOpenAi: StateFlow<Boolean> = _isTestingOpenAi.asStateFlow()

    fun refreshFirebaseStatus() {
        _firebaseStatus.value = FirebaseConfigStatus.inspect(appContext)
    }

    fun consumePendingNavigation() {
        _pendingNavigationRoute.value = null
    }

    fun navigateToSettings() {
        _pendingNavigationRoute.value = HarshRoutes.SETTINGS
    }

    fun switchToOfflineMode() {
        viewModelScope.launch {
            settingsStore.setProvider(AiProviderOption.OFFLINE_LOCAL)
            _chatError.value = null
            _photoState.value = _photoState.value.copy(errorMessage = null)
            _videoState.value = _videoState.value.copy(errorMessage = null)
            _docState.value = _docState.value.copy(errorMessage = null)
        }
    }

    fun testOpenAiConnection(baseUrl: String, modelName: String, rawApiKeyInput: String) {
        if (_isTestingOpenAi.value) return
        viewModelScope.launch {
            _isTestingOpenAi.value = true
            _openAiTestStatus.value = null
            val storedKey = settingsStore.decryptedCustomApiKeyFlow.first()
            val effectiveKey = rawApiKeyInput.trim().ifBlank { storedKey }
            val cfg = OpenAiEndpointConfig(
                baseUrl = baseUrl.trim(),
                modelName = modelName.trim(),
                apiKey = effectiveKey
            )
            val res = aiEngine.testOpenAiConnection(cfg)
            _openAiTestStatus.value = res.fold(
                onSuccess = { msg -> true to msg },
                onFailure = { err -> false to (err.localizedMessage ?: "Connection test failed.") }
            )
            _isTestingOpenAi.value = false
        }
    }

    fun clearPendingStudioInputs() {
        _photoState.value = _photoState.value.copy(pendingAiPrompt = "")
        _videoState.value = _videoState.value.copy(pendingNlCommand = "")
    }

    /**
     * Returns (label, isWarningOrError) accurately reflecting actual connection & provider readiness.
     */
    fun resolveConnectionBadge(online: Boolean, s: HarshSettings, fb: FirebaseStatusSnapshot): Pair<String, Boolean> {
        if (s.selectedProvider == AiProviderOption.OFFLINE_LOCAL) {
            return "On-Device Offline Mode" to false
        }
        val localApi = s.selectedProvider == AiProviderOption.OPENAI_COMPATIBLE &&
            HarshAiEngine.isLocalEndpoint(s.customBaseUrl)
        if (!online && !localApi) {
            return if (s.autoOfflineFallback) {
                "Offline • Auto Fallback" to false
            } else {
                "Offline • Reconnect Needed" to true
            }
        }
        if (s.selectedProvider == AiProviderOption.OPENAI_COMPATIBLE) {
            return if (s.customApiKeyConfigured || localApi) {
                "Online • ${s.customModelName}" to false
            } else {
                "Setup Needed • OpenAI API Key" to false
            }
        }
        return if (fb.isGeminiReady) {
            "Online • ${s.selectedProvider.displayName}" to false
        } else {
            "Firebase Optional • Tap Settings" to false
        }
    }

    fun shouldShowFirebaseSetupGuide(s: HarshSettings = settings.value, fb: FirebaseStatusSnapshot = _firebaseStatus.value): Boolean {
        return s.selectedProvider.isGemini && !fb.isGeminiReady
    }

    // --- Chat State ---
    private val _activeConversationId = MutableStateFlow("conv_default_${currentUserId.take(8)}")
    val activeConversationId: StateFlow<String> = _activeConversationId.asStateFlow()

    val conversations: StateFlow<List<LocalConversationEntity>> = database.chatDao().observeConversations()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val messages: StateFlow<List<LocalMessageEntity>> = _activeConversationId
        .flatMapLatest { convId -> database.chatDao().observeMessages(convId) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    private val _streamingText = MutableStateFlow("")
    val streamingText: StateFlow<String> = _streamingText.asStateFlow()

    private val _isChatStreaming = MutableStateFlow(false)
    val isChatStreaming: StateFlow<Boolean> = _isChatStreaming.asStateFlow()

    private val _chatError = MutableStateFlow<String?>(null)
    val chatError: StateFlow<String?> = _chatError.asStateFlow()

    private val _attachedImage = MutableStateFlow<Bitmap?>(null)
    val attachedImage: StateFlow<Bitmap?> = _attachedImage.asStateFlow()

    private val _attachedDocLabel = MutableStateFlow<String?>(null)
    val attachedDocLabel: StateFlow<String?> = _attachedDocLabel.asStateFlow()
    private var attachedPdfBytes: ByteArray? = null
    private var attachedDocText: String? = null

    private val _useWebResearch = MutableStateFlow(false)
    val useWebResearch: StateFlow<Boolean> = _useWebResearch.asStateFlow()

    // --- Memory State (Cloud Firestore synced into Room offline cache) ---
    val localMemories: StateFlow<List<LocalMemoryEntity>> = database.memoryDao().observeMemories()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    private val _cloudSyncError = MutableStateFlow<String?>(null)
    val cloudSyncError: StateFlow<String?> = _cloudSyncError.asStateFlow()

    // --- Agent & History ---
    val agentState: StateFlow<LiveAgentUiState> = agentEngine.state
    val taskHistory: StateFlow<List<LocalAgentTaskEntity>> = database.agentTaskDao().observeTasks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    // --- Device Control & Artifacts ---
    val deviceLogs: StateFlow<List<LocalDeviceLogEntity>> = database.deviceLogDao().observeLogs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())
    val studioArtifacts: StateFlow<List<LocalStudioArtifactEntity>> = database.studioArtifactDao().observeArtifacts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    private val _permissions = MutableStateFlow<List<PermissionStatusItem>>(emptyList())
    val permissions: StateFlow<List<PermissionStatusItem>> = _permissions.asStateFlow()

    // --- Voice Assistant ---
    val voiceManager: VoiceAssistantManager = VoiceAssistantManager(appContext) { spokenCommand ->
        handleVoiceCommand(spokenCommand)
    }
    val voiceState: StateFlow<VoiceUiSnapshot> = voiceManager.state

    private val _lastVoiceReply = MutableStateFlow("")
    val lastVoiceReply: StateFlow<String> = _lastVoiceReply.asStateFlow()

    // --- Studios ---
    private val _photoState = MutableStateFlow(PhotoStudioUiState())
    val photoState: StateFlow<PhotoStudioUiState> = _photoState.asStateFlow()

    private val _videoState = MutableStateFlow(VideoStudioUiState())
    val videoState: StateFlow<VideoStudioUiState> = _videoState.asStateFlow()

    private val _docState = MutableStateFlow(DocumentStudioUiState())
    val docState: StateFlow<DocumentStudioUiState> = _docState.asStateFlow()

    init {
        refreshPermissions()
        if (currentUserId != "local_owner") {
            observeCloudMemoriesSync()
            observeCloudTasksSync()
        }
        viewModelScope.launch {
            settings.collect { s ->
                voiceManager.applyTtsConfig(s.voiceLocaleTag, s.voiceSpeechRate)
            }
        }
    }

    private fun observeCloudMemoriesSync() {
        viewModelScope.launch {
            firestoreRepository.observeMemories(currentUserId)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val root = firestoreError ?: error
                    Log.w(VM_TAG, "Cloud memory sync stream issue", root)
                    _cloudSyncError.value = root.message
                }
                .collect { cloudList ->
                    _cloudSyncError.value = null
                    val entities = cloudList.map { c ->
                        LocalMemoryEntity(
                            id = c.id,
                            title = c.title,
                            content = c.content,
                            category = c.category,
                            pinned = c.pinned,
                            updatedAt = (c.updatedAt?.seconds ?: (System.currentTimeMillis() / 1000L)) * 1000L
                        )
                    }
                    if (entities.isNotEmpty()) {
                        database.memoryDao().upsertAll(entities)
                    }
                }
        }
    }

    private fun observeCloudTasksSync() {
        viewModelScope.launch {
            firestoreRepository.observeAgentTasks(currentUserId)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    Log.w(VM_TAG, "Cloud task sync stream issue", firestoreError ?: error)
                }
                .collect { cloudTasks ->
                    cloudTasks.forEach { t ->
                        database.agentTaskDao().upsertTask(
                            LocalAgentTaskEntity(
                                id = t.id,
                                command = t.command,
                                status = t.status,
                                planJson = "[]",
                                outputSummary = t.outputSummary,
                                stepCount = t.stepCount.toInt(),
                                completedSteps = t.completedSteps.toInt(),
                                updatedAt = (t.updatedAt?.seconds ?: (System.currentTimeMillis() / 1000L)) * 1000L
                            )
                        )
                    }
                }
        }
    }

    fun refreshPermissions() {
        _permissions.value = deviceControl.getPermissionSnapshot()
    }

    // --- Chat Operations ---
    fun toggleWebResearch() {
        _useWebResearch.value = !_useWebResearch.value
    }

    fun startNewConversation() {
        _activeConversationId.value = "conv_${UUID.randomUUID().toString().replace("-", "").take(14)}"
        _chatError.value = null
        clearChatAttachments()
    }

    fun selectConversation(id: String) {
        _activeConversationId.value = id
        _chatError.value = null
    }

    fun attachChatImageFromUri(uri: Uri) {
        viewModelScope.launch {
            val bmp = photoEngine.loadBitmapFromUri(uri, maxDimension = 1280)
            if (bmp != null) {
                _attachedImage.value = bmp
            } else {
                _chatError.value = "Could not load selected image."
            }
        }
    }

    fun attachChatImageBitmap(bitmap: Bitmap) {
        _attachedImage.value = photoEngine.downscaleForAiPayload(bitmap, 1280)
    }

    fun attachChatDocumentUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val mime = appContext.contentResolver.getType(uri).orEmpty()
                val bytes = appContext.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: return@launch
                if (mime.contains("pdf")) {
                    if (bytes.size > 18 * 1024 * 1024) {
                        _chatError.value = "PDF exceeds 18MB inline limit."
                        return@launch
                    }
                    attachedPdfBytes = bytes
                    attachedDocText = null
                    _attachedDocLabel.value = "PDF Attached (${bytes.size / 1024} KB)"
                } else {
                    attachedPdfBytes = null
                    attachedDocText = String(bytes, Charsets.UTF_8).take(15000)
                    _attachedDocLabel.value = "Document Attached (${bytes.size / 1024} KB)"
                }
            } catch (e: Exception) {
                _chatError.value = "Could not read document: ${e.localizedMessage}"
            }
        }
    }

    fun clearChatAttachments() {
        _attachedImage.value = null
        attachedPdfBytes = null
        attachedDocText = null
        _attachedDocLabel.value = null
    }

    fun sendChatMessage(
        rawPrompt: String,
        speakReply: Boolean = false,
        allowCommandRouting: Boolean = true
    ) {
        val prompt = rawPrompt.trim()
        if (prompt.isEmpty() || _isChatStreaming.value) return

        val img = _attachedImage.value
        val pdfBytes = attachedPdfBytes
        val docTxt = attachedDocText

        // Route actionable commands (photo/passport, video, documents, apps, alarms, device controls)
        // to their real Android/Studio handlers instead of treating them as ordinary chat
        if (allowCommandRouting && img == null && pdfBytes == null && docTxt == null) {
            val routed = CommandRouter.route(prompt)
            if (routed !is RoutedCommand.Chat) {
                executeRoutedCommand(routed, fromVoice = speakReply)
                return
            }
        }

        val convId = _activeConversationId.value
        val attachLabel = buildList {
            if (img != null) add("Photo")
            if (_attachedDocLabel.value != null) add(_attachedDocLabel.value!!)
            if (_useWebResearch.value) add("Live Web")
        }.joinToString(" • ").ifBlank { null }

        clearChatAttachments()
        _chatError.value = null
        _streamingText.value = ""
        _isChatStreaming.value = true

        viewModelScope.launch {
            try {
                refreshFirebaseStatus()
                val currentSettings = settings.value
                val online = connectivityObserver.isOnlineNow()
                val history = database.chatDao().getMessagesSnapshot(convId)
                val isFirstMsg = history.isEmpty()

                database.chatDao().insertMessage(
                    LocalMessageEntity(
                        conversationId = convId,
                        role = "user",
                        content = prompt,
                        attachmentLabel = attachLabel,
                        providerUsed = currentSettings.selectedProvider.displayName,
                        isOffline = !online || currentSettings.selectedProvider == AiProviderOption.OFFLINE_LOCAL
                    )
                )

                val memories = database.memoryDao().getAllSnapshot()
                val customKey = settingsStore.decryptedCustomApiKeyFlow.first()
                var finalReply = ""
                var actualProviderName = currentSettings.selectedProvider.displayName
                var actualIsOffline = false

                aiEngine.streamChatResponse(
                    prompt = prompt,
                    history = history,
                    memories = memories,
                    settings = currentSettings,
                    isOnline = online,
                    customApiKey = customKey,
                    attachedImage = img,
                    attachedPdfBytes = pdfBytes,
                    attachedDocText = docTxt,
                    useWebResearch = _useWebResearch.value
                ).collect { chunk ->
                    finalReply = chunk.text
                    actualProviderName = chunk.providerName
                    actualIsOffline = chunk.isOffline
                    _streamingText.value = chunk.text
                }

                if (finalReply.isBlank()) {
                    val emptyMsg = "AI model returned an empty response."
                    _chatError.value = emptyMsg
                    if (speakReply) {
                        _lastVoiceReply.value = emptyMsg
                        voiceManager.speak(emptyMsg)
                    }
                } else {
                    database.chatDao().insertMessage(
                        LocalMessageEntity(
                            conversationId = convId,
                            role = "assistant",
                            content = finalReply,
                            providerUsed = actualProviderName,
                            isOffline = actualIsOffline
                        )
                    )

                    val title = if (isFirstMsg) prompt.take(48) else {
                        conversations.value.firstOrNull { it.id == convId }?.title ?: prompt.take(48)
                    }
                    val totalCount = history.size + 2
                    database.chatDao().upsertConversation(
                        LocalConversationEntity(
                            id = convId,
                            title = title,
                            lastMessagePreview = finalReply.take(120),
                            providerName = actualProviderName,
                            messageCount = totalCount,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                    firestoreRepository.syncConversation(
                        conversationId = convId,
                        title = title,
                        lastMessagePreview = finalReply.take(280),
                        provider = actualProviderName,
                        messageCount = totalCount,
                        isNew = isFirstMsg
                    )
                    if (speakReply) {
                        _lastVoiceReply.value = finalReply
                        voiceManager.speak(finalReply)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(VM_TAG, "Chat error", e)
                val errMsg = HarshAiEngine.formatAiError(e)
                _chatError.value = errMsg
                if (speakReply) {
                    _lastVoiceReply.value = errMsg
                    voiceManager.speak(errMsg)
                }
            } finally {
                _isChatStreaming.value = false
                _streamingText.value = ""
            }
        }
    }

    // --- Voice & Action Command Routing ---
    private fun handleVoiceCommand(command: String) {
        val routed = CommandRouter.route(command)
        executeRoutedCommand(routed, fromVoice = true)
    }

    private fun executeRoutedCommand(routed: RoutedCommand, fromVoice: Boolean) {
        when (routed) {
            is RoutedCommand.Chat -> {
                sendChatMessage(routed.prompt, speakReply = fromVoice, allowCommandRouting = false)
            }
            is RoutedCommand.PhotoStudio -> {
                _pendingNavigationRoute.value = HarshRoutes.PHOTO_STUDIO
                val hasPhoto = _photoState.value.currentBitmap != null
                if (routed.isPassport) {
                    if (hasPhoto) {
                        createPassportPhoto(sheet8Copy = routed.sheet8Copy, speakCompletion = fromVoice)
                    } else {
                        val msg = "Photo Studio opened for Passport Photo. Pick or capture a photo first to generate it."
                        _photoState.value = _photoState.value.copy(
                            statusMessage = msg,
                            errorMessage = null
                        )
                        if (fromVoice) {
                            _lastVoiceReply.value = msg
                            voiceManager.speak(msg)
                        }
                    }
                } else {
                    val msg = if (hasPhoto) {
                        "Photo Studio opened with your edit request. Tap Apply to run AI edit or adjust filters."
                    } else {
                        "Photo Studio opened. Pick or capture a photo first, then tap Apply for: ${routed.instruction}"
                    }
                    _photoState.value = _photoState.value.copy(
                        pendingAiPrompt = routed.instruction,
                        statusMessage = msg,
                        errorMessage = null
                    )
                    if (fromVoice) {
                        _lastVoiceReply.value = msg
                        voiceManager.speak(msg)
                    }
                }
            }
            is RoutedCommand.VideoStudio -> {
                _pendingNavigationRoute.value = HarshRoutes.VIDEO_STUDIO
                _videoState.value = _videoState.value.copy(
                    pendingNlCommand = routed.instruction,
                    errorMessage = null
                )
                applyNaturalLanguageVideoCommand(routed.instruction, speakResult = fromVoice)
            }
            is RoutedCommand.DocumentAction -> {
                if (routed.openStudioOnly) {
                    _docState.value = _docState.value.copy(
                        selectedFormat = routed.format,
                        statusMessage = "Document Studio opened (${routed.format.label})."
                    )
                    _pendingNavigationRoute.value = HarshRoutes.DOCUMENT_STUDIO
                    if (fromVoice) {
                        val msg = "Document Studio opened for ${routed.format.label}."
                        _lastVoiceReply.value = msg
                        voiceManager.speak(msg)
                    }
                } else {
                    val toolName = when (routed.format) {
                        DocumentFormatType.WEDDING_CARD -> "CREATE_WEDDING_INVITE"
                        DocumentFormatType.INVOICE -> "CREATE_INVOICE"
                        DocumentFormatType.WORD_DOCX -> "CREATE_WORD_DOC"
                        DocumentFormatType.EXCEL_XLSX -> "CREATE_EXCEL_SHEET"
                        DocumentFormatType.PPT_PPTX -> "CREATE_PPT_DECK"
                        DocumentFormatType.POSTER_PNG -> "CREATE_POSTER"
                        DocumentFormatType.LOGO_PNG -> "CREATE_LOGO"
                        DocumentFormatType.YOUTUBE_THUMBNAIL -> "CREATE_THUMBNAIL"
                        else -> "CREATE_PDF"
                    }
                    val plan = PlannedAgentWorkflow(
                        intentSummary = "Create ${routed.format.label}",
                        missingInputQuestion = "",
                        steps = listOf(
                            PlannedAgentStep(
                                title = "Create ${routed.format.label}",
                                tool = toolName,
                                input = routed.instruction,
                                requiresConfirmation = false
                            )
                        ),
                        plannerSource = "Direct Studio Command Router",
                        isOfflinePlan = false
                    )
                    _pendingNavigationRoute.value = HarshRoutes.AGENT
                    runAutonomousCommand(
                        command = routed.instruction,
                        prebuiltPlan = plan,
                        speakOutcome = fromVoice
                    )
                }
            }
            is RoutedCommand.DirectAgentWorkflow -> {
                _pendingNavigationRoute.value = HarshRoutes.AGENT
                runAutonomousCommand(
                    command = routed.command,
                    prebuiltPlan = routed.directPlan,
                    speakOutcome = fromVoice
                )
            }
        }
    }

    fun toggleHandsFreeForegroundService(enable: Boolean) {
        viewModelScope.launch {
            settingsStore.setWakeWordEnabled(enable)
            if (enable) {
                VoiceAssistantForegroundService.start(appContext)
                voiceManager.startListening(
                    localeTag = settings.value.voiceLocaleTag,
                    requireWakeWord = true,
                    continuous = true
                )
            } else {
                VoiceAssistantForegroundService.stop(appContext)
                voiceManager.stopListening()
            }
        }
    }

    // --- Autonomous Agent ---
    fun runAutonomousCommand(
        command: String,
        prebuiltPlan: PlannedAgentWorkflow? = null,
        speakOutcome: Boolean = false
    ) {
        viewModelScope.launch {
            refreshFirebaseStatus()
            val online = connectivityObserver.isOnlineNow()
            val currentSettings = settings.value
            val customKey = settingsStore.decryptedCustomApiKeyFlow.first()
            val openAiConfig = OpenAiEndpointConfig(
                baseUrl = currentSettings.customBaseUrl,
                modelName = currentSettings.customModelName,
                apiKey = customKey
            )
            agentEngine.enqueueOrRun(
                command = command,
                isOnline = online,
                scope = viewModelScope,
                autoOfflineFallback = currentSettings.autoOfflineFallback,
                selectedProvider = currentSettings.selectedProvider,
                openAiConfig = openAiConfig,
                prebuiltPlan = prebuiltPlan,
                onOutcome = if (speakOutcome) {
                    { status, detail ->
                        val announcement = when (status) {
                            AgentTaskStatus.AWAITING_CONFIRMATION -> detail
                            AgentTaskStatus.COMPLETED -> detail
                            AgentTaskStatus.CANCELLED -> detail
                            else -> "Action failed: $detail"
                        }
                        _lastVoiceReply.value = announcement
                        voiceManager.speak(announcement)
                    }
                } else null
            )
        }
    }

    fun emergencyStopAll() {
        agentEngine.emergencyStop()
        voiceManager.stopSpeaking()
        voiceManager.stopListening()
        VoiceAssistantForegroundService.stop(appContext)
        viewModelScope.launch {
            deviceControl.logAction("EMERGENCY_STOP", "TRIGGERED", "All agent queues, TTS, and voice services halted.")
        }
    }

    fun deleteTaskHistoryItem(taskId: String) {
        viewModelScope.launch {
            database.agentTaskDao().deleteTask(taskId)
            firestoreRepository.deleteAgentTask(taskId)
        }
    }

    // --- Personal Memory Operations ---
    fun saveMemory(
        existingId: String?,
        title: String,
        content: String,
        category: MemoryCategory,
        pinned: Boolean
    ) {
        viewModelScope.launch {
            if (existingId.isNullOrBlank()) {
                val res = firestoreRepository.addMemory(title, content, category, pinned)
                val id = res.getOrNull() ?: "mem_${UUID.randomUUID().toString().replace("-", "").take(14)}"
                database.memoryDao().upsertMemory(
                    LocalMemoryEntity(
                        id = id,
                        title = title.trim().take(120),
                        content = content.trim().take(2000),
                        category = category.name,
                        pinned = pinned
                    )
                )
            } else {
                firestoreRepository.updateMemory(existingId, title, content, category, pinned)
                database.memoryDao().upsertMemory(
                    LocalMemoryEntity(
                        id = existingId,
                        title = title.trim().take(120),
                        content = content.trim().take(2000),
                        category = category.name,
                        pinned = pinned
                    )
                )
            }
        }
    }

    fun toggleMemoryPin(memory: LocalMemoryEntity) {
        viewModelScope.launch {
            val newPinned = !memory.pinned
            database.memoryDao().upsertMemory(memory.copy(pinned = newPinned, updatedAt = System.currentTimeMillis()))
            firestoreRepository.toggleMemoryPin(memory.id, newPinned)
        }
    }

    fun deleteMemory(memoryId: String) {
        viewModelScope.launch {
            database.memoryDao().deleteMemory(memoryId)
            firestoreRepository.deleteMemory(memoryId)
        }
    }

    fun exportMemoriesJson(): File? {
        return try {
            val arr = JSONArray()
            localMemories.value.forEach { m ->
                arr.put(
                    JSONObject()
                        .put("title", m.title)
                        .put("content", m.content)
                        .put("category", m.category)
                        .put("pinned", m.pinned)
                )
            }
            val exportsDir = File(appContext.filesDir, "exports").apply { mkdirs() }
            val file = File(exportsDir, "HarshAI_Memory_Backup_${System.currentTimeMillis()}.json")
            file.writeText(arr.toString(2), Charsets.UTF_8)
            file
        } catch (_: Exception) {
            null
        }
    }

    fun importMemoriesJson(rawJson: String): Int {
        var count = 0
        try {
            val arr = JSONArray(rawJson)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val title = obj.optString("title").trim()
                val content = obj.optString("content").trim()
                val cat = MemoryCategory.fromRaw(obj.optString("category"))
                val pinned = obj.optBoolean("pinned", false)
                if (title.isNotEmpty() && content.isNotEmpty()) {
                    saveMemory(null, title, content, cat, pinned)
                    count++
                }
            }
        } catch (_: Exception) {
        }
        return count
    }

    // --- Photo Studio Operations ---
    fun loadPhotoIntoStudio(uri: Uri) {
        viewModelScope.launch {
            _photoState.value = _photoState.value.copy(isProcessingLocal = true, errorMessage = null)
            val bmp = photoEngine.loadBitmapFromUri(uri)
            if (bmp != null) {
                _photoState.value = PhotoStudioUiState(
                    originalBitmap = bmp,
                    currentBitmap = bmp,
                    statusMessage = "Loaded ${bmp.width}×${bmp.height} photo (Face Identity Lock active)"
                )
            } else {
                _photoState.value = _photoState.value.copy(
                    isProcessingLocal = false,
                    errorMessage = "Could not decode selected photo."
                )
            }
        }
    }

    fun loadCapturedBitmapIntoStudio(bitmap: Bitmap) {
        _photoState.value = PhotoStudioUiState(
            originalBitmap = bitmap,
            currentBitmap = bitmap,
            statusMessage = "Captured ${bitmap.width}×${bitmap.height} via CameraX"
        )
    }

    private fun pushPhotoEdit(newBitmap: Bitmap, message: String) {
        val s = _photoState.value
        val prev = s.currentBitmap
        val nextUndo = if (prev != null) (s.undoStack + prev).takeLast(10) else s.undoStack
        _photoState.value = s.copy(
            currentBitmap = newBitmap,
            undoStack = nextUndo,
            redoStack = emptyList(),
            isProcessingLocal = false,
            isProcessingAi = false,
            errorMessage = null,
            statusMessage = message
        )
    }

    fun applyPhotoFilterAndSliders(
        filter: PhotoFilterPreset = _photoState.value.selectedFilter,
        brightness: Float = _photoState.value.brightness,
        contrast: Float = _photoState.value.contrast,
        saturation: Float = _photoState.value.saturation
    ) {
        val base = _photoState.value.originalBitmap ?: return
        viewModelScope.launch {
            _photoState.value = _photoState.value.copy(
                selectedFilter = filter,
                brightness = brightness,
                contrast = contrast,
                saturation = saturation,
                isProcessingLocal = true,
                errorMessage = null
            )
            val edited = photoEngine.applyLocalAdjustments(base, filter, brightness, contrast, saturation)
            pushPhotoEdit(edited, "Applied ${filter.label} grade")
        }
    }

    fun cropPhoto(preset: CropAspectPreset) {
        val cur = _photoState.value.currentBitmap ?: return
        viewModelScope.launch {
            _photoState.value = _photoState.value.copy(isProcessingLocal = true, errorMessage = null)
            val cropped = photoEngine.cropToAspect(cur, preset)
            pushPhotoEdit(cropped, "Cropped to ${preset.label} (${cropped.width}×${cropped.height})")
        }
    }

    fun upscalePhoto(targetEdge: Int) {
        val cur = _photoState.value.currentBitmap ?: return
        viewModelScope.launch {
            _photoState.value = _photoState.value.copy(isProcessingLocal = true, errorMessage = null)
            val upscaled = photoEngine.upscaleBitmap(cur, targetEdge)
            pushPhotoEdit(upscaled, "Upscaled to ${upscaled.width}×${upscaled.height}")
        }
    }

    fun createPassportPhoto(sheet8Copy: Boolean, speakCompletion: Boolean = false) {
        val cur = _photoState.value.currentBitmap ?: return
        viewModelScope.launch {
            _photoState.value = _photoState.value.copy(isProcessingLocal = true, errorMessage = null)
            val passport = photoEngine.createPassportSheet(cur, singleCopyOnly = !sheet8Copy)
            val msg = if (sheet8Copy) "Created 4×6 printable 8-copy Passport Sheet" else "Created 35×45mm Passport Photo"
            pushPhotoEdit(passport, msg)
            if (speakCompletion) {
                _lastVoiceReply.value = "$msg. Tap Export to Gallery to save."
                voiceManager.speak(_lastVoiceReply.value)
            }
        }
    }

    fun runAiPhotoEdit(instruction: String) {
        val cur = _photoState.value.currentBitmap
        refreshFirebaseStatus()
        if (!connectivityObserver.isOnlineNow()) {
            _photoState.value = _photoState.value.copy(
                errorMessage = "Internet connection required for Gemini AI Photo Editing. Offline filters, crop, passport, and upscale remain available."
            )
            return
        }
        viewModelScope.launch {
            _photoState.value = _photoState.value.copy(
                isProcessingAi = true,
                errorMessage = null,
                statusMessage = "Running Gemini Nano Banana 2.1 (Face Identity Lock ON — may take 20-60s)..."
            )
            val payloadBmp = cur?.let { photoEngine.downscaleForAiPayload(it, 1024) }
            val res = aiEngine.editPhotoWithGemini(
                sourceBitmap = payloadBmp,
                editInstruction = instruction,
                strictFacePreservation = _photoState.value.strictFaceLock
            )
            res.fold(
                onSuccess = { newBmp ->
                    if (_photoState.value.originalBitmap == null) {
                        _photoState.value = PhotoStudioUiState(
                            originalBitmap = newBmp,
                            currentBitmap = newBmp,
                            statusMessage = "AI photo generated (${newBmp.width}×${newBmp.height})"
                        )
                    } else {
                        pushPhotoEdit(newBmp, "AI Edit applied with Strict Face Identity Preservation")
                    }
                },
                onFailure = { err ->
                    _photoState.value = _photoState.value.copy(
                        isProcessingAi = false,
                        errorMessage = err.localizedMessage ?: "AI Photo Edit failed."
                    )
                }
            )
        }
    }

    fun undoPhotoEdit() {
        val s = _photoState.value
        val prev = s.undoStack.lastOrNull() ?: return
        val cur = s.currentBitmap
        _photoState.value = s.copy(
            currentBitmap = prev,
            undoStack = s.undoStack.dropLast(1),
            redoStack = if (cur != null) s.redoStack + cur else s.redoStack,
            statusMessage = "Undid last edit"
        )
    }

    fun redoPhotoEdit() {
        val s = _photoState.value
        val next = s.redoStack.lastOrNull() ?: return
        val cur = s.currentBitmap
        _photoState.value = s.copy(
            currentBitmap = next,
            redoStack = s.redoStack.dropLast(1),
            undoStack = if (cur != null) s.undoStack + cur else s.undoStack,
            statusMessage = "Redid edit"
        )
    }

    fun toggleBeforeAfterPhoto() {
        _photoState.value = _photoState.value.copy(showBeforeComparison = !_photoState.value.showBeforeComparison)
    }

    fun exportCurrentPhoto() {
        val bmp = _photoState.value.currentBitmap ?: return
        viewModelScope.launch {
            _photoState.value = _photoState.value.copy(isProcessingLocal = true, errorMessage = null)
            val res = photoEngine.exportToGalleryAndFile(bmp)
            res.fold(
                onSuccess = { exp ->
                    database.studioArtifactDao().insertArtifact(
                        LocalStudioArtifactEntity(
                            title = exp.file.name,
                            studioType = "PHOTO",
                            mimeType = "image/jpeg",
                            filePath = exp.file.absolutePath
                        )
                    )
                    _photoState.value = _photoState.value.copy(
                        isProcessingLocal = false,
                        lastExportedFile = exp.file,
                        statusMessage = exp.summary
                    )
                },
                onFailure = { err ->
                    _photoState.value = _photoState.value.copy(
                        isProcessingLocal = false,
                        errorMessage = err.localizedMessage ?: "Export failed."
                    )
                }
            )
        }
    }

    fun runBatchPhotoEdit(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val s = _photoState.value
        viewModelScope.launch {
            _photoState.value = s.copy(isProcessingLocal = true, errorMessage = null, statusMessage = "Batch processing ${uris.size} photos...")
            val res = photoEngine.batchProcessPhotos(
                uris = uris,
                filter = s.selectedFilter,
                cropPreset = CropAspectPreset.FREE,
                brightness = s.brightness,
                contrast = s.contrast,
                saturation = s.saturation
            )
            res.fold(
                onSuccess = { list ->
                    list.forEach { item ->
                        database.studioArtifactDao().insertArtifact(
                            LocalStudioArtifactEntity(
                                title = item.file.name,
                                studioType = "PHOTO",
                                mimeType = "image/jpeg",
                                filePath = item.file.absolutePath
                            )
                        )
                    }
                    _photoState.value = _photoState.value.copy(
                        isProcessingLocal = false,
                        lastExportedFile = list.lastOrNull()?.file,
                        statusMessage = "Batch exported ${list.size} enhanced photos to Gallery (Pictures/HarshAI)!"
                    )
                },
                onFailure = { err ->
                    _photoState.value = _photoState.value.copy(
                        isProcessingLocal = false,
                        errorMessage = err.localizedMessage ?: "Batch edit failed."
                    )
                }
            )
        }
    }

    // --- Video Studio Operations ---
    fun setSelectedVideos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val durMs = videoEngine.getVideoDurationMs(uris.first())
            val durSec = (durMs / 1000f).coerceAtLeast(1f)
            _videoState.value = _videoState.value.copy(
                selectedUris = uris,
                primaryDurationMs = durMs,
                startSec = 0f,
                endSec = durSec,
                errorMessage = null,
                statusMessage = "Loaded ${uris.size} clip(s) • Primary duration: ${durSec.toInt()}s"
            )
        }
    }

    fun updateVideoConfig(transform: (VideoStudioUiState) -> VideoStudioUiState) {
        _videoState.value = transform(_videoState.value)
    }

    fun applyNaturalLanguageVideoCommand(command: String, speakResult: Boolean = false) {
        if (command.isBlank()) return
        viewModelScope.launch {
            refreshFirebaseStatus()
            val online = connectivityObserver.isOnlineNow()
            val currentSettings = settings.value
            val customKey = settingsStore.decryptedCustomApiKeyFlow.first()
            val openAiConfig = OpenAiEndpointConfig(
                baseUrl = currentSettings.customBaseUrl,
                modelName = currentSettings.customModelName,
                apiKey = customKey
            )
            _videoState.value = _videoState.value.copy(isParsingCommand = true, errorMessage = null)
            val res = aiEngine.parseVideoCommand(
                command = command,
                isOnline = online,
                autoOfflineFallback = currentSettings.autoOfflineFallback,
                selectedProvider = currentSettings.selectedProvider,
                openAiConfig = openAiConfig
            )
            res.fold(
                onSuccess = { plan ->
                    val hasClips = _videoState.value.selectedUris.isNotEmpty()
                    val maxDur = (_videoState.value.primaryDurationMs / 1000f).takeIf { it > 0f } ?: 60f
                    val resolvedEnd = if (plan.endSec > 0f) minOf(plan.endSec, maxDur) else maxDur
                    val status = if (hasClips) {
                        "${plan.summary}. Tap Export MP4 to render."
                    } else {
                        "${plan.summary}. Pick your video clips and tap Export MP4."
                    }
                    _videoState.value = _videoState.value.copy(
                        isParsingCommand = false,
                        startSec = plan.startSec.coerceIn(0f, resolvedEnd),
                        endSec = resolvedEnd,
                        speed = plan.speed,
                        filterPreset = plan.filterPreset,
                        aspectPreset = plan.aspectPreset,
                        subtitleText = plan.subtitleOverlayText.ifBlank { _videoState.value.subtitleText },
                        statusMessage = status
                    )
                    if (speakResult) {
                        _lastVoiceReply.value = status
                        voiceManager.speak(status)
                    }
                },
                onFailure = { err ->
                    val errMsg = err.localizedMessage ?: "Could not parse video command."
                    _videoState.value = _videoState.value.copy(
                        isParsingCommand = false,
                        errorMessage = errMsg
                    )
                    if (speakResult) {
                        _lastVoiceReply.value = errMsg
                        voiceManager.speak(errMsg)
                    }
                }
            )
        }
    }

    fun saveSeedanceApiKey(apiKey: String, onSaved: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            onSaved(settingsStore.saveSeedanceApiKey(apiKey))
        }
    }

    fun generateSeedanceVideo(prompt: String, durationSeconds: Int, ratio: String, generateAudio: Boolean) {
        if (prompt.isBlank() || _videoState.value.isGeneratingSeedance) return
        viewModelScope.launch {
            _videoState.value = _videoState.value.copy(
                isGeneratingSeedance = true,
                seedanceStatus = "Preparing Seedance…",
                seedanceError = null,
                lastSeedanceVideo = null
            )
            val apiKey = settingsStore.decryptedSeedanceApiKeyFlow.first()
            if (apiKey.isBlank()) {
                _videoState.value = _videoState.value.copy(
                    isGeneratingSeedance = false,
                    seedanceStatus = null,
                    seedanceError = "BytePlus API key add karo, phir video generate hoga."
                )
                return@launch
            }
            val service = com.example.studio.SeedanceVideoService(appContext.filesDir)
            val result = service.generate(
                apiKey,
                SeedanceRequest(prompt, durationSeconds, ratio, generateAudio)
            ) { message ->
                _videoState.value = _videoState.value.copy(seedanceStatus = message)
            }
            result.fold(
                onSuccess = { output ->
                    runCatching {
                        database.studioArtifactDao().insertArtifact(
                            LocalStudioArtifactEntity(
                                title = output.videoFile.name,
                                studioType = "VIDEO",
                                mimeType = "video/mp4",
                                filePath = output.videoFile.absolutePath
                            )
                        )
                    }
                    _videoState.value = _videoState.value.copy(
                        isGeneratingSeedance = false,
                        seedanceStatus = "Video ready. Task: ${output.taskId}",
                        lastSeedanceVideo = output.videoFile,
                        lastSeedanceTaskId = output.taskId,
                        seedanceError = null
                    )
                },
                onFailure = { error ->
                    _videoState.value = _videoState.value.copy(
                        isGeneratingSeedance = false,
                        seedanceError = error.localizedMessage ?: "Seedance generation failed.",
                        seedanceStatus = null
                    )
                }
            )
        }
    }

    fun exportEditedVideo() {
        val s = _videoState.value
        if (s.selectedUris.isEmpty() || s.isExporting) return
        viewModelScope.launch {
            _videoState.value = s.copy(isExporting = true, exportProgress = 0, errorMessage = null, statusMessage = "Processing via Media3 Transformer...")
            val config = VideoEditConfig(
                sourceUris = s.selectedUris,
                startMs = (s.startSec * 1000f).toLong(),
                endMs = if (s.endSec > s.startSec) (s.endSec * 1000f).toLong() else 0L,
                speed = s.speed,
                filterPreset = s.filterPreset,
                aspectPreset = s.aspectPreset,
                targetHeight = s.targetHeight,
                muteOriginalAudio = s.muteAudio,
                subtitleText = s.subtitleText,
                enhanceContrast = s.enhanceContrast
            )
            val res = videoEngine.processAndExportVideo(config) { pct ->
                _videoState.value = _videoState.value.copy(exportProgress = pct)
            }
            res.fold(
                onSuccess = { outcome ->
                    database.studioArtifactDao().insertArtifact(
                        LocalStudioArtifactEntity(
                            title = outcome.outputFile.name,
                            studioType = "VIDEO",
                            mimeType = "video/mp4",
                            filePath = outcome.outputFile.absolutePath
                        )
                    )
                    _videoState.value = _videoState.value.copy(
                        isExporting = false,
                        exportProgress = 100,
                        lastExportedVideo = outcome.outputFile,
                        statusMessage = outcome.summary
                    )
                },
                onFailure = { err ->
                    _videoState.value = _videoState.value.copy(
                        isExporting = false,
                        errorMessage = "Video export failed: ${err.localizedMessage}"
                    )
                }
            )
        }
    }

    fun extractVideoAudio() {
        val uri = _videoState.value.selectedUris.firstOrNull() ?: return
        viewModelScope.launch {
            _videoState.value = _videoState.value.copy(statusMessage = "Extracting audio track (.m4a)...", errorMessage = null)
            val res = videoEngine.extractAudioTrack(uri)
            res.fold(
                onSuccess = { audioFile ->
                    database.studioArtifactDao().insertArtifact(
                        LocalStudioArtifactEntity(
                            title = audioFile.name,
                            studioType = "VIDEO",
                            mimeType = "audio/mp4",
                            filePath = audioFile.absolutePath
                        )
                    )
                    _videoState.value = _videoState.value.copy(
                        lastExtractedAudio = audioFile,
                        statusMessage = "Extracted audio: ${audioFile.name} (${audioFile.length() / 1024} KB)"
                    )
                },
                onFailure = { err ->
                    _videoState.value = _videoState.value.copy(errorMessage = err.localizedMessage ?: "Audio extraction failed.")
                }
            )
        }
    }

    // --- Document Studio Operations ---
    fun updateDocState(transform: (DocumentStudioUiState) -> DocumentStudioUiState) {
        _docState.value = transform(_docState.value)
    }

    fun draftDocumentWithAi(topicPrompt: String) {
        val s = _docState.value
        val prompt = topicPrompt.ifBlank { "${s.selectedFormat.label}: ${s.title}" }
        viewModelScope.launch {
            refreshFirebaseStatus()
            val online = connectivityObserver.isOnlineNow()
            val currentSettings = settings.value
            _docState.value = s.copy(isDraftingAi = true, errorMessage = null)
            val instruction = when (s.selectedFormat) {
                DocumentFormatType.INVOICE -> "Generate clean itemized invoice lines formatted as 'Item Description: Amount' (numbers only after colon) for: $prompt"
                DocumentFormatType.EXCEL_XLSX -> "Generate clean CSV table rows (comma-separated header and 6 data rows) for: $prompt"
                DocumentFormatType.WEDDING_CARD -> "Write an elegant Indian wedding invitation message (Hindi/Hinglish/English) with ceremony schedule and venue for: $prompt"
                else -> "Draft polished, ready-to-export ${s.selectedFormat.label} content for: $prompt"
            }
            val customKey = settingsStore.decryptedCustomApiKeyFlow.first()
            val openAiConfig = OpenAiEndpointConfig(
                baseUrl = currentSettings.customBaseUrl,
                modelName = currentSettings.customModelName,
                apiKey = customKey
            )
            val res = aiEngine.generateQuickText(
                prompt = instruction,
                isOnline = online,
                autoOfflineFallback = currentSettings.autoOfflineFallback,
                selectedProvider = currentSettings.selectedProvider,
                openAiConfig = openAiConfig
            )
            res.fold(
                onSuccess = { text ->
                    val modeNote = if (!online || currentSettings.selectedProvider == AiProviderOption.OFFLINE_LOCAL) {
                        "Drafted locally (Offline mode)."
                    } else {
                        "Drafted content with ${currentSettings.selectedProvider.displayName}."
                    }
                    _docState.value = _docState.value.copy(
                        isDraftingAi = false,
                        bodyContent = text,
                        statusMessage = modeNote
                    )
                },
                onFailure = { err ->
                    _docState.value = _docState.value.copy(
                        isDraftingAi = false,
                        errorMessage = err.localizedMessage ?: "AI drafting failed."
                    )
                }
            )
        }
    }

    fun exportDocument() {
        val s = _docState.value
        viewModelScope.launch {
            _docState.value = s.copy(isExporting = true, errorMessage = null)
            val res = documentEngine.createDocument(
                format = s.selectedFormat,
                title = s.title,
                bodyContent = s.bodyContent,
                subtitleOrMeta = s.subtitle
            )
            res.fold(
                onSuccess = { created ->
                    database.studioArtifactDao().insertArtifact(
                        LocalStudioArtifactEntity(
                            title = created.title,
                            studioType = "DOCUMENT",
                            mimeType = created.format.mimeType,
                            filePath = created.file.absolutePath
                        )
                    )
                    _docState.value = _docState.value.copy(
                        isExporting = false,
                        lastCreated = created,
                        statusMessage = created.previewSummary
                    )
                },
                onFailure = { err ->
                    _docState.value = _docState.value.copy(
                        isExporting = false,
                        errorMessage = err.localizedMessage ?: "Export failed."
                    )
                }
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        voiceManager.release()
    }

    companion object {
        fun provideFactory(appContext: Context, userId: String): ViewModelProvider.Factory =
            viewModelFactory {
                initializer {
                    val ctx = appContext.applicationContext
                    val firestoreRepo = FirestoreRepository(ctx)
                    val roomDb = HarshDatabase.getInstance(ctx)
                    val settingsStore = SettingsDataStore(ctx)
                    val connectivity = ConnectivityObserver(ctx)
                    val webService = WebResearchService()
                    val aiEngine = HarshAiEngine(webResearchService = webService)
                    val deviceControl = DeviceControlManager(ctx, roomDb.deviceLogDao())
                    val photoEngine = PhotoStudioEngine(ctx)
                    val videoEngine = VideoStudioEngine(ctx)
                    val documentEngine = DocumentStudioEngine(ctx)
                    val agentEngine = AutonomousAgentEngine(
                        aiEngine = aiEngine,
                        webResearchService = webService,
                        deviceControl = deviceControl,
                        documentStudio = documentEngine,
                        taskDao = roomDb.agentTaskDao(),
                        memoryDao = roomDb.memoryDao(),
                        artifactDao = roomDb.studioArtifactDao(),
                        firestoreRepository = firestoreRepo
                    )
                    HarshAppViewModel(
                        appContext = ctx,
                        currentUserId = userId,
                        firestoreRepository = firestoreRepo,
                        database = roomDb,
                        settingsStore = settingsStore,
                        connectivityObserver = connectivity,
                        deviceControl = deviceControl,
                        aiEngine = aiEngine,
                        photoEngine = photoEngine,
                        videoEngine = videoEngine,
                        documentEngine = documentEngine,
                        agentEngine = agentEngine
                    )
                }
            }
    }
}
