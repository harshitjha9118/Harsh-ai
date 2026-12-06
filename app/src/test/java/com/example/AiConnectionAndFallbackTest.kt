package com.example

import com.example.ai.FirebaseNotConfiguredException
import com.example.ai.HarshAiEngine
import com.example.ai.OfflineAssistantEngine
import com.example.ai.OfflineUnavailableException
import com.example.ai.OpenAiEndpointConfig
import com.example.core.FirebaseConfigStatus
import com.example.data.local.AiProviderOption
import com.example.data.local.HarshSettings
import com.example.data.local.LocalMemoryEntity
import com.example.ui.components.isFirebaseMissingMessage
import com.google.firebase.ai.type.ThinkingLevel
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

class AiConnectionAndFallbackTest {

    @Test
    fun firebaseConfigFile_matchesExpectedPackageWhenPresent() {
        val candidates = listOf(
            File("app/google-services.json"),
            File("google-services.json")
        )
        val configFile = candidates.firstOrNull { it.exists() }
        if (configFile != null) {
            val content = configFile.readText(Charsets.UTF_8)
            assertTrue(
                "google-services.json must target package ${FirebaseConfigStatus.EXPECTED_PACKAGE_NAME}",
                content.contains(FirebaseConfigStatus.EXPECTED_PACKAGE_NAME)
            )
            assertFalse(
                "google-services.json must not contain placeholder project_id",
                content.contains("remixed-project-id")
            )
            assertTrue(
                "google-services.json must contain a mobilesdk_app_id",
                content.contains("mobilesdk_app_id")
            )
        }
    }

    @Test
    fun firebaseSetupInstructions_includePackageCiSecretAndAlternatives() {
        val instructions = FirebaseConfigStatus.buildSetupInstructions().joinToString("\n")
        assertTrue(instructions.contains(FirebaseConfigStatus.EXPECTED_PACKAGE_NAME))
        assertTrue(instructions.contains("GOOGLE_SERVICES_JSON_BASE64"))
        assertTrue(instructions.contains("Offline Mode", ignoreCase = true))
        assertTrue(instructions.contains("OpenAI-Compatible", ignoreCase = true))

        assertTrue(isFirebaseMissingMessage("Firebase is not configured in this APK."))
        assertTrue(isFirebaseMissingMessage("google-services.json missing for com.aistudio.harshai.vxkrmq"))
        assertFalse(isFirebaseMissingMessage("Network timeout while calling Groq"))
        assertFalse(isFirebaseMissingMessage(null))
    }

    @Test
    fun onlineGemini_whenFirebaseMissing_throwsClearSetupErrorInsteadOfSilentOfflineFallback() = runTest {
        val engine = HarshAiEngine(firebaseReadyProvider = { false })
        val settings = HarshSettings(
            selectedProvider = AiProviderOption.GEMINI_HYDROGEN,
            autoOfflineFallback = true
        )

        try {
            engine.streamChatResponse(
                prompt = "Hello Gemini",
                history = emptyList(),
                memories = emptyList(),
                settings = settings,
                isOnline = true,
                customApiKey = ""
            ).toList()
            fail("Expected FirebaseNotConfiguredException when online with Gemini selected and Firebase unconfigured")
        } catch (e: FirebaseNotConfiguredException) {
            assertTrue(e.message.orEmpty().contains("google-services.json"))
            assertTrue(e.message.orEmpty().contains(FirebaseConfigStatus.EXPECTED_PACKAGE_NAME))
        }

        val planRes = engine.planAutonomousWorkflow(
            command = "Research Android 16 and summarize",
            isOnline = true,
            autoOfflineFallback = true,
            selectedProvider = AiProviderOption.GEMINI_HYDROGEN
        )
        assertTrue(planRes.isFailure)
        assertTrue(planRes.exceptionOrNull() is FirebaseNotConfiguredException)

        val videoRes = engine.parseVideoCommand(
            command = "Is video ko cinematic bana do",
            isOnline = true,
            autoOfflineFallback = true,
            selectedProvider = AiProviderOption.GEMINI_HYDROGEN
        )
        assertTrue(videoRes.isFailure)
        assertTrue(videoRes.exceptionOrNull() is FirebaseNotConfiguredException)

        val photoRes = engine.editPhotoWithGemini(
            sourceBitmap = null,
            editInstruction = "Create a mountain sunset"
        )
        assertTrue(photoRes.isFailure)
        assertTrue(photoRes.exceptionOrNull() is FirebaseNotConfiguredException)
    }

