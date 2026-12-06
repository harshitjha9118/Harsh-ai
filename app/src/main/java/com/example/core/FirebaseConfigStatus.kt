package com.example.core

import android.content.Context
import com.google.firebase.FirebaseApp

/**
 * Snapshot of real Firebase & App Check configuration health for package com.aistudio.harshai.vxkrmq.
 * Never fabricates credentials or masks missing google-services.json.
 */
data class FirebaseStatusSnapshot(
    val isFirebaseInitialized: Boolean,
    val hasGoogleServicesConfig: Boolean,
    val packageName: String,
    val projectId: String?,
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

        val googleAppIdRes = appCtx.resources.getIdentifier("google_app_id", "string", pkg)
        val projectIdRes = appCtx.resources.getIdentifier("project_id", "string", pkg)
        val googleAppId = if (googleAppIdRes != 0) {
            runCatching { appCtx.getString(googleAppIdRes) }.getOrDefault("")
        } else ""
        val projectId = if (projectIdRes != 0) {
            runCatching { appCtx.getString(projectIdRes) }.getOrNull()?.takeIf { it.isNotBlank() }
        } else null

        val hasConfig = googleAppId.isNotBlank() && projectId != "remixed-project-id"
        val firebaseInitialized = runCatching {
            FirebaseApp.getApps(appCtx).isNotEmpty() || FirebaseApp.initializeApp(appCtx) != null
        }.getOrDefault(false)

        val error = when {
            !hasConfig ->
                "Firebase configuration missing. Place valid app/google-services.json for package '$EXPECTED_PACKAGE_NAME' (or set GOOGLE_SERVICES_JSON_BASE64 secret in GitHub Actions) and rebuild the APK."
            !firebaseInitialized ->
                "Firebase failed to initialize for package '$pkg'. Verify app/google-services.json matches '$EXPECTED_PACKAGE_NAME'."
            appCheckError != null ->
                "Firebase initialized, but App Check reported an issue: $appCheckError"
            else -> null
        }

        return FirebaseStatusSnapshot(
            isFirebaseInitialized = firebaseInitialized,
            hasGoogleServicesConfig = hasConfig,
            packageName = pkg,
            projectId = projectId,
            appCheckMode = appCheckMode,
            appCheckReady = appCheckReady,
            setupError = error
        )
    }

    fun isFirebaseReadyNow(): Boolean {
        return runCatching { FirebaseApp.getInstance() != null }.getOrDefault(false)
    }
}
