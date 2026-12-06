package com.example.data.local

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

private val Context.harshDataStore: DataStore<Preferences> by preferencesDataStore(name = "harsh_ai_settings")

enum class AiProviderOption(
    val id: String,
    val displayName: String,
    val modelId: String,
    val description: String,
    val requiresCustomEndpoint: Boolean = false
) {
    GEMINI_HYDROGEN(
        id = "gemini_hydrogen",
        displayName = "Gemini 4 Hydrogen",
        modelId = "gemini-4-hydrogen",
        description = "Default flagship speed & intelligence via Firebase AI Logic (auto-failover to Flash-Lite)"
    ),
    GEMINI_FLASH_LITE(
        id = "gemini_flash_lite",
        displayName = "Gemini 3.5 Flash-Lite",
        modelId = "gemini-3.5-flash-lite",
        description = "Ultra-fast interactive responses via Firebase AI Logic"
    ),
    GEMINI_ARGON(
        id = "gemini_argon",
        displayName = "Gemini 4 Argon",
        modelId = "gemini-4-argon",
        description = "Deep STEM, math & complex reasoning via Firebase AI Logic"
    ),
    OPENAI_COMPATIBLE(
        id = "openai_compatible",
        displayName = "OpenAI-Compatible API",
        modelId = "gpt-4o-mini",
        description = "Works without Firebase: connect OpenAI, Groq, OpenRouter, or local Ollama",
        requiresCustomEndpoint = true
    ),
    OFFLINE_LOCAL(
        id = "offline_local",
        displayName = "On-Device Offline Engine",
        modelId = "local-ondevice-assistant",
        description = "Works offline & without Firebase: local math, GST, units, memory, device & studio tools"
    );

    val isGemini: Boolean
        get() = this == GEMINI_HYDROGEN || this == GEMINI_FLASH_LITE || this == GEMINI_ARGON

    companion object {
        fun fromId(id: String?): AiProviderOption =
            entries.firstOrNull { it.id == id } ?: GEMINI_HYDROGEN
    }
}

data class HarshSettings(
    val selectedProvider: AiProviderOption = AiProviderOption.GEMINI_HYDROGEN,
    val darkTheme: Boolean = true,
    val preferredLanguage: String = "Hinglish", // "Hinglish", "Hindi", "English"
    val voiceSpeechRate: Float = 1.0f,
    val voiceLocaleTag: String = "hi-IN",
    val continuousVoiceMode: Boolean = false,
    val wakeWordEnabled: Boolean = false,
    val autoOfflineFallback: Boolean = true,
    val webResearchEnabled: Boolean = true,
    val customBaseUrl: String = "https://api.openai.com/v1/",
    val customModelName: String = "gpt-4o-mini",
    val customApiKeyConfigured: Boolean = false
)

object LocalKeystoreCrypto {
    private const val KEY_ALIAS = "harsh_ai_local_aes_key"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val FALLBACK_PREFS = "harsh_ai_local_vault"
    private const val FALLBACK_KEY_ENTRY = "aes_fallback_key"
    private const val PREFIX_KEYSTORE = "ks:"
    private const val PREFIX_APP_KEY = "ak:"