    @Test
    fun openAiCompatible_worksIndependentlyOfFirebaseAndValidatesKeys() = runTest {
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            HarshAiEngine.resolveChatCompletionsUrl("https://api.openai.com/v1")
        )
        assertEquals(
            "https://api.groq.com/openai/v1/chat/completions",
            HarshAiEngine.resolveChatCompletionsUrl("https://api.groq.com/openai/v1/")
        )
        assertEquals(
            "http://127.0.0.1:11434/v1/chat/completions",
            HarshAiEngine.resolveChatCompletionsUrl("http://127.0.0.1:11434/v1/chat/completions")
        )
        assertTrue(HarshAiEngine.isLocalEndpoint("http://127.0.0.1:11434/v1"))
        assertTrue(HarshAiEngine.isLocalEndpoint("http://localhost:11434/v1"))
        assertTrue(HarshAiEngine.isLocalEndpoint("http://192.168.1.50:11434/v1"))
        assertFalse(HarshAiEngine.isLocalEndpoint("https://api.openai.com/v1"))

        val engine = HarshAiEngine(firebaseReadyProvider = { false })
        val remoteMissingKey = OpenAiEndpointConfig(
            baseUrl = "https://api.openai.com/v1",
            modelName = "gpt-4o-mini",
            apiKey = ""
        )

        // None of these should throw FirebaseNotConfiguredException when OPENAI_COMPATIBLE is active
        try {
            engine.streamChatResponse(
                prompt = "Hello",
                history = emptyList(),
                memories = emptyList(),
                settings = HarshSettings(
                    selectedProvider = AiProviderOption.OPENAI_COMPATIBLE,
                    customBaseUrl = remoteMissingKey.baseUrl,
                    customModelName = remoteMissingKey.modelName
                ),
                isOnline = true,
                customApiKey = ""
            ).toList()
            fail("Expected missing API key validation error for remote OpenAI endpoint")
        } catch (e: Exception) {
            assertFalse("OpenAI mode must not ask for Firebase", e is FirebaseNotConfiguredException)
            assertTrue(e.message.orEmpty().contains("API key", ignoreCase = true))
        }

        val planRes = engine.planAutonomousWorkflow(
            command = "Make study notes",
            isOnline = true,
            autoOfflineFallback = false,
            selectedProvider = AiProviderOption.OPENAI_COMPATIBLE,
            openAiConfig = remoteMissingKey
        )
        assertTrue(planRes.isFailure)
        assertFalse(planRes.exceptionOrNull() is FirebaseNotConfiguredException)
        assertTrue(planRes.exceptionOrNull()?.message.orEmpty().contains("API key", ignoreCase = true))

        val quickRes = engine.generateQuickText(
            prompt = "Summarize Kotlin",
            isOnline = true,
            autoOfflineFallback = false,
            selectedProvider = AiProviderOption.OPENAI_COMPATIBLE,
            openAiConfig = remoteMissingKey
        )
        assertTrue(quickRes.isFailure)
        assertFalse(quickRes.exceptionOrNull() is FirebaseNotConfiguredException)

