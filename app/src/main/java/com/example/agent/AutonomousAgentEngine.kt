package com.example.agent

import com.example.ai.HarshAiEngine
import com.example.ai.OpenAiEndpointConfig
import com.example.ai.PlannedAgentStep
import com.example.ai.PlannedAgentWorkflow
import com.example.ai.WebResearchService
import com.example.data.local.AgentTaskDao
import com.example.data.local.AiProviderOption
import com.example.data.local.LocalAgentTaskEntity
import com.example.data.local.LocalMemoryEntity
import com.example.data.local.LocalStudioArtifactEntity
import com.example.data.local.MemoryDao
import com.example.data.local.StudioArtifactDao
import com.example.data.remote.AgentTaskStatus
import com.example.data.remote.FirestoreRepository
import com.example.data.remote.MemoryCategory
import com.example.device.DeviceControlManager
import com.example.device.HarshNotificationListenerService
import com.example.studio.DocumentFormatType
import com.example.studio.DocumentStudioEngine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class StepExecutionState { PENDING, RUNNING, AWAITING_CONFIRMATION, COMPLETED, FAILED, SKIPPED }

data class AgentStepUi(
    val index: Int,
    val title: String,
    val tool: String,
    val input: String,
    val requiresConfirmation: Boolean,
    val state: StepExecutionState = StepExecutionState.PENDING,
    val output: String = ""
)

data class PendingConfirmationRequest(
    val taskId: String,
    val stepIndex: Int,
    val tool: String,
    val description: String
)

data class LiveAgentUiState(
    val activeTaskId: String? = null,
    val command: String = "",
    val intentSummary: String = "",
    val plannerSource: String = "",
    val missingInputPrompt: String = "",
    val status: AgentTaskStatus = AgentTaskStatus.QUEUED,
    val steps: List<AgentStepUi> = emptyList(),
    val pendingConfirmation: PendingConfirmationRequest? = null,
    val isPaused: Boolean = false,
    val lastArtifactFile: File? = null,
    val lastArtifactMime: String? = null,
    val errorMessage: String? = null,
    val queue: List<String> = emptyList(),
    val studioNavigationTarget: String? = null
)

private data class QueuedAgentRequest(
    val command: String,
    val prebuiltPlan: PlannedAgentWorkflow?,
    val onOutcome: ((AgentTaskStatus, String) -> Unit)?
)

