package com.example.ai

import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import com.example.core.FirebaseConfigStatus
import com.example.data.local.AiProviderOption
import com.example.data.local.HarshSettings
import com.example.data.local.LocalMemoryEntity
import com.example.data.local.LocalMessageEntity
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

private const val AI_TAG = "HarshAiEngine"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val IMAGE_TIMEOUT_MS = 60_000L

private val TRANSIENT_HTTP_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_PHRASES = listOf(
    "unavailable", "overloaded", "high demand", "resource exhausted",
    "resource_exhausted", "quota", "rate limit", "too many requests", "deadline exceeded"
)

class FirebaseNotConfiguredException(
    message: String = "Firebase is not configured in this APK for package '${FirebaseConfigStatus.EXPECTED_PACKAGE_NAME}'. Add app/google-services.json (or GOOGLE_SERVICES_JSON_BASE64 secret in GitHub Actions) for Gemini AI, or switch to On-Device Offline Mode / OpenAI-Compatible API in Settings."
) : IllegalStateException(message)

class OfflineUnavailableException(
    message: String = "No internet connection and Auto Offline Fallback is disabled. Reconnect to the internet or enable Auto Offline Fallback in Settings."
) : IllegalStateException(message)

data class OpenAiEndpointConfig(
    val baseUrl: String = "https://api.openai.com/v1/",
    val modelName: String = "gpt-4o-mini",
    val apiKey: String = ""
)

data class ChatStreamChunk(
    val text: String,
    val providerName: String,
    val isOffline: Boolean,
    val usedFallbackModel: Boolean = false
)

data class PlannedAgentStep(
    val title: String,
    val tool: String,
    val input: String,
    val requiresConfirmation: Boolean
)

data class PlannedAgentWorkflow(
    val intentSummary: String,
    val missingInputQuestion: String,
    val steps: List<PlannedAgentStep>,
    val plannerSource: String = "Gemini 4 Hydrogen",
    val isOfflinePlan: Boolean = false
)

data class VideoEditCommandPlan(
    val startSec: Float,
    val endSec: Float,
    val speed: Float,
    val filterPreset: String,
    val aspectPreset: String,
    val subtitleLanguage: String,
    val subtitleOverlayText: String,
    val summary: String,
    val isOfflineParsed: Boolean = false
)