        val testRes = engine.testOpenAiConnection(remoteMissingKey)
        assertTrue(testRes.isFailure)
        assertTrue(testRes.exceptionOrNull()?.message.orEmpty().contains("API key", ignoreCase = true))
    }

    @Test
    fun offlineMode_onlyActivatesWhenSelectedOrOfflineWithAutoFallbackEnabled() = runTest {
        val engine = HarshAiEngine(firebaseReadyProvider = { false })

        val explicitOffline = engine.streamChatResponse(
            prompt = "25 * 4",
            history = emptyList(),
            memories = emptyList(),
            settings = HarshSettings(selectedProvider = AiProviderOption.OFFLINE_LOCAL),
            isOnline = true,
            customApiKey = ""
        ).toList()
        assertEquals(1, explicitOffline.size)
        assertTrue(explicitOffline.first().isOffline)
        assertTrue(explicitOffline.first().providerName.contains("Offline", ignoreCase = true))
        assertTrue(explicitOffline.first().text.contains("100"))

        val autoFallback = engine.streamChatResponse(
            prompt = "12 + 30",
            history = emptyList(),
            memories = emptyList(),
            settings = HarshSettings(
                selectedProvider = AiProviderOption.GEMINI_HYDROGEN,
                autoOfflineFallback = true
            ),
            isOnline = false,
            customApiKey = ""
        ).toList()
        assertEquals(1, autoFallback.size)
        assertTrue(autoFallback.first().isOffline)
        assertFalse(autoFallback.first().providerName.contains("Gemini", ignoreCase = true))
        assertTrue(autoFallback.first().text.contains("42"))

        try {
            engine.streamChatResponse(
                prompt = "Hello",
                history = emptyList(),
                memories = emptyList(),
                settings = HarshSettings(
                    selectedProvider = AiProviderOption.GEMINI_HYDROGEN,
                    autoOfflineFallback = false
                ),
                isOnline = false,
                customApiKey = ""
            ).toList()
            fail("Expected OfflineUnavailableException when offline and autoOfflineFallback is disabled")
        } catch (e: OfflineUnavailableException) {
            assertTrue(e.message.orEmpty().contains("Auto Offline Fallback"))
        }
    }

    @Test
    fun offlineAssistant_executesBasicLocalCommands() {
        val offline = OfflineAssistantEngine()
        val memories = listOf(
            LocalMemoryEntity(
                id = "mem-1",
                title = "Name",
                content = "Harsh",
                category = "Profile"
            )
        )

        val greeting = offline.respond("Namaste Harsh AI", memories, "Hinglish")
        assertTrue(greeting.contains("Offline", ignoreCase = true))

        val percent = offline.respond("18% of 2500", emptyList(), "English")
        assertTrue("Expected 450 in: $percent", percent.contains("450"))

        val gst = offline.respond("18% gst on 1000", emptyList(), "English")
        assertTrue("Expected 180 in: $gst", gst.contains("180"))
        assertTrue("Expected 1180 in: $gst", gst.contains("1180"))

        val kmToMi = offline.respond("10 km to miles", emptyList(), "English")
        assertTrue("Expected 6.21 in: $kmToMi", kmToMi.contains("6.21"))

        val cToF = offline.respond("100 c to f", emptyList(), "English")
        assertTrue("Expected 212 in: $cToF", cToF.contains("212"))

        val wc = offline.respond("word count: Harsh AI works offline cleanly", emptyList(), "English")
        assertTrue("Expected 5 words in: $wc", wc.contains("5"))

        val translated = offline.respond("translate thank you in hindi", emptyList(), "English")
        assertTrue("Expected Dhanyavaad in: $translated", translated.contains("Dhanyavaad"))

        val recalled = offline.respond("What is my name?", memories, "English")
        assertTrue("Expected Harsh in: $recalled", recalled.contains("Harsh"))
    }

    @Test
    fun geminiModels_useSupportedModelIdsAndValidThinkingLevels() {
        assertEquals("gemini-4-hydrogen", AiProviderOption.GEMINI_HYDROGEN.modelId)
        assertEquals(ThinkingLevel.LOW, HarshAiEngine.thinkingLevelFor(AiProviderOption.GEMINI_HYDROGEN))

        assertEquals("gemini-3.5-flash-lite", AiProviderOption.GEMINI_FLASH_LITE.modelId)
        assertEquals(ThinkingLevel.MINIMAL, HarshAiEngine.thinkingLevelFor(AiProviderOption.GEMINI_FLASH_LITE))

        assertEquals("gemini-4-argon", AiProviderOption.GEMINI_ARGON.modelId)
        assertEquals(ThinkingLevel.LOW, HarshAiEngine.thinkingLevelFor(AiProviderOption.GEMINI_ARGON))

        assertEquals("gemini-nano-banana-2.1", HarshAiEngine.IMAGE_MODEL_ID)
    }

    @Test
    fun errorFormatter_surfacesClearAppCheckAndQuotaMessages() {
        val appCheckErr = HarshAiEngine.formatAiError(IllegalStateException("HTTP 403 App Check token rejected"))
        assertTrue(appCheckErr.contains("App Check"))
        assertTrue(appCheckErr.contains("403"))

        val quotaErr = HarshAiEngine.formatAiError(IllegalStateException("429 RESOURCE_EXHAUSTED"))
        assertTrue(quotaErr.contains("429"))
    }
}