class AutonomousAgentEngine(
    private val aiEngine: HarshAiEngine,
    private val webResearchService: WebResearchService,
    private val deviceControl: DeviceControlManager,
    private val documentStudio: DocumentStudioEngine,
    private val taskDao: AgentTaskDao,
    private val memoryDao: MemoryDao,
    private val artifactDao: StudioArtifactDao,
    private val firestoreRepository: FirestoreRepository
) {
    private val _state = MutableStateFlow(LiveAgentUiState())
    val state: StateFlow<LiveAgentUiState> = _state.asStateFlow()

    private var activeJob: Job? = null
    private var confirmationDeferred: CompletableDeferred<Boolean>? = null
    private val commandQueue = ArrayDeque<QueuedAgentRequest>()

    fun enqueueOrRun(
        command: String,
        isOnline: Boolean,
        scope: CoroutineScope,
        autoOfflineFallback: Boolean = true,
        selectedProvider: AiProviderOption = AiProviderOption.GEMINI_HYDROGEN,
        openAiConfig: OpenAiEndpointConfig = OpenAiEndpointConfig(),
        prebuiltPlan: PlannedAgentWorkflow? = null,
        onOutcome: ((AgentTaskStatus, String) -> Unit)? = null
    ) {
        val clean = command.trim()
        if (clean.isEmpty()) return
        val req = QueuedAgentRequest(clean, prebuiltPlan, onOutcome)
        if (activeJob?.isActive == true) {
            commandQueue.addLast(req)
            _state.value = _state.value.copy(queue = commandQueue.map { it.command })
            return
        }
        startExecution(req, isOnline, autoOfflineFallback, selectedProvider, openAiConfig, scope)
    }

    fun clearNavigationTarget() {
        _state.value = _state.value.copy(studioNavigationTarget = null)
    }

    fun pauseExecution() {
        _state.value = _state.value.copy(isPaused = true, status = AgentTaskStatus.PAUSED)
    }

    fun resumeExecution() {
        _state.value = _state.value.copy(isPaused = false, status = AgentTaskStatus.RUNNING)
    }

    fun respondToConfirmation(approved: Boolean) {
        confirmationDeferred?.complete(approved)
        confirmationDeferred = null
        _state.value = _state.value.copy(pendingConfirmation = null)
    }

    fun emergencyStop() {
        commandQueue.clear()
        confirmationDeferred?.complete(false)
        confirmationDeferred = null
        activeJob?.cancel()
        activeJob = null
        _state.value = _state.value.copy(
            status = AgentTaskStatus.CANCELLED,
            isPaused = false,
            pendingConfirmation = null,
            queue = emptyList(),
            errorMessage = "Stopped immediately by Emergency Stop."
        )
    }

    private fun startExecution(
        request: QueuedAgentRequest,
        isOnline: Boolean,
        autoOfflineFallback: Boolean,
        selectedProvider: AiProviderOption,
        openAiConfig: OpenAiEndpointConfig,
        scope: CoroutineScope
    ) {
        val command = request.command
        activeJob = scope.launch {
            val taskId = "task_${UUID.randomUUID().toString().replace("-", "").take(16)}"
            _state.value = LiveAgentUiState(
                activeTaskId = taskId,
                command = command,
                status = AgentTaskStatus.PLANNING,
                queue = commandQueue.map { it.command }
            )
            persistTask(taskId, command, AgentTaskStatus.PLANNING, "Planning steps...", "", emptyList(), isNew = true)

            val planRes = if (request.prebuiltPlan != null) {
                Result.success(request.prebuiltPlan)
            } else {
                aiEngine.planAutonomousWorkflow(
                    command = command,
                    isOnline = isOnline,
                    autoOfflineFallback = autoOfflineFallback,
                    selectedProvider = selectedProvider,
                    openAiConfig = openAiConfig
                )
            }

            val plan = planRes.getOrElse { err ->
                val msg = err.localizedMessage ?: "Failed to create execution plan."
                _state.value = _state.value.copy(
                    status = AgentTaskStatus.FAILED,
                    errorMessage = msg
                )
                persistTask(taskId, command, AgentTaskStatus.FAILED, "Planning failed", msg, emptyList(), isNew = false)
                request.onOutcome?.invoke(AgentTaskStatus.FAILED, msg)
                drainNext(isOnline, autoOfflineFallback, selectedProvider, openAiConfig, scope)
                return@launch
            }

            val uiSteps = plan.steps.mapIndexed { idx, step ->
                AgentStepUi(
                    index = idx,
                    title = step.title,
                    tool = step.tool,
                    input = step.input,
                    requiresConfirmation = step.requiresConfirmation || isSensitiveStep(step)
                )
            }.toMutableList()

            _state.value = _state.value.copy(
                intentSummary = plan.intentSummary,
                plannerSource = plan.plannerSource,
                missingInputPrompt = plan.missingInputQuestion,
                status = AgentTaskStatus.RUNNING,
                steps = uiSteps.toList()
            )
            persistTask(taskId, command, AgentTaskStatus.RUNNING, plan.intentSummary, "Executing ${uiSteps.size} steps...", uiSteps, isNew = false)

            var lastOutputText = ""
            var lastFile: File? = null
            var lastMime: String? = null
            var failedCount = 0
            var completedCount = 0
            var skippedCount = 0

            for (i in uiSteps.indices) {
                while (_state.value.isPaused) {
                    delay(250)
                }

                val step = uiSteps[i]
                if (step.requiresConfirmation) {
                    uiSteps[i] = step.copy(state = StepExecutionState.AWAITING_CONFIRMATION)
                    val deferred = CompletableDeferred<Boolean>()
                    confirmationDeferred = deferred
                    _state.value = _state.value.copy(
                        status = AgentTaskStatus.AWAITING_CONFIRMATION,
                        steps = uiSteps.toList(),
                        pendingConfirmation = PendingConfirmationRequest(
                            taskId = taskId,
                            stepIndex = i,
                            tool = step.tool,
                            description = "${step.title}\nAction: ${step.input}"
                        )
                    )
                    request.onOutcome?.invoke(
                        AgentTaskStatus.AWAITING_CONFIRMATION,
                        "Confirmation required before ${step.title}. Please tap Approve or Deny on screen."
                    )
                    val approved = deferred.await()
                    if (!approved) {
                        skippedCount++
                        uiSteps[i] = step.copy(
                            state = StepExecutionState.SKIPPED,
                            output = "Cancelled — denied by owner confirmation gate."
                        )
                        _state.value = _state.value.copy(
                            status = AgentTaskStatus.RUNNING,
                            steps = uiSteps.toList()
                        )
                        continue
                    }
                }

                uiSteps[i] = uiSteps[i].copy(state = StepExecutionState.RUNNING)
                _state.value = _state.value.copy(status = AgentTaskStatus.RUNNING, steps = uiSteps.toList())

                val exec = executeSingleTool(
                    step = PlannedAgentStep(step.title, step.tool, step.input, step.requiresConfirmation),
                    previousOutput = lastOutputText,
                    lastFile = lastFile,
                    lastMime = lastMime,
                    isOnline = isOnline,
                    autoOfflineFallback = autoOfflineFallback,
                    selectedProvider = selectedProvider,
                    openAiConfig = openAiConfig
                )

                if (exec.success) {
                    completedCount++
                    lastOutputText = exec.output
                    if (exec.file != null) {
                        lastFile = exec.file
                        lastMime = exec.mimeType
                    }
                    uiSteps[i] = uiSteps[i].copy(
                        state = StepExecutionState.COMPLETED,
                        output = exec.output
                    )
                    if (exec.navigateStudio != null) {
                        _state.value = _state.value.copy(studioNavigationTarget = exec.navigateStudio)
                    }
                } else {
                    failedCount++
                    uiSteps[i] = uiSteps[i].copy(
                        state = StepExecutionState.FAILED,
                        output = exec.output
                    )
                }

                _state.value = _state.value.copy(
                    steps = uiSteps.toList(),
                    lastArtifactFile = lastFile,
                    lastArtifactMime = lastMime
                )
            }

            // Never claim COMPLETED if any step failed or if all steps were denied/skipped
            val finalStatus = when {
                failedCount > 0 -> AgentTaskStatus.FAILED
                completedCount == 0 && skippedCount > 0 -> AgentTaskStatus.CANCELLED
                else -> AgentTaskStatus.COMPLETED
            }

            val failureNote = if (failedCount > 0) {
                uiSteps.filter { it.state == StepExecutionState.FAILED }
                    .joinToString("; ") { "${it.title}: ${it.output}" }
            } else null

            val summary = uiSteps.joinToString("\n") { s ->
                "[${s.state.name}] ${s.title}: ${s.output}"
            }
            _state.value = _state.value.copy(
                status = finalStatus,
                steps = uiSteps.toList(),
                lastArtifactFile = lastFile,
                lastArtifactMime = lastMime,
                errorMessage = failureNote
            )
            persistTask(taskId, command, finalStatus, plan.intentSummary, summary, uiSteps, isNew = false)

            val spokenSummary = when (finalStatus) {
                AgentTaskStatus.COMPLETED -> uiSteps.lastOrNull { it.state == StepExecutionState.COMPLETED }?.output
                    ?: "Action completed."
                AgentTaskStatus.CANCELLED -> "Action cancelled by confirmation gate."
                else -> failureNote ?: "Action could not be completed."
            }
            request.onOutcome?.invoke(finalStatus, spokenSummary)

            drainNext(isOnline, autoOfflineFallback, selectedProvider, openAiConfig, scope)
        }
    }

    private fun drainNext(
        isOnline: Boolean,
        autoOfflineFallback: Boolean,
        selectedProvider: AiProviderOption,
        openAiConfig: OpenAiEndpointConfig,
        scope: CoroutineScope
    ) {
        val next = commandQueue.removeFirstOrNull()
        _state.value = _state.value.copy(queue = commandQueue.map { it.command })
        if (next != null) {
            startExecution(next, isOnline, autoOfflineFallback, selectedProvider, openAiConfig, scope)
        }
    }

    private fun isSensitiveStep(step: PlannedAgentStep): Boolean {
        val tool = step.tool.uppercase()
        if (tool in setOf("MAKE_CALL", "COMPOSE_SMS", "DELETE_FILE", "PAYMENT")) return true
        val lower = "${step.title} ${step.input}".lowercase()
        return listOf("delete ", "remove file", "pay ", "payment", "upi", "transfer money").any { lower.contains(it) }
    }

    private data class ToolExecResult(
        val success: Boolean,
        val output: String,
        val file: File? = null,
        val mimeType: String? = null,
        val navigateStudio: String? = null
    )

    private suspend fun executeSingleTool(
        step: PlannedAgentStep,
        previousOutput: String,
        lastFile: File?,
        lastMime: String?,
        isOnline: Boolean,
        autoOfflineFallback: Boolean,
        selectedProvider: AiProviderOption,
        openAiConfig: OpenAiEndpointConfig
    ): ToolExecResult {
        val input = step.input.trim()
        return when (step.tool.uppercase()) {
            "WEB_SEARCH" -> {
                if (!isOnline) {
                    return ToolExecResult(false, "Live web search requires an internet connection.")
                }
                val res = webResearchService.searchWeb(input, maxResults = 4)
                res.fold(
                    onSuccess = { list ->
                        if (list.isEmpty()) ToolExecResult(false, "No live search results found for '$input'.")
                        else ToolExecResult(
                            true,
                            list.joinToString("\n") { "• ${it.title}: ${it.snippet}" }
                        )
                    },
                    onFailure = { ToolExecResult(false, "Web search failed: ${it.localizedMessage}") }
                )
            }
            "AI_GENERATE" -> {
                val prompt = if (previousOutput.isNotBlank()) {
                    "Context:\n$previousOutput\n\nTask:\n$input"
                } else input
                val res = aiEngine.generateQuickText(prompt, isOnline, autoOfflineFallback, selectedProvider, openAiConfig)
                res.fold(
                    onSuccess = { ToolExecResult(true, it) },
                    onFailure = { ToolExecResult(false, "AI generation failed: ${it.localizedMessage}") }
                )
            }
            "CREATE_WEBSITE" -> {
                val prompt = """
You are an expert senior frontend engineer and visual web designer.
Create a complete, polished, production-quality, mobile-first website for this request:
$input

Requirements:
- Return ONLY a complete HTML document beginning with <!doctype html>; no markdown fences or explanation.
- Put all CSS and JavaScript inside this single HTML file. No build step and no external dependencies required.
- Responsive layout, accessible semantic HTML, polished typography, deliberate color palette, subtle animations, working navigation and buttons.
- Include meaningful content based on the user's request. Do not leave placeholder sections or TODOs.
- Make every visible interactive control work.
- Keep code robust on Android Chrome and desktop browsers.
""".trimIndent()
                val generated = aiEngine.generateQuickText(
                    prompt = if (previousOutput.isNotBlank()) "$prompt\n\nAdditional context:\n$previousOutput" else prompt,
                    isOnline = isOnline,
                    autoOfflineFallback = autoOfflineFallback,
                    selectedProvider = selectedProvider,
                    openAiConfig = openAiConfig
                )
                generated.fold(
                    onSuccess = { html ->
                        val title = step.title.ifBlank { "Harsh AI Website" }
                        documentStudio.createWebsiteHtml(title, html).fold(
                            onSuccess = { file ->
                                artifactDao.insertArtifact(
                                    LocalStudioArtifactEntity(
                                        title = file.name,
                                        studioType = "WEBSITE",
                                        mimeType = "text/html",
                                        filePath = file.absolutePath
                                    )
                                )
                                ToolExecResult(
                                    true,
                                    "Website generated and saved successfully: ${file.name}. Share/open the HTML file to preview it. Public hosting is not configured yet.",
                                    file = file,
                                    mimeType = "text/html"
                                )
                            },
                            onFailure = { ToolExecResult(false, "Website file creation failed: ${it.localizedMessage}") }
                        )
                    },
                    onFailure = { ToolExecResult(false, "Website generation failed: ${it.localizedMessage}") }
                )
            }
            "CREATE_WEDDING_INVITE" -> generateDocStep(
                DocumentFormatType.WEDDING_CARD,
                "Wedding Invitation",
                "Write warm traditional Indian wedding invitation text (include bride/groom ceremony, date/time, venue, RSVP) for: $input",
                previousOutput,
                isOnline,
                autoOfflineFallback,
                selectedProvider,
                openAiConfig
            )
            "CREATE_INVOICE" -> generateDocStep(
                DocumentFormatType.INVOICE,
                "Invoice",
                "Create itemized invoice rows (Format each line as 'Item Name: Amount') for: $input",
                previousOutput,
                isOnline,
                autoOfflineFallback,
                selectedProvider,
                openAiConfig
            )
            "CREATE_PDF" -> generateDocStep(DocumentFormatType.PDF, step.title, input, previousOutput, isOnline, autoOfflineFallback, selectedProvider, openAiConfig)
            "CREATE_WORD_DOC" -> generateDocStep(DocumentFormatType.WORD_DOCX, step.title, input, previousOutput, isOnline, autoOfflineFallback, selectedProvider, openAiConfig)
            "CREATE_EXCEL_SHEET" -> generateDocStep(
                DocumentFormatType.EXCEL_XLSX,
                step.title,
                "Format as CSV rows (comma separated header and rows) for: $input",
                previousOutput,
                isOnline,
                autoOfflineFallback,
                selectedProvider,
                openAiConfig
            )
            "CREATE_PPT_DECK" -> generateDocStep(DocumentFormatType.PPT_PPTX, step.title, input, previousOutput, isOnline, autoOfflineFallback, selectedProvider, openAiConfig)
            "CREATE_POSTER" -> generateDocStep(DocumentFormatType.POSTER_PNG, step.title, input, previousOutput, isOnline, autoOfflineFallback, selectedProvider, openAiConfig)
            "CREATE_LOGO" -> generateDocStep(DocumentFormatType.LOGO_PNG, step.title, input, previousOutput, isOnline, autoOfflineFallback, selectedProvider, openAiConfig)
            "CREATE_THUMBNAIL" -> generateDocStep(DocumentFormatType.YOUTUBE_THUMBNAIL, step.title, input, previousOutput, isOnline, autoOfflineFallback, selectedProvider, openAiConfig)
            "OPEN_APP", "SET_ALARM", "SET_TIMER", "SET_REMINDER",
            "VOLUME_CONTROL", "MEDIA_CONTROL", "OPEN_WIFI_SETTINGS",
            "OPEN_BLUETOOTH_SETTINGS", "MAKE_CALL", "COMPOSE_SMS",
            "READ_NOTIFICATIONS" -> ToolExecResult(
                false,
                "Phone control is disabled in Harsh AI. This app can only perform tasks inside Harsh AI and its separate cloud tools."
            )
            "SAVE_MEMORY" -> {
                val title = step.title.take(80).ifBlank { "Saved Note" }
                val memRes = firestoreRepository.addMemory(
                    title = title,
                    content = input.ifBlank { previousOutput },
                    category = MemoryCategory.TASK,
                    pinned = false
                )
                val id = memRes.getOrNull() ?: "mem_${System.currentTimeMillis()}"
                memoryDao.upsertMemory(
                    LocalMemoryEntity(
                        id = id,
                        title = title,
                        content = input.ifBlank { previousOutput },
                        category = MemoryCategory.TASK.name,
                        pinned = false
                    )
                )
                ToolExecResult(true, "Saved to Personal Memory (ID: $id).")
            }
            "READ_NOTIFICATIONS" -> {
                val notes = HarshNotificationListenerService.notifications.value
                if (!HarshNotificationListenerService.isConnected.value) {
                    ToolExecResult(false, "Notification Access is disabled. Enable it in Device Control to read notifications.")
                } else if (notes.isEmpty()) {
                    ToolExecResult(true, "No active notifications right now.")
                } else {
                    ToolExecResult(true, notes.take(6).joinToString("\n") { "• ${it.title}: ${it.text}" })
                }
            }
            "OPEN_PHOTO_STUDIO" -> ToolExecResult(
                true,
                "Opened Photo Studio for your request ($input). Pick or capture a photo to edit and export.",
                navigateStudio = "photo_studio"
            )
            "OPEN_VIDEO_STUDIO" -> ToolExecResult(
                true,
                "Opened Video Studio for your request ($input). Pick clips to apply edits and export MP4.",
                navigateStudio = "video_studio"
            )
            "OPEN_DOCUMENT_STUDIO" -> ToolExecResult(
                true,
                "Opened Document Studio for your request ($input).",
                navigateStudio = "document_studio"
            )
            "SHARE_LAST_FILE" -> {
                if (lastFile != null && lastMime != null) {
                    val shared = deviceControl.shareFile(lastFile, lastMime)
                    ToolExecResult(shared, if (shared) "Opened Android Share Sheet for ${lastFile.name}." else "Could not share file.")
                } else {
                    ToolExecResult(false, "No generated file available to share yet.")
                }
            }
            else -> ToolExecResult(false, "Tool '${step.tool}' is not supported on this device.")
        }
    }

    private suspend fun generateDocStep(
        format: DocumentFormatType,
        title: String,
        prompt: String,
        previousOutput: String,
        isOnline: Boolean,
        autoOfflineFallback: Boolean,
        selectedProvider: AiProviderOption,
        openAiConfig: OpenAiEndpointConfig
    ): ToolExecResult {
        var aiNote = ""
        val draftContent = if (isOnline && selectedProvider != AiProviderOption.OFFLINE_LOCAL) {
            val res = aiEngine.generateQuickText(
                prompt = if (previousOutput.isNotBlank()) "$prompt\n\nContext:\n$previousOutput" else prompt,
                isOnline = true,
                autoOfflineFallback = autoOfflineFallback,
                selectedProvider = selectedProvider,
                openAiConfig = openAiConfig
            )
            res.fold(
                onSuccess = { it },
                onFailure = { err ->
                    aiNote = " (Local document created without cloud copywriting: ${err.localizedMessage})"
                    if (previousOutput.isNotBlank()) "$prompt\n\n$previousOutput" else prompt
                }
            )
        } else {
            aiNote = " (Created locally in Offline mode)"
            if (previousOutput.isNotBlank()) "$prompt\n\n$previousOutput" else prompt
        }
        val docRes = documentStudio.createDocument(format, title, draftContent)
        return docRes.fold(
            onSuccess = { doc ->
                artifactDao.insertArtifact(
                    LocalStudioArtifactEntity(
                        title = doc.title,
                        studioType = "DOCUMENT",
                        mimeType = doc.format.mimeType,
                        filePath = doc.file.absolutePath
                    )
                )
                ToolExecResult(
                    success = true,
                    output = "${doc.previewSummary}$aiNote\nPath: ${doc.file.name}",
                    file = doc.file,
                    mimeType = doc.format.mimeType
                )
            },
            onFailure = { ToolExecResult(false, "Document creation failed: ${it.localizedMessage}") }
        )
    }

    private suspend fun persistTask(
        taskId: String,
        command: String,
        status: AgentTaskStatus,
        planSummary: String,
        outputSummary: String,
        steps: List<AgentStepUi>,
        isNew: Boolean
    ) {
        val completed = steps.count { it.state == StepExecutionState.COMPLETED }
        val stepsArr = JSONArray().apply {
            steps.forEach { s ->
                put(
                    JSONObject()
                        .put("title", s.title)
                        .put("tool", s.tool)
                        .put("state", s.state.name)
                        .put("output", s.output)
                )
            }
        }
        taskDao.upsertTask(
            LocalAgentTaskEntity(
                id = taskId,
                command = command,
                status = status.name,
                planJson = stepsArr.toString(),
                outputSummary = outputSummary,
                stepCount = steps.size,
                completedSteps = completed,
                updatedAt = System.currentTimeMillis()
            )
        )
        if (isNew) {
            firestoreRepository.createAgentTask(
                taskId = taskId,
                command = command,
                status = status,
                planSummary = planSummary,
                outputSummary = outputSummary,
                stepCount = steps.size,
                completedSteps = completed
            )
        } else {
            firestoreRepository.updateAgentTask(
                taskId = taskId,
                status = status,
                planSummary = planSummary,
                outputSummary = outputSummary,
                stepCount = steps.size,
                completedSteps = completed
            )
        }
    }
}
