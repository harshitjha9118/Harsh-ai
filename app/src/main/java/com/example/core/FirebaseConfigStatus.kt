package com.example.core

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions

/**
 * Snapshot of real Firebase & App Check configuration health for package com.aistudio.harshai.vxkrmq.
 * Never fabricates credentials or masks missing google-services.json.
 */
data class FirebaseStatusSnapshot(
    val isFirebaseInitialized: Boolean,
    val hasGoogleServicesConfig: Boolean,
    val packageName: String,
    val projectId: String?,
    val applicationId: String?,
    val appCheckMode: String,
    val appCheckReady: Boolean,
    val setupError: String?
) {
    val isGeminiReady: Boolean
        get() = isFirebaseInitialized && hasGoogleServicesConfig
}

object FirebaseConfigStatus {
    const val EXPECTED_PACKAGE_NAME = "com.aistudio.harshai.vxkrmq"

    @Volatile
    var appCheckReady: Boolean = false
        internal set

    @Volatile
    var appCheckMode: String = "Not initialized"
        internal set

    @Volatile
    var appCheckError: String? = null
        internal set

    fun inspect(context: Context): FirebaseStatusSnapshot {
        val appCtx = context.applicationContext
        val pkg = appCtx.packageName

        val resourceOptions = runCatching { FirebaseOptions.fromResource(appCtx) }.getOrNull()
        val googleAppIdRes = appCtx.resources.getIdentifier("google_app_id", "string", pkg)
        val projectIdRes = appCtx.resources.getIdentifier("project_id", "string", pkg)

        val googleAppId = resourceOptions?.applicationId?.takeIf { it.isNotBlank() }
            ?: if (googleAppIdRes != 0) {
                runCatching { appCtx.getString(googleAppIdRes) }.getOrDefault("")
            } else ""

        val projectId = resourceOptions?.projectId?.takeIf { it.isNotBlank() }
            ?: if (projectIdRes != 0) {
                runCatching { appCtx.getString(projectIdRes) }.getOrNull()?.takeIf { it.isNotBlank() }
            } else null

        val hasConfig = googleAppId.isNotBlank() && projectId != "remixed-project-id"
        val firebaseInitialized = runCatching {
            val existing = FirebaseApp.getApps(appCtx)
            if (existing.isNotEmpty()) {
                true
            } else if (hasConfig) {
                FirebaseApp.initializeApp(appCtx) != null
            } else {
                false
            }
        }.getOrDefault(false)

        val error = when {
            !hasConfig ->
                "Firebase is optional and not configured in this APK for package '$EXPECTED_PACKAGE_NAME'. Add app/google-services.json (or GitHub Secret GOOGLE_SERVICES_JSON_BASE64) for Gemini AI, or use On-Device Offline Mode / OpenAI-Compatible API in Settings."
            !firebaseInitialized ->
                "Firebase resources were detected, but FirebaseApp failed to initialize for package '$pkg'. Verify app/google-services.json matches '$EXPECTED_PACKAGE_NAME'."
            appCheckError != null ->
                "Firebase initialized, but App Check reported an issue: $appCheckError"
            else -> null
        }

        return FirebaseStatusSnapshot(
            isFirebaseInitialized = firebaseInitialized,
            hasGoogleServicesConfig = hasConfig,
            packageName = pkg,
            projectId = projectId,
            applicationId = googleAppId.ifBlank { null },
            appCheckMode = appCheckMode,
            appCheckReady = appCheckReady,
            setupError = error
        )
    }

    fun isFirebaseReadyNow(): Boolean {
        return runCatching { FirebaseApp.getInstance() != null }.getOrDefault(false)
    }

    fun buildSetupInstructions(): List<String> = listOf(
        "1. Use On-Device Offline Mode right now for local math, memory, device controls, Photo/Video/Document Studios — no internet or Firebase needed.",
        "2. Or open Settings → OpenAI-Compatible API to connect OpenAI, Groq, OpenRouter, or local Ollama with your own API key.",
        "3. To enable cloud Gemini AI: place your Firebase app/google-services.json for package '$EXPECTED_PACKAGE_NAME' (or add GitHub Actions secret GOOGLE_SERVICES_JSON_BASE64) and rebuild the APK."
    )
}
