package com.example.core

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory

private const val TAG = "AppCheckInit"

private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        if (FirebaseApp.getApps(context).isEmpty()) {
            val initialized = FirebaseApp.initializeApp(context)
            if (initialized == null) {
                FirebaseConfigStatus.appCheckReady = false
                FirebaseConfigStatus.appCheckMode = "Firebase Missing"
                FirebaseConfigStatus.appCheckError =
                    "FirebaseApp is not configured (app/google-services.json missing for ${context.packageName})."
                Log.w(TAG, "FirebaseApp not configured in this build; skipping App Check initialization.")
                return
            }
        }

        if (BuildConfig.DEBUG) {
            val debugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)
            if (!debugToken.isNullOrEmpty()) {
                val persistenceKey = FirebaseApp.getInstance().persistenceKey
                val prefs = context.getSharedPreferences(
                    "$DEBUG_STORE_PREFIX$persistenceKey",
                    Context.MODE_PRIVATE
                )
                // Synchronous commit() ensures DebugAppCheckProviderFactory reads the secret immediately.
                prefs.edit()
                    .putString(DEBUG_SECRET_KEY, debugToken)
                    .commit()
                Log.d(TAG, "App Check debug secret configured successfully.")
            } else {
                Log.w(TAG, "No debug token found in Intent extra.")
            }

            FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                DebugAppCheckProviderFactory.getInstance()
            )
            FirebaseConfigStatus.appCheckReady = true
            FirebaseConfigStatus.appCheckMode = if (!debugToken.isNullOrEmpty()) {
                "Debug Provider (Token Attached)"
            } else {
                "Debug Provider"
            }
            FirebaseConfigStatus.appCheckError = null
            Log.d(TAG, "DebugAppCheckProviderFactory installed.")
        } else {
            val resId = context.resources.getIdentifier(
                RECAPTCHA_SITE_KEY_RES,
                "string",
                context.packageName
            )
            if (resId != 0) {
                val siteKey = context.getString(resId)
                if (siteKey.isNotBlank()) {
                    FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                        RecaptchaAppCheckProviderFactory.getInstance(siteKey)
                    )
                    FirebaseConfigStatus.appCheckReady = true
                    FirebaseConfigStatus.appCheckMode = "reCAPTCHA Enterprise"
                    FirebaseConfigStatus.appCheckError = null
                    Log.d(TAG, "RecaptchaAppCheckProviderFactory installed.")
                } else {
                    FirebaseConfigStatus.appCheckReady = false
                    FirebaseConfigStatus.appCheckMode = "Missing reCAPTCHA Key"
                    FirebaseConfigStatus.appCheckError = "recaptcha_site_key resource string is blank."
                    Log.e(TAG, "recaptcha_site_key resource string is blank.")
                }
            } else {
                FirebaseConfigStatus.appCheckReady = false
                FirebaseConfigStatus.appCheckMode = "Missing reCAPTCHA Key"
                FirebaseConfigStatus.appCheckError = "recaptcha_site_key string resource not found in package."
                Log.e(TAG, "recaptcha_site_key string resource not found in package.")
            }
        }
    } catch (e: Exception) {
        FirebaseConfigStatus.appCheckReady = false
        FirebaseConfigStatus.appCheckMode = "Init Failed"
        FirebaseConfigStatus.appCheckError = e.localizedMessage ?: "App Check initialization failed."
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
    }
}
