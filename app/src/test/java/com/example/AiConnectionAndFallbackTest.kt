package com.example

import com.example.ai.FirebaseNotConfiguredException
import com.example.ai.HarshAiEngine
import com.example.ai.OfflineUnavailableException
import com.example.core.FirebaseConfigStatus
import com.example.data.local.AiProviderOption
import com.example.data.local.HarshSettings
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
    fun offlineMode_onlyActivatesWhenSelectedOrOfflineWithAutoFallbackEnabled() = runTest {
        val engine = HarshAiEngine(firebaseReadyProvider = { false })

        // Case 1: Explicitly selected OFFLINE_LOCAL while online -> uses offline engine and marks isOffline=true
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

        // Case 2: Device offline + autoOfflineFallback = true -> activates offline fallback & NEVER labels as Gemini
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

        // Case 3: Device offline + autoOfflineFallback = false -> throws OfflineUnavailableException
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