class HarshAiEngine(
    private val webResearchService: WebResearchService = WebResearchService(),
    private val offlineEngine: OfflineAssistantEngine = OfflineAssistantEngine(),
    private val firebaseReadyProvider: () -> Boolean = { FirebaseConfigStatus.isFirebaseReadyNow() },
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()
) {
    fun isFirebaseConfigured(): Boolean = firebaseReadyProvider()

    private fun requireFirebaseConfigured() {
        if (!firebaseReadyProvider()) {
            throw FirebaseNotConfiguredException()
        }
    }

    // --- Lazy Gemini Models via Firebase AI Logic ---
    private fun buildTextModel(
        modelName: String,
        level: ThinkingLevel,
        systemPrompt: String
    ): GenerativeModel = Firebase.ai.generativeModel(
        modelName = modelName,
        systemInstruction = content { text(systemPrompt) },
        generationConfig = generationConfig {
            thinkingConfig = thinkingConfig {
                thinkingLevel = level
            }
        }
    )

    private val plannerSchema: Schema by lazy {
        Schema.obj(
            properties = mapOf(
                "intentSummary" to Schema.string(description = "Brief summary of user intent in user's language"),
                "missingInputQuestion" to Schema.string(description = "Empty string if all inputs present, otherwise short question for missing input"),
                "steps" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "title" to Schema.string(description = "Short human-readable step title"),
                            "tool" to Schema.enumeration(
                                values = listOf(
                                    "WEB_SEARCH",
                                    "AI_GENERATE",
                                    "CREATE_WEBSITE",\n                                    "CREATE_PDF",
                                    "CREATE_WEDDING_INVITE",
                                    "CREATE_INVOICE",
                                    "CREATE_WORD_DOC",
                                    "CREATE_EXCEL_SHEET",
                                    "CREATE_PPT_DECK",
                                    "CREATE_POSTER",
                                    "CREATE_LOGO",
                                    "CREATE_THUMBNAIL",
                                    "OPEN_APP",
                                    "SET_ALARM",
                                    "SET_TIMER",
                                    "SET_REMINDER",
                                    "VOLUME_CONTROL",
                                    "MEDIA_CONTROL",
                                    "OPEN_WIFI_SETTINGS",
                                    "OPEN_BLUETOOTH_SETTINGS",
                                    "COMPOSE_SMS",
                                    "MAKE_CALL",
                                    "SAVE_MEMORY",
                                    "READ_NOTIFICATIONS",
                                    "OPEN_PHOTO_STUDIO",
                                    "OPEN_VIDEO_STUDIO",
                                    "OPEN_DOCUMENT_STUDIO",
                                    "SHARE_LAST_FILE"
                                ),
                                description = "Supported executable tool identifier"
                            ),
                            "input" to Schema.string(description = "Exact parameters or content for this tool"),
                            "requiresConfirmation" to Schema.boolean(description = "True for calls, SMS, deletions, or payments")
                        )
                    ),
                    description = "Ordered list of executable tool steps (1 to 8 steps)"
                )
            )
        )
    }

    private fun buildPlannerModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            systemInstruction = content { text(PLANNER_SYSTEM_PROMPT) },
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = plannerSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            }
        )

    private val primaryPlannerModel by lazy {
        buildPlannerModel("gemini-4-hydrogen", ThinkingLevel.LOW)
    }

    private val fallbackPlannerModel by lazy {
        buildPlannerModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL)
    }

    private val videoCommandSchema: Schema by lazy {
        Schema.obj(
            properties = mapOf(
                "startSec" to Schema.double(description = "Trim start in seconds (>= 0)"),
                "endSec" to Schema.double(description = "Trim end in seconds (0 means full video, 30 for 30s reel)"),
                "speed" to Schema.double(description = "Playback speed multiplier: 0.5 for slow-mo, 1.0 normal, 1.5/2.0 fast"),
                "filterPreset" to Schema.enumeration(
                    values = listOf("NONE", "CINEMATIC", "VIVID", "NOIR", "WARM_GOLD"),
                    description = "Visual grade preset"
                ),
                "aspectPreset" to Schema.enumeration(
                    values = listOf("ORIGINAL", "REEL_9_16", "SQUARE_1_1", "LANDSCAPE_16_9"),
                    description = "Output aspect ratio preset"
                ),
                "subtitleLanguage" to Schema.enumeration(
                    values = listOf("NONE", "HINDI", "ENGLISH"),
                    description = "Subtitle overlay language"
                ),
                "subtitleOverlayText" to Schema.string(description = "Caption/subtitle line to burn into the video in requested language"),
                "summary" to Schema.string(description = "Short confirmation of applied edits in user language")
            )
        )
    }

    private val primaryVideoModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = videoCommandSchema
                maxOutputTokens = 2048
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.LOW }
            }
        )
    }

    private val fallbackVideoModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = videoCommandSchema
                maxOutputTokens = 2048
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
            }
        )
    }

    private val imageEditModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-nano-banana-2.1",
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
            }
        )
    }

    private fun isTransientFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || NON_TRANSIENT_HTTP_REGEX.containsMatchIn(msg)) return false
            return TRANSIENT_HTTP_REGEX.containsMatchIn(msg) || TRANSIENT_PHRASES.any { it in msg }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): Pair<T, Boolean> {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) } to false
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            safeLogW("Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; failing over", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFailure(e)) throw e
            safeLogW("Primary model transient failure; failing over", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) } to true
    }

    fun buildSystemPrompt(settings: HarshSettings, memories: List<LocalMemoryEntity>): String {
        val memoryContext = memories
            .sortedByDescending { it.pinned }
            .take(12)
            .joinToString("\n") { "- [${it.category}] ${it.title}: ${it.content}" }

        return buildString {
            appendLine("You are HARSH AI — the owner's personal autonomous Android AI assistant.")
            appendLine("Fluent in Hindi (Devanagari), Hinglish (Roman Hindi + English), and English.")
            appendLine("Preferred response language style: ${settings.preferredLanguage}. Mirror the user's language naturally.")
            appendLine("Be actionable, accurate, concise, and helpful across coding, math, translation, planning, creative studio tasks, and Android guidance.")
            appendLine("Never fabricate completed device actions; be transparent about what was executed vs what requires owner action.")
            if (memoryContext.isNotBlank()) {
                appendLine("\nOwner's Saved Personal Memory:")
                appendLine(memoryContext)
            }
        }
    }

    /**
     * Tests an OpenAI-compatible API endpoint live from Settings and returns latency + short reply or exact error.
     */
    suspend fun testOpenAiConnection(config: OpenAiEndpointConfig): Result<String> = withContext(Dispatchers.IO) {
        try {
            validateOpenAiConfig(config)
            val start = System.currentTimeMillis()
            val reply = executeOpenAiUnary(
                config = config,
                systemPrompt = "You are a connectivity test responder. Reply with 'OK' and nothing else.",
                userPrompt = "Reply OK",
                maxTokens = 24
            )
            val elapsedMs = (System.currentTimeMillis() - start).coerceAtLeast(1L)
            Result.success("Connected to ${config.modelName} (${elapsedMs}ms): ${reply.take(80)}")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            safeLogE("OpenAI-compatible connection test failed", e)
            Result.failure(IllegalStateException(formatAiError(e), e))
        }
    }

    /**
     * Streams AI chat responses across Gemini (Firebase AI Logic), OpenAI-compatible API,
     * or On-Device Offline Engine.
     *
     * Strict routing guarantees:
     * - Offline mode ONLY activates when explicitly selected OR (!isOnline && autoOfflineFallback).
     * - Missing Firebase config NEVER silently falls back to offline mode; throws FirebaseNotConfiguredException.
     * - OpenAI-Compatible mode connects directly without requiring Firebase.
     * - Every emitted ChatStreamChunk carries the truthful providerName and isOffline flag.
     */
    fun streamChatResponse(
        prompt: String,
        history: List<LocalMessageEntity>,
        memories: List<LocalMemoryEntity>,
        settings: HarshSettings,
        isOnline: Boolean,
        customApiKey: String,
        attachedImage: Bitmap? = null,
        attachedPdfBytes: ByteArray? = null,
        attachedDocText: String? = null,
        useWebResearch: Boolean = false
    ): Flow<ChatStreamChunk> = flow {
        // 1. Explicit Offline Mode selected by user
        if (settings.selectedProvider == AiProviderOption.OFFLINE_LOCAL) {
            emit(
                ChatStreamChunk(
                    text = offlineEngine.respond(prompt, memories, settings.preferredLanguage),
                    providerName = AiProviderOption.OFFLINE_LOCAL.displayName,
                    isOffline = true
                )
            )
            return@flow
        }

        // 2. Genuine offline state handling
        val openAiConfig = OpenAiEndpointConfig(
            baseUrl = settings.customBaseUrl,
            modelName = settings.customModelName,
            apiKey = customApiKey
        )
        val allowLocalLanOffline = settings.selectedProvider == AiProviderOption.OPENAI_COMPATIBLE &&
            isLocalEndpoint(openAiConfig.baseUrl)

        if (!isOnline && !allowLocalLanOffline) {
            if (settings.autoOfflineFallback) {
                emit(
                    ChatStreamChunk(
                        text = offlineEngine.respond(prompt, memories, settings.preferredLanguage),
                        providerName = "On-Device Offline Engine (Auto Fallback)",
                        isOffline = true
                    )
                )
                return@flow
            } else {
                throw OfflineUnavailableException()
            }
        }

        // 3. Optional Live Web Research enrichment
        var enrichedPrompt = prompt
        if (useWebResearch && settings.webResearchEnabled && isOnline) {
            val searchRes = webResearchService.searchWeb(prompt, maxResults = 4).getOrNull().orEmpty()
            if (searchRes.isNotEmpty()) {
                val contextBlock = searchRes.joinToString("\n") { item ->
                    "• ${item.title}: ${item.snippet} (${item.url})"
                }
                enrichedPrompt = """Live Web Research Context:
$contextBlock

User Question:
$prompt

Synthesize an accurate answer grounded in the live sources above and cite URLs where helpful."""
            }
        }
        if (!attachedDocText.isNullOrBlank()) {
            enrichedPrompt = """Attached Document Content:
${attachedDocText.take(12000)}

User Request:
$enrichedPrompt"""
        }

        val systemPrompt = buildSystemPrompt(settings, memories)

        // 4. OpenAI-Compatible Provider streaming (works completely independently of Firebase)
        if (settings.selectedProvider == AiProviderOption.OPENAI_COMPATIBLE) {
            validateOpenAiConfig(openAiConfig)
            val providerTitle = "OpenAI-Compatible (${openAiConfig.modelName})"
            streamOpenAiCompatible(
                config = openAiConfig,
                systemPrompt = systemPrompt,
                history = history,
                userPrompt = enrichedPrompt,
                attachedImage = attachedImage
            ).collect { chunk ->
                emit(ChatStreamChunk(text = chunk, providerName = providerTitle, isOffline = false))
            }
            return@flow
        }

        // 5. Gemini via Firebase AI Logic (NEVER silently switch to offline if Firebase config is missing)
        requireFirebaseConfigured()

        val primaryModelName = settings.selectedProvider.modelId
        val primaryLevel = thinkingLevelFor(settings.selectedProvider)
        val primaryModel = buildTextModel(primaryModelName, primaryLevel, systemPrompt)
        val fallbackModel = buildTextModel(
            AiProviderOption.GEMINI_FLASH_LITE.modelId,
            ThinkingLevel.MINIMAL,
            systemPrompt
        )

        val chatHistory: List<Content> = history.takeLast(12).mapNotNull { msg ->
            if (msg.content.isBlank()) null
            else content(role = if (msg.role == "user") "user" else "model") {
                text(msg.content)
            }
        }

        val hasMultimodal = attachedImage != null || (attachedPdfBytes != null && attachedPdfBytes.isNotEmpty())
        val multimodalContent = if (hasMultimodal) {
            content("user") {
                if (attachedImage != null) image(attachedImage)
                if (attachedPdfBytes != null && attachedPdfBytes.size < 18 * 1024 * 1024) {
                    inlineData(attachedPdfBytes, "application/pdf")
                }
                text(enrichedPrompt)
            }
        } else null

        val accumulated = StringBuilder()
        var succeeded = false
        try {
            withTimeout(PRIMARY_TIMEOUT_MS) {
                val stream = if (multimodalContent != null) {
                    primaryModel.generateContentStream(multimodalContent)
                } else {
                    primaryModel.startChat(history = chatHistory).sendMessageStream(enrichedPrompt)
                }
                stream.collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        accumulated.append(delta)
                        emit(
                            ChatStreamChunk(
                                text = accumulated.toString(),
                                providerName = settings.selectedProvider.displayName,
                                isOffline = false,
                                usedFallbackModel = false
                            )
                        )
                    }
                }
                succeeded = true
            }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            if (primaryModelName == AiProviderOption.GEMINI_FLASH_LITE.modelId) {
                throw IllegalStateException(formatAiError(e), e)
            }
            safeLogW("Primary stream timed out; failing over to gemini-3.5-flash-lite", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFailure(e) || primaryModelName == AiProviderOption.GEMINI_FLASH_LITE.modelId) {
                safeLogE("Gemini stream failed (non-transient)", e)
                throw IllegalStateException(formatAiError(e), e)
            }
            safeLogW("Primary stream transient error; failing over to gemini-3.5-flash-lite", e)
        }

        if (!succeeded) {
            accumulated.clear()
            try {
                withTimeout(FALLBACK_TIMEOUT_MS) {
                    val stream = if (multimodalContent != null) {
                        fallbackModel.generateContentStream(multimodalContent)
                    } else {
                        fallbackModel.startChat(history = chatHistory).sendMessageStream(enrichedPrompt)
                    }
                    stream.collect { chunk ->
                        val delta = chunk.text
                        if (!delta.isNullOrEmpty()) {
                            accumulated.append(delta)
                            emit(
                                ChatStreamChunk(
                                    text = accumulated.toString(),
                                    providerName = "${AiProviderOption.GEMINI_FLASH_LITE.displayName} (Failover)",
                                    isOffline = false,
                                    usedFallbackModel = true
                                )
                            )
                        }
                    }
                }
            } catch (e: CancellationException) {
                if (e is TimeoutCancellationException) {
                    throw IllegalStateException(formatAiError(e), e)
                }
                throw e
            } catch (e: Exception) {
                safeLogE("Gemini fallback stream failed", e)
                throw IllegalStateException(formatAiError(e), e)
            }
        }

        if (accumulated.isBlank()) {
            throw IllegalStateException("Gemini returned an empty response. Please try again.")
        }
    }.flowOn(Dispatchers.IO)

    private fun validateOpenAiConfig(config: OpenAiEndpointConfig) {
        val url = resolveChatCompletionsUrl(config.baseUrl)
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            throw IllegalStateException("Invalid OpenAI-compatible Base URL. Must start with https:// or http:// (e.g. https://api.openai.com/v1/).")
        }
        if (config.modelName.isBlank()) {
            throw IllegalStateException("OpenAI-compatible Model ID cannot be empty (e.g. gpt-4o-mini or llama-3.3-70b-versatile).")
        }
        if (config.apiKey.isBlank() && !isLocalEndpoint(config.baseUrl)) {
            throw IllegalStateException("OpenAI-compatible API key is missing. Add your API key in Settings (local Ollama URLs do not require a key).")
        }
    }

    private fun streamOpenAiCompatible(
        config: OpenAiEndpointConfig,
        systemPrompt: String,
        history: List<LocalMessageEntity>,
        userPrompt: String,
        attachedImage: Bitmap? = null
    ): Flow<String> = flow {
        val url = resolveChatCompletionsUrl(config.baseUrl)
        val messagesJson = JSONArray().apply {
            put(JSONObject().put("role", "system").put("content", systemPrompt))
            history.takeLast(10).forEach { msg ->
                if (msg.content.isNotBlank()) {
                    put(
                        JSONObject()
                            .put("role", if (msg.role == "user") "user" else "assistant")
                            .put("content", msg.content)
                    )
                }
            }
            if (attachedImage != null) {
                val baos = ByteArrayOutputStream()
                attachedImage.compress(Bitmap.CompressFormat.JPEG, 82, baos)
                val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
                val parts = JSONArray()
                    .put(JSONObject().put("type", "text").put("text", userPrompt))
                    .put(
                        JSONObject()
                            .put("type", "image_url")
                            .put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$b64"))
                    )
                put(JSONObject().put("role", "user").put("content", parts))
            } else {
                put(JSONObject().put("role", "user").put("content", userPrompt))
            }
        }
        val payload = JSONObject()
            .put("model", config.modelName.trim())
            .put("stream", true)
            .put("messages", messagesJson)

        val reqBuilder = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .header("Accept", "text/event-stream, application/json")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
        if (config.apiKey.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer ${config.apiKey.trim()}")
        }

        httpClient.newCall(reqBuilder.build()).execute().use { response ->
            if (!response.isSuccessful) {
                val errBody = response.body?.string().orEmpty().take(350)
                throw IllegalStateException("OpenAI-compatible API error (HTTP ${response.code}): ${extractApiErrorDetail(errBody)}")
            }
            val body = response.body ?: throw IllegalStateException("Empty response body from provider.")
            val contentType = response.header("Content-Type").orEmpty().lowercase()

            // Support endpoints that return standard non-streaming JSON even when stream=true
            if (contentType.contains("application/json")) {
                val raw = body.string()
                val text = extractOpenAiMessageText(raw)
                if (text.isBlank()) {
                    throw IllegalStateException("Provider returned empty completion.")
                }
                emit(text)
                return@use
            }

            val reader = BufferedReader(InputStreamReader(body.byteStream()))
            val accumulated = StringBuilder()
            val rawLines = StringBuilder()
            var line: String?
            while (reader.readLine().also { line = it } != null) {
                val trimmed = line!!.trim()
                if (trimmed.isEmpty()) continue
                if (!trimmed.startsWith("data:")) {
                    if (rawLines.length < 16_000) rawLines.append(trimmed)
                    continue
                }
                val data = trimmed.removePrefix("data:").trim()
                if (data == "[DONE]") break
                try {
                    val obj = JSONObject(data)
                    val choice = obj.optJSONArray("choices")?.optJSONObject(0)
                    val delta = choice?.optJSONObject("delta")?.optString("content").orEmpty()
                        .ifEmpty { choice?.optJSONObject("message")?.optString("content").orEmpty() }
                    if (delta.isNotEmpty()) {
                        accumulated.append(delta)
                        emit(accumulated.toString())
                    }
                } catch (_: Exception) {
                }
            }
            // Fallback if server ignored SSE prefix and emitted plain JSON body
            if (accumulated.isEmpty() && rawLines.isNotEmpty()) {
                val parsed = extractOpenAiMessageText(rawLines.toString())
                if (parsed.isNotBlank()) {
                    accumulated.append(parsed)
                    emit(parsed)
                }
            }
            if (accumulated.isEmpty()) {
                throw IllegalStateException("Provider returned empty completion.")
            }
        }
    }

    private fun executeOpenAiUnary(
        config: OpenAiEndpointConfig,
        systemPrompt: String,
        userPrompt: String,
        maxTokens: Int = 1500
    ): String {
        val url = resolveChatCompletionsUrl(config.baseUrl)
        val messagesJson = JSONArray()
            .put(JSONObject().put("role", "system").put("content", systemPrompt))
            .put(JSONObject().put("role", "user").put("content", userPrompt))
        val payload = JSONObject()
            .put("model", config.modelName.trim())
            .put("stream", false)
            .put("max_tokens", maxTokens)
            .put("messages", messagesJson)

        val reqBuilder = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
        if (config.apiKey.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer ${config.apiKey.trim()}")
        }

        httpClient.newCall(reqBuilder.build()).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IllegalStateException("OpenAI-compatible API error (HTTP ${response.code}): ${extractApiErrorDetail(raw.take(350))}")
            }
            val text = extractOpenAiMessageText(raw)
            if (text.isBlank()) throw IllegalStateException("OpenAI-compatible provider returned empty output.")
            return text
        }
    }

    /**
     * Structured JSON autonomous agent planning via Gemini, OpenAI-Compatible API, or On-Device Offline Planner.
     * Uses offline deterministic planner ONLY when offline with auto-fallback or explicit Offline mode.
     * When online with Gemini selected and Firebase config missing, returns Result.failure(FirebaseNotConfiguredException).
     */
    suspend fun planAutonomousWorkflow(
        command: String,
        isOnline: Boolean,
        autoOfflineFallback: Boolean = true,
        selectedProvider: AiProviderOption = AiProviderOption.GEMINI_HYDROGEN,
        openAiConfig: OpenAiEndpointConfig = OpenAiEndpointConfig()
    ): Result<PlannedAgentWorkflow> = withContext(Dispatchers.IO) {
        if (selectedProvider == AiProviderOption.OFFLINE_LOCAL) {
            return@withContext Result.success(buildOfflineWorkflowPlan(command))
        }
        val allowLocalLan = selectedProvider == AiProviderOption.OPENAI_COMPATIBLE &&
            isLocalEndpoint(openAiConfig.baseUrl)
        if (!isOnline && !allowLocalLan) {
            return@withContext if (autoOfflineFallback) {
                Result.success(buildOfflineWorkflowPlan(command))
            } else {
                Result.failure(OfflineUnavailableException())
            }
        }
        if (selectedProvider == AiProviderOption.OPENAI_COMPATIBLE) {
            return@withContext try {
                validateOpenAiConfig(openAiConfig)
                val prompt = """Return ONLY valid JSON (no markdown fences) matching:
{"intentSummary":"...","missingInputQuestion":"","steps":[{"title":"...","tool":"TOOL_NAME","input":"...","requiresConfirmation":false}]}
Supported tools: WEB_SEARCH, AI_GENERATE, CREATE_WEBSITE, CREATE_PDF, CREATE_WEDDING_INVITE, CREATE_INVOICE, CREATE_WORD_DOC, CREATE_EXCEL_SHEET, CREATE_PPT_DECK, CREATE_POSTER, CREATE_LOGO, CREATE_THUMBNAIL, OPEN_APP, SET_ALARM, SET_TIMER, SET_REMINDER, VOLUME_CONTROL, MEDIA_CONTROL, OPEN_WIFI_SETTINGS, OPEN_BLUETOOTH_SETTINGS, COMPOSE_SMS, MAKE_CALL, SAVE_MEMORY, READ_NOTIFICATIONS, OPEN_PHOTO_STUDIO, OPEN_VIDEO_STUDIO, OPEN_DOCUMENT_STUDIO, SHARE_LAST_FILE.
User command: "$command""""
                val raw = withTimeout(FALLBACK_TIMEOUT_MS) {
                    executeOpenAiUnary(openAiConfig, PLANNER_SYSTEM_PROMPT, prompt, maxTokens = 1400)
                }
                parsePlannerJson(
                    jsonString = extractJsonObject(raw),
                    command = command,
                    plannerSource = "OpenAI-Compatible (${openAiConfig.modelName})"
                )
            } catch (e: CancellationException) {
                if (e is TimeoutCancellationException) Result.failure(IllegalStateException(formatAiError(e), e))
                else throw e
            } catch (e: Exception) {
                safeLogE("OpenAI-compatible autonomous planning failed", e)
                Result.failure(IllegalStateException(formatAiError(e), e))
            }
        }
        if (!isFirebaseConfigured()) {
            return@withContext Result.failure(FirebaseNotConfiguredException())
        }
        try {
            val (jsonString, usedFallback) = runWithFallback(
                primary = primaryPlannerModel,
                fallback = fallbackPlannerModel
            ) { model ->
                val buffer = StringBuilder()
                model.generateContentStream("Plan this owner command into executable tool steps: $command")
                    .collect { chunk -> buffer.append(chunk.text.orEmpty()) }
                buffer.toString()
            }
            if (jsonString.isBlank()) {
                return@withContext Result.failure(IllegalStateException("Gemini planner returned empty JSON."))
            }
            parsePlannerJson(
                jsonString = jsonString,
                command = command,
                plannerSource = if (usedFallback) "Gemini 3.5 Flash-Lite (Failover)" else "Gemini 4 Hydrogen"
            )
        } catch (e: CancellationException) {
            if (e is TimeoutCancellationException) {
                Result.failure(IllegalStateException(formatAiError(e), e))
            } else {
                throw e
            }
        } catch (e: Exception) {
            safeLogE("Autonomous planning failed", e)
            Result.failure(IllegalStateException(formatAiError(e), e))
        }
    }

    private fun parsePlannerJson(
        jsonString: String,
        command: String,
        plannerSource: String
    ): Result<PlannedAgentWorkflow> {
        val root = JSONObject(jsonString)
        val intentSummary = root.optString("intentSummary", command)
        val missingInput = root.optString("missingInputQuestion", "")
        val stepsArr = root.optJSONArray("steps") ?: JSONArray()
        val steps = (0 until stepsArr.length()).mapNotNull { idx ->
            val obj = stepsArr.optJSONObject(idx) ?: return@mapNotNull null
            PlannedAgentStep(
                title = obj.optString("title", "Execute step ${idx + 1}"),
                tool = obj.optString("tool", "AI_GENERATE"),
                input = obj.optString("input", command),
                requiresConfirmation = obj.optBoolean("requiresConfirmation", false)
            )
        }
        return if (steps.isEmpty()) {
            Result.failure(IllegalStateException("$plannerSource returned no executable steps."))
        } else {
            Result.success(
                PlannedAgentWorkflow(
                    intentSummary = intentSummary,
                    missingInputQuestion = missingInput,
                    steps = steps,
                    plannerSource = plannerSource,
                    isOfflinePlan = false
                )
            )
        }
    }

    fun buildOfflineWorkflowPlan(command: String): PlannedAgentWorkflow {
        val lower = command.lowercase()
        val steps = mutableListOf<PlannedAgentStep>()

        if (lower.contains("wedding") || lower.contains("shaadi") || lower.contains("vivah") || lower.contains("शादी") || lower.contains("विवाह")) {
            steps.add(PlannedAgentStep("Generate Wedding Invitation PDF", "CREATE_WEDDING_INVITE", command, false))
        }
        if (
            lower.contains("website") || lower.contains("web site") ||
            lower.contains("landing page") || lower.contains("portfolio site") ||
            lower.contains("वेबसाइट") || lower.contains("साइट बना")
        ) {
            steps.add(PlannedAgentStep("Build Website HTML", "CREATE_WEBSITE", command, false))
        }
        if (lower.contains("invoice") || lower.contains("bill") || lower.contains("receipt") || lower.contains("बिल") || lower.contains("इनवॉइस")) {
            steps.add(PlannedAgentStep("Generate Invoice / Receipt PDF", "CREATE_INVOICE", command, false))
        }
        if ((lower.contains("poster") || lower.contains("पोस्टर")) && steps.isEmpty()) {
            steps.add(PlannedAgentStep("Create Poster Graphic", "CREATE_POSTER", command, false))
        }
        if (lower.contains("logo") || lower.contains("लोगो")) {
            steps.add(PlannedAgentStep("Create Brand Logo", "CREATE_LOGO", command, false))
        }
        if (lower.contains("thumbnail") || lower.contains("थंबनेल")) {
            steps.add(PlannedAgentStep("Create YouTube Thumbnail", "CREATE_THUMBNAIL", command, false))
        }
        if ((lower.contains("pdf") || lower.contains("पीडीएफ")) && steps.isEmpty()) {
            steps.add(PlannedAgentStep("Create PDF Document", "CREATE_PDF", command, false))
        }
        if (lower.contains("word") || lower.contains("docx")) {
            steps.add(PlannedAgentStep("Create Word Document", "CREATE_WORD_DOC", command, false))
        }
        if (lower.contains("excel") || lower.contains("sheet") || lower.contains("csv")) {
            steps.add(PlannedAgentStep("Create Excel Spreadsheet", "CREATE_EXCEL_SHEET", command, false))
        }
        if (lower.contains("ppt") || lower.contains("powerpoint") || lower.contains("slides")) {
            steps.add(PlannedAgentStep("Create PowerPoint Deck", "CREATE_PPT_DECK", command, false))
        }
        if (lower.contains("timer") || lower.contains("टाइमर")) {
            steps.add(PlannedAgentStep("Set Countdown Timer", "SET_TIMER", command, false))
        }
        if (lower.contains("alarm") || lower.contains("अलार्म")) {
            steps.add(PlannedAgentStep("Set Alarm", "SET_ALARM", command, false))
        }
        if (lower.contains("reminder") || lower.contains("remind me") || lower.contains("yaad dila") || lower.contains("रिमाइंडर") || lower.contains("याद दिला")) {
            steps.add(PlannedAgentStep("Create Calendar Reminder", "SET_REMINDER", command, false))
        }
        if (lower.contains("volume") || lower.contains("awaz") || lower.contains("आवाज") || lower.contains("mute")) {
            val dir = when {
                lower.contains("mute") || lower.contains("band") || lower.contains("बंद") -> "MUTE"
                lower.contains("max") || lower.contains("full") -> "MAX"
                lower.contains("kam") || lower.contains("down") || lower.contains("low") || lower.contains("कम") -> "DOWN"
                else -> "UP"
            }
            steps.add(PlannedAgentStep("Adjust Device Volume", "VOLUME_CONTROL", dir, false))
        }
        if (lower.contains("wifi") || lower.contains("wi-fi") || lower.contains("वाईफाई")) {
            steps.add(PlannedAgentStep("Open Wi-Fi Controls", "OPEN_WIFI_SETTINGS", command, false))
        }
        if (lower.contains("bluetooth") || lower.contains("ब्लूटूथ")) {
            steps.add(PlannedAgentStep("Open Bluetooth Settings", "OPEN_BLUETOOTH_SETTINGS", command, false))
        }
        if (lower.contains("next song") || lower.contains("agla gaana") || lower.contains("pause music") || lower.contains("play music") || lower.contains("गाना")) {
            val mediaAction = when {
                lower.contains("next") || lower.contains("agla") -> "NEXT"
                lower.contains("prev") || lower.contains("pichla") -> "PREVIOUS"
                else -> "PLAY_PAUSE"
            }
            steps.add(PlannedAgentStep("Control Media Playback", "MEDIA_CONTROL", mediaAction, false))
        }
        if (lower.contains("call") || lower.contains("phone lagao") || lower.contains("कॉल") || lower.contains("फोन लगा")) {
            steps.add(PlannedAgentStep("Place Phone Call", "MAKE_CALL", command, true))
        }
        if (lower.contains("sms") || lower.contains("message bhej") || lower.contains("मैसेज भेज")) {
            steps.add(PlannedAgentStep("Compose & Send SMS", "COMPOSE_SMS", command, true))
        }
        if (lower.contains("open ") || lower.contains("launch ") || lower.contains("kholo") || lower.contains("खोलो")) {
            steps.add(PlannedAgentStep("Launch Installed App", "OPEN_APP", command, false))
        }
        if (lower.contains("photo") || lower.contains("background") || lower.contains("passport") || lower.contains("फोटो") || lower.contains("पासपोर्ट")) {
            steps.add(PlannedAgentStep("Open Photo Studio Workflow", "OPEN_PHOTO_STUDIO", command, false))
        }
        if (lower.contains("video") || lower.contains("reel") || lower.contains("montage") || lower.contains("वीडियो") || lower.contains("रील")) {
            steps.add(PlannedAgentStep("Open Video Studio Workflow", "OPEN_VIDEO_STUDIO", command, false))
        }
        if (lower.contains("remember") || lower.contains("yaad rakh") || lower.contains("याद रख")) {
            steps.add(PlannedAgentStep("Save to Personal Memory", "SAVE_MEMORY", command, false))
        }
        if (steps.isEmpty()) {
            steps.add(PlannedAgentStep("Analyze & Execute Local Request", "AI_GENERATE", command, false))
        }
        return PlannedAgentWorkflow(
            intentSummary = "Offline Local Plan for: $command",
            missingInputQuestion = "",
            steps = steps,
            plannerSource = "On-Device Local Planner",
            isOfflinePlan = true
        )
    }

    /**
     * Parses Hindi / Hinglish / English natural-language Video Studio editing commands
     * into real Media3 Transformer parameters.
     */
    suspend fun parseVideoCommand(
        command: String,
        isOnline: Boolean,
        autoOfflineFallback: Boolean = true,
        selectedProvider: AiProviderOption = AiProviderOption.GEMINI_HYDROGEN,
        openAiConfig: OpenAiEndpointConfig = OpenAiEndpointConfig()
    ): Result<VideoEditCommandPlan> = withContext(Dispatchers.IO) {
        if (selectedProvider == AiProviderOption.OFFLINE_LOCAL) {
            return@withContext Result.success(parseVideoCommandLocally(command))
        }
        val allowLocalLan = selectedProvider == AiProviderOption.OPENAI_COMPATIBLE &&
            isLocalEndpoint(openAiConfig.baseUrl)
        if (!isOnline && !allowLocalLan) {
            return@withContext if (autoOfflineFallback) {
                Result.success(parseVideoCommandLocally(command))
            } else {
                Result.failure(OfflineUnavailableException())
            }
        }
        if (selectedProvider == AiProviderOption.OPENAI_COMPATIBLE) {
            return@withContext try {
                validateOpenAiConfig(openAiConfig)
                val prompt = """Parse this natural-language video editing command into ONLY valid JSON (no markdown fences):
{"startSec":0,"endSec":0,"speed":1.0,"filterPreset":"NONE|CINEMATIC|VIVID|NOIR|WARM_GOLD","aspectPreset":"ORIGINAL|REEL_9_16|SQUARE_1_1|LANDSCAPE_16_9","subtitleLanguage":"NONE|HINDI|ENGLISH","subtitleOverlayText":"","summary":"..."}
Command: "$command""""
                val raw = withTimeout(FALLBACK_TIMEOUT_MS) {
                    executeOpenAiUnary(
                        config = openAiConfig,
                        systemPrompt = "You are a precise Media3 video editing parameter parser. Output valid JSON only.",
                        userPrompt = prompt,
                        maxTokens = 600
                    )
                }
                val json = JSONObject(extractJsonObject(raw))
                Result.success(
                    VideoEditCommandPlan(
                        startSec = json.optDouble("startSec", 0.0).toFloat().coerceAtLeast(0f),
                        endSec = json.optDouble("endSec", 0.0).toFloat().coerceAtLeast(0f),
                        speed = json.optDouble("speed", 1.0).toFloat().coerceIn(0.25f, 3.0f),
                        filterPreset = json.optString("filterPreset", "NONE"),
                        aspectPreset = json.optString("aspectPreset", "ORIGINAL"),
                        subtitleLanguage = json.optString("subtitleLanguage", "NONE"),
                        subtitleOverlayText = json.optString("subtitleOverlayText", ""),
                        summary = json.optString("summary", "Applied OpenAI-compatible video edit parameters."),
                        isOfflineParsed = false
                    )
                )
            } catch (e: CancellationException) {
                if (e is TimeoutCancellationException) Result.failure(IllegalStateException(formatAiError(e), e))
                else throw e
            } catch (e: Exception) {
                safeLogE("OpenAI-compatible video command parsing failed", e)
                Result.failure(IllegalStateException(formatAiError(e), e))
            }
        }
        if (!isFirebaseConfigured()) {
            return@withContext Result.failure(FirebaseNotConfiguredException())
        }
        try {
            val prompt = """Parse this natural-language video editing command (Hindi, Hinglish, or English) into exact Media3 edit settings:
Command: "$command"
Examples:
- "Is video ko cinematic bana do" -> filterPreset=CINEMATIC, speed=1.0
- "Isme Hindi subtitles laga do" -> subtitleLanguage=HINDI, subtitleOverlayText in Devanagari Hindi
- "Is video ko 30 second ki reel bana do" -> startSec=0, endSec=30, aspectPreset=REEL_9_16
- "Slow motion kar do" -> speed=0.5"""

            val (jsonString, _) = runWithFallback(primaryVideoModel, fallbackVideoModel) { model ->
                val sb = StringBuilder()
                model.generateContentStream(prompt).collect { sb.append(it.text.orEmpty()) }
                sb.toString()
            }
            if (jsonString.isBlank()) {
                return@withContext Result.failure(IllegalStateException("Gemini returned empty video edit settings."))
            }
            val json = JSONObject(jsonString)
            Result.success(
                VideoEditCommandPlan(
                    startSec = json.optDouble("startSec", 0.0).toFloat().coerceAtLeast(0f),
                    endSec = json.optDouble("endSec", 0.0).toFloat().coerceAtLeast(0f),
                    speed = json.optDouble("speed", 1.0).toFloat().coerceIn(0.25f, 3.0f),
                    filterPreset = json.optString("filterPreset", "NONE"),
                    aspectPreset = json.optString("aspectPreset", "ORIGINAL"),
                    subtitleLanguage = json.optString("subtitleLanguage", "NONE"),
                    subtitleOverlayText = json.optString("subtitleOverlayText", ""),
                    summary = json.optString("summary", "Applied Gemini video edit parameters."),
                    isOfflineParsed = false
                )
            )
        } catch (e: CancellationException) {
            if (e is TimeoutCancellationException) {
                Result.failure(IllegalStateException(formatAiError(e), e))
            } else {
                throw e
            }
        } catch (e: Exception) {
            safeLogE("Gemini video command parsing failed", e)
            Result.failure(IllegalStateException(formatAiError(e), e))
        }
    }

    fun parseVideoCommandLocally(command: String): VideoEditCommandPlan {
        val lower = command.lowercase()
        val isReel = lower.contains("reel") || lower.contains("short") || lower.contains("9:16") || lower.contains("रील")
        val secMatch = Regex("(\\d+)\\s*(sec|second|s|सेकंड)").find(lower)
        val endSec = secMatch?.groupValues?.getOrNull(1)?.toFloatOrNull() ?: if (isReel) 30f else 0f
        val speed = when {
            lower.contains("slow") || lower.contains("dheere") || lower.contains("स्लो") -> 0.5f
            lower.contains("fast") || lower.contains("tez") || lower.contains("2x") || lower.contains("फास्ट") -> 2.0f
            else -> 1.0f
        }
        val filter = when {
            lower.contains("cinematic") || lower.contains("सिनेमैटिक") -> "CINEMATIC"
            lower.contains("noir") || lower.contains("black") -> "NOIR"
            lower.contains("gold") || lower.contains("warm") -> "WARM_GOLD"
            lower.contains("vivid") || lower.contains("enhance") -> "VIVID"
            else -> "NONE"
        }
        val subLang = when {
            (lower.contains("hindi") || lower.contains("हिंदी")) && (lower.contains("subtitle") || lower.contains("caption") || lower.contains("सबटाइटल")) -> "HINDI"
            lower.contains("english") && (lower.contains("subtitle") || lower.contains("caption")) -> "ENGLISH"
            else -> "NONE"
        }
        val subText = when (subLang) {
            "HINDI" -> "हर्ष AI द्वारा तैयार वीडियो"
            "ENGLISH" -> "Edited with Harsh AI Studio"
            else -> ""
        }
        return VideoEditCommandPlan(
            startSec = 0f,
            endSec = endSec,
            speed = speed,
            filterPreset = filter,
            aspectPreset = if (isReel) "REEL_9_16" else "ORIGINAL",
            subtitleLanguage = subLang,
            subtitleOverlayText = subText,
            summary = "Offline Local Parse: filter=$filter, speed=${speed}x, end=${if (endSec > 0) "${endSec.toInt()}s" else "full"}, aspect=${if (isReel) "9:16 Reel" else "Original"}",
            isOfflineParsed = true
        )
    }

    /**
     * Runtime AI Photo Generation & Editing via Gemini Nano Banana 2.1 (`gemini-nano-banana-2.1`).
     * Enforces STRICT FACE IDENTITY PRESERVATION on all photo edits and surfaces real errors (no mocks).
     */
    suspend fun editPhotoWithGemini(
        sourceBitmap: Bitmap?,
        editInstruction: String,
        strictFacePreservation: Boolean = true
    ): Result<Bitmap> = withContext(Dispatchers.IO) {
        if (!isFirebaseConfigured()) {
            return@withContext Result.failure(FirebaseNotConfiguredException())
        }
        try {
            val identityDirective = if (strictFacePreservation && sourceBitmap != null) {
                """STRICT FACE IDENTITY PRESERVATION MANDATE:
Use the original uploaded photograph as the ONLY source of facial identity.
Strictly preserve the original person's eyes, nose, lips, eyebrows, jawline, cheeks, chin, skin tone, natural skin texture, facial proportions, and original age and gender appearance.
NEVER replace, morph, beautify away, or regenerate the original face.
ONLY modify the exact elements requested below:
"""
            } else ""

            val fullPrompt = "$identityDirective$editInstruction"

            val response = withTimeout(IMAGE_TIMEOUT_MS) {
                if (sourceBitmap != null) {
                    imageEditModel.generateContent(
                        content {
                            image(sourceBitmap)
                            text(fullPrompt)
                        }
                    )
                } else {
                    imageEditModel.generateContent(fullPrompt)
                }
            }

            val imagePart = response.candidates.firstOrNull()
                ?.content?.parts?.filterIsInstance<ImagePart>()
                ?.firstOrNull()

            val resultBitmap = imagePart?.image
            if (resultBitmap != null) {
                Result.success(resultBitmap)
            } else {
                Result.failure(IllegalStateException("Gemini image model returned no image output."))
            }
        } catch (e: TimeoutCancellationException) {
            Result.failure(IllegalStateException("AI image generation timed out after 60 seconds. Please retry."))
        } catch (e: QuotaExceededException) {
            Result.failure(IllegalStateException("Image generation quota exceeded (requires Firebase Blaze plan or lower rate)."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            safeLogE("Gemini image edit/generation failed", e)
            Result.failure(IllegalStateException(formatAiError(e), e))
        }
    }

    /**
     * Generates rich creative copy (wedding invitation, invoice items, script, poster text)
     * via Gemini, OpenAI-Compatible API, or On-Device Offline Engine.
     */
    suspend fun generateQuickText(
        prompt: String,
        isOnline: Boolean,
        autoOfflineFallback: Boolean = true,
        selectedProvider: AiProviderOption = AiProviderOption.GEMINI_HYDROGEN,
        openAiConfig: OpenAiEndpointConfig = OpenAiEndpointConfig()
    ): Result<String> = withContext(Dispatchers.IO) {
        if (selectedProvider == AiProviderOption.OFFLINE_LOCAL) {
            return@withContext Result.success(offlineEngine.respond(prompt, emptyList(), "Hinglish"))
        }
        val allowLocalLan = selectedProvider == AiProviderOption.OPENAI_COMPATIBLE &&
            isLocalEndpoint(openAiConfig.baseUrl)
        if (!isOnline && !allowLocalLan) {
            return@withContext if (autoOfflineFallback) {
                Result.success(offlineEngine.respond(prompt, emptyList(), "Hinglish"))
            } else {
                Result.failure(OfflineUnavailableException())
            }
        }
        if (selectedProvider == AiProviderOption.OPENAI_COMPATIBLE) {
            return@withContext try {
                validateOpenAiConfig(openAiConfig)
                val out = withTimeout(FALLBACK_TIMEOUT_MS) {
                    executeOpenAiUnary(
                        config = openAiConfig,
                        systemPrompt = "You are Harsh AI Creative Writer. Output clean, ready-to-print text in the user's language (Hindi/Hinglish/English) without meta-commentary.",
                        userPrompt = prompt,
                        maxTokens = 1500
                    )
                }
                Result.success(out.trim())
            } catch (e: CancellationException) {
                if (e is TimeoutCancellationException) Result.failure(IllegalStateException(formatAiError(e), e))
                else throw e
            } catch (e: Exception) {
                safeLogE("OpenAI-compatible quick text failed", e)
                Result.failure(IllegalStateException(formatAiError(e), e))
            }
        }
        if (!isFirebaseConfigured()) {
            return@withContext Result.failure(FirebaseNotConfiguredException())
        }
        try {
            val primary = buildTextModel(
                AiProviderOption.GEMINI_HYDROGEN.modelId,
                ThinkingLevel.LOW,
                "You are Harsh AI Creative Writer. Output clean, ready-to-print text in the user's language (Hindi/Hinglish/English) without meta-commentary."
            )
            val fallback = buildTextModel(
                AiProviderOption.GEMINI_FLASH_LITE.modelId,
                ThinkingLevel.MINIMAL,
                "You are Harsh AI Creative Writer. Output clean, ready-to-print text."
            )
            val (text, _) = runWithFallback(primary, fallback) { model ->
                val sb = StringBuilder()
                model.generateContentStream(prompt).collect { sb.append(it.text.orEmpty()) }
                sb.toString()
            }
            if (text.isBlank()) Result.failure(IllegalStateException("Gemini returned empty output."))
            else Result.success(text.trim())
        } catch (e: CancellationException) {
            if (e is TimeoutCancellationException) {
                Result.failure(IllegalStateException(formatAiError(e), e))
            } else {
                throw e
            }
        } catch (e: Exception) {
            safeLogE("Gemini quick text generation failed", e)
            Result.failure(IllegalStateException(formatAiError(e), e))
        }
    }

    companion object {
        const val IMAGE_MODEL_ID = "gemini-nano-banana-2.1"

        private val PLANNER_SYSTEM_PROMPT = """You are HARSH AI's Autonomous Agent Planner.
Understand Hindi (Devanagari), Hinglish, and English commands (including multi-step continuous commands).
Convert the user's request into concrete executable Android tool steps.
Never invent unsupported tools. Set requiresConfirmation=true for COMPOSE_SMS, MAKE_CALL, or any sensitive operation.
For SET_TIMER use seconds or minutes in input (e.g., '300|Tea timer'). For SET_ALARM use 'HH:MM|Label' (e.g., '06:30|Morning Gym').
For SET_REMINDER use 'Title|Details'. For VOLUME_CONTROL use 'UP', 'DOWN', 'MUTE', or 'MAX'.
For MEDIA_CONTROL use 'PLAY_PAUSE', 'NEXT', 'PREVIOUS'.
For OPEN_APP put the app name (e.g., 'WhatsApp', 'YouTube', 'Camera', 'Settings', 'Chrome').
For photo editing or passport photo requests use OPEN_PHOTO_STUDIO with the exact instruction.
For video editing or reel requests use OPEN_VIDEO_STUDIO with the exact instruction.
For CREATE_WEDDING_INVITE / CREATE_INVOICE / CREATE_PDF / CREATE_WORD_DOC / CREATE_EXCEL_SHEET / CREATE_PPT_DECK / CREATE_POSTER / CREATE_LOGO / CREATE_THUMBNAIL put concise title and details."""

        fun thinkingLevelFor(provider: AiProviderOption): ThinkingLevel = when (provider) {
            AiProviderOption.GEMINI_FLASH_LITE -> ThinkingLevel.MINIMAL
            AiProviderOption.GEMINI_HYDROGEN -> ThinkingLevel.LOW
            AiProviderOption.GEMINI_ARGON -> ThinkingLevel.LOW
            else -> ThinkingLevel.LOW
        }

        fun resolveChatCompletionsUrl(rawBaseUrl: String): String {
            val trimmed = rawBaseUrl.trim().trimEnd('/')
            if (trimmed.isEmpty()) return ""
            return if (trimmed.endsWith("/chat/completions", ignoreCase = true)) {
                trimmed
            } else {
                "$trimmed/chat/completions"
            }
        }

        fun isLocalEndpoint(rawBaseUrl: String): Boolean {
            return try {
                val host = URI(rawBaseUrl.trim()).host?.lowercase().orEmpty()
                host == "localhost" ||
                    host == "127.0.0.1" ||
                    host == "10.0.2.2" ||
                    host.startsWith("192.168.") ||
                    host.startsWith("10.")
            } catch (_: Exception) {
                false
            }
        }

        fun extractOpenAiMessageText(rawJson: String): String {
            return try {
                val obj = JSONObject(rawJson)
                val choice = obj.optJSONArray("choices")?.optJSONObject(0)
                val msg = choice?.optJSONObject("message")
                val contentStr = msg?.optString("content").orEmpty()
                if (contentStr.isNotBlank()) return contentStr
                val deltaStr = choice?.optJSONObject("delta")?.optString("content").orEmpty()
                if (deltaStr.isNotBlank()) return deltaStr
                obj.optString("output_text").orEmpty()
            } catch (_: Exception) {
                ""
            }
        }

        private fun extractApiErrorDetail(raw: String): String {
            return try {
                val obj = JSONObject(raw)
                obj.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
                    ?: obj.optString("message").takeIf { it.isNotBlank() }
                    ?: raw
            } catch (_: Exception) {
                raw.ifBlank { "Request rejected by endpoint." }
            }
        }

        private fun extractJsonObject(raw: String): String {
            val trimmed = raw.trim()
                .removePrefix("```json")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
            val start = trimmed.indexOf('{')
            val end = trimmed.lastIndexOf('}')
            return if (start >= 0 && end > start) trimmed.substring(start, end + 1) else trimmed
        }

        fun formatAiError(error: Throwable): String {
            if (error is FirebaseNotConfiguredException || error is OfflineUnavailableException) {
                return error.message ?: "AI connection unavailable."
            }
            if (error is TimeoutCancellationException) {
                return "AI request timed out. Check your internet speed and try again."
            }
            if (error is QuotaExceededException) {
                return "Gemini quota or rate limit reached (HTTP 429). Wait a moment or switch to Gemini 3.5 Flash-Lite."
            }
            if (error is UnknownHostException || error is SocketTimeoutException) {
                return "Unable to reach AI server. Check your internet connection or API Base URL."
            }
            val raw = error.message.orEmpty()
            val lower = raw.lowercase()
            return when {
                "app check" in lower || "403" in lower ->
                    "Gemini request blocked by Firebase App Check (HTTP 403). Ensure app/google-services.json matches '${FirebaseConfigStatus.EXPECTED_PACKAGE_NAME}' and App Check attestation is registered, or switch to OpenAI-Compatible / Offline Mode in Settings."
                "not initialized" in lower || "firebaseapp" in lower ->
                    FirebaseNotConfiguredException().message!!
                "401" in lower && "openai" in lower ->
                    "OpenAI-compatible API rejected your API key (HTTP 401). Check your API key in Settings."
                "429" in lower || "quota" in lower || "resource_exhausted" in lower ->
                    "AI rate limit / quota exceeded (HTTP 429). Retry shortly or switch provider in Settings."
                "400" in lower ->
                    "AI provider rejected request parameters (HTTP 400): $raw"
                raw.isNotBlank() -> raw
                else -> "AI request failed. Please try again."
            }
        }
        private fun safeLogW(message: String, error: Throwable? = null) {
            runCatching { Log.w(AI_TAG, message, error) }
        }

        private fun safeLogE(message: String, error: Throwable? = null) {
            runCatching { Log.e(AI_TAG, message, error) }
        }
    }
}