    private fun getOrCreateKeystoreKey(): SecretKey? {
        return try {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            (ks.getKey(KEY_ALIAS, null) as? SecretKey) ?: run {
                val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
                keyGen.init(
                    KeyGenParameterSpec.Builder(
                        KEY_ALIAS,
                        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                    )
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .build()
                )
                keyGen.generateKey()
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun getOrCreateAppPrivateKey(context: Context): SecretKey? {
        return try {
            val prefs = context.applicationContext.getSharedPreferences(FALLBACK_PREFS, Context.MODE_PRIVATE)
            val existing = prefs.getString(FALLBACK_KEY_ENTRY, null)
            val bytes = if (!existing.isNullOrBlank()) {
                Base64.decode(existing, Base64.NO_WRAP)
            } else {
                ByteArray(32).also {
                    SecureRandom().nextBytes(it)
                    prefs.edit().putString(FALLBACK_KEY_ENTRY, Base64.encodeToString(it, Base64.NO_WRAP)).commit()
                }
            }
            SecretKeySpec(bytes, "AES")
        } catch (_: Exception) {
            null
        }
    }

    private fun encryptWithKey(plainText: String, key: SecretKey): String? {
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
            val combined = ByteArray(iv.size + encrypted.size)
            System.arraycopy(iv, 0, combined, 0, iv.size)
            System.arraycopy(encrypted, 0, combined, iv.size, encrypted.size)
            Base64.encodeToString(combined, Base64.NO_WRAP)
        } catch (_: Exception) {
            null
        }
    }

    private fun decryptWithKey(encoded: String, key: SecretKey): String? {
        return try {
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            if (combined.size <= 12) return null
            val iv = combined.copyOfRange(0, 12)
            val ciphertext = combined.copyOfRange(12, combined.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    fun encrypt(context: Context, plainText: String): String {
        if (plainText.isBlank()) return ""
        val ksKey = getOrCreateKeystoreKey()
        if (ksKey != null) {
            encryptWithKey(plainText, ksKey)?.let { return "$PREFIX_KEYSTORE$it" }
        }
        val appKey = getOrCreateAppPrivateKey(context) ?: return ""
        return encryptWithKey(plainText, appKey)?.let { "$PREFIX_APP_KEY$it" } ?: ""
    }

    fun decrypt(context: Context, encoded: String): String {
        if (encoded.isBlank()) return ""
        return when {
            encoded.startsWith(PREFIX_KEYSTORE) -> {
                val key = getOrCreateKeystoreKey() ?: return ""
                decryptWithKey(encoded.removePrefix(PREFIX_KEYSTORE), key).orEmpty()
            }
            encoded.startsWith(PREFIX_APP_KEY) -> {
                val key = getOrCreateAppPrivateKey(context) ?: return ""
                decryptWithKey(encoded.removePrefix(PREFIX_APP_KEY), key).orEmpty()
            }
            else -> {
                // Backward compatibility with previously encrypted Keystore blobs
                val key = getOrCreateKeystoreKey() ?: return ""
                decryptWithKey(encoded, key).orEmpty()
            }
        }
    }
}

class SettingsDataStore(private val context: Context) {
    private object Keys {
        val PROVIDER_ID = stringPreferencesKey("provider_id")
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val LANGUAGE = stringPreferencesKey("preferred_language")
        val VOICE_SPEED = floatPreferencesKey("voice_speed")
        val VOICE_LOCALE = stringPreferencesKey("voice_locale")
        val CONTINUOUS_VOICE = booleanPreferencesKey("continuous_voice")
        val WAKE_WORD = booleanPreferencesKey("wake_word_enabled")
        val AUTO_OFFLINE = booleanPreferencesKey("auto_offline_fallback")
        val WEB_RESEARCH = booleanPreferencesKey("web_research_enabled")
        val CUSTOM_BASE_URL = stringPreferencesKey("custom_base_url")
        val CUSTOM_MODEL = stringPreferencesKey("custom_model")
        val CUSTOM_API_KEY_ENC = stringPreferencesKey("custom_api_key_enc")
        val SEEDANCE_API_KEY_ENC = stringPreferencesKey("seedance_api_key_enc")
    }

    val settingsFlow: Flow<HarshSettings> = context.harshDataStore.data.map { prefs ->
        HarshSettings(
            selectedProvider = AiProviderOption.fromId(prefs[Keys.PROVIDER_ID]),
            darkTheme = prefs[Keys.DARK_THEME] ?: true,
            preferredLanguage = prefs[Keys.LANGUAGE] ?: "Hinglish",
            voiceSpeechRate = prefs[Keys.VOICE_SPEED] ?: 1.0f,
            voiceLocaleTag = prefs[Keys.VOICE_LOCALE] ?: "hi-IN",
            continuousVoiceMode = prefs[Keys.CONTINUOUS_VOICE] ?: false,
            wakeWordEnabled = prefs[Keys.WAKE_WORD] ?: false,
            autoOfflineFallback = prefs[Keys.AUTO_OFFLINE] ?: true,
            webResearchEnabled = prefs[Keys.WEB_RESEARCH] ?: true,
            customBaseUrl = prefs[Keys.CUSTOM_BASE_URL] ?: "https://api.openai.com/v1/",
            customModelName = prefs[Keys.CUSTOM_MODEL] ?: "gpt-4o-mini",
            customApiKeyConfigured = !prefs[Keys.CUSTOM_API_KEY_ENC].isNullOrBlank()
        )
    }

    val decryptedCustomApiKeyFlow: Flow<String> = context.harshDataStore.data.map { prefs ->
        val enc = prefs[Keys.CUSTOM_API_KEY_ENC].orEmpty()
        LocalKeystoreCrypto.decrypt(context, enc)
    }

    suspend fun setProvider(provider: AiProviderOption) {
        context.harshDataStore.edit { it[Keys.PROVIDER_ID] = provider.id }
    }

    suspend fun setDarkTheme(enabled: Boolean) {
        context.harshDataStore.edit { it[Keys.DARK_THEME] = enabled }
    }

    suspend fun setPreferredLanguage(lang: String) {
        context.harshDataStore.edit { it[Keys.LANGUAGE] = lang }
    }

    suspend fun setVoiceSpeechRate(rate: Float) {
        context.harshDataStore.edit { it[Keys.VOICE_SPEED] = rate.coerceIn(0.6f, 1.8f) }
    }

    suspend fun setVoiceLocale(localeTag: String) {
        context.harshDataStore.edit { it[Keys.VOICE_LOCALE] = localeTag }
    }

    suspend fun setContinuousVoice(enabled: Boolean) {
        context.harshDataStore.edit { it[Keys.CONTINUOUS_VOICE] = enabled }
    }

    suspend fun setWakeWordEnabled(enabled: Boolean) {
        context.harshDataStore.edit { it[Keys.WAKE_WORD] = enabled }
    }

    suspend fun setAutoOfflineFallback(enabled: Boolean) {
        context.harshDataStore.edit { it[Keys.AUTO_OFFLINE] = enabled }
    }

    suspend fun setWebResearchEnabled(enabled: Boolean) {
        context.harshDataStore.edit { it[Keys.WEB_RESEARCH] = enabled }
    }

    val decryptedSeedanceApiKeyFlow: Flow<String> = context.harshDataStore.data.map { prefs ->
        LocalKeystoreCrypto.decrypt(context, prefs[Keys.SEEDANCE_API_KEY_ENC].orEmpty())
    }

    suspend fun saveSeedanceApiKey(rawApiKey: String): Boolean {
        val encrypted = if (rawApiKey.isBlank()) "" else LocalKeystoreCrypto.encrypt(context, rawApiKey.trim())
        if (rawApiKey.isNotBlank() && encrypted.isBlank()) return false
        context.harshDataStore.edit { prefs -> prefs[Keys.SEEDANCE_API_KEY_ENC] = encrypted }
        return true
    }

    suspend fun clearCustomApiKey() {
        context.harshDataStore.edit { prefs ->
            prefs[Keys.CUSTOM_API_KEY_ENC] = ""
        }
    }

    suspend fun saveCustomProvider(
        baseUrl: String,
        modelName: String,
        rawApiKey: String?,
        activateProvider: Boolean = false
    ): Boolean {
        var keySavedOk = true
        context.harshDataStore.edit { prefs ->
            val trimmedUrl = baseUrl.trim()
            val normalizedUrl = if (trimmedUrl.isEmpty()) {
                "https://api.openai.com/v1/"
            } else if (trimmedUrl.endsWith("/")) {
                trimmedUrl
            } else {
                "$trimmedUrl/"
            }
            prefs[Keys.CUSTOM_BASE_URL] = normalizedUrl
            prefs[Keys.CUSTOM_MODEL] = modelName.trim().ifEmpty { "gpt-4o-mini" }
            if (rawApiKey != null) {
                if (rawApiKey.isBlank()) {
                    prefs[Keys.CUSTOM_API_KEY_ENC] = ""
                } else {
                    val encrypted = LocalKeystoreCrypto.encrypt(context, rawApiKey.trim())
                    if (encrypted.isNotBlank()) {
                        prefs[Keys.CUSTOM_API_KEY_ENC] = encrypted
                    } else {
                        keySavedOk = false
                    }
                }
            }
            if (activateProvider) {
                prefs[Keys.PROVIDER_ID] = AiProviderOption.OPENAI_COMPATIBLE.id
            }
        }
        return keySavedOk
    }
}
