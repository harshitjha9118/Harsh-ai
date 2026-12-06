package com.example.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

data class VoiceUiSnapshot(
    val isListening: Boolean = false,
    val isSpeaking: Boolean = false,
    val partialTranscript: String = "",
    val lastFinalTranscript: String = "",
    val rmsDb: Float = 0f,
    val wakeWordTriggered: Boolean = false,
    val errorMessage: String? = null,
    val availableVoices: List<String> = emptyList(),
    val selectedVoiceName: String = ""
)

class VoiceAssistantManager(
    private val context: Context,
    private val onFinalCommand: (String) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private var ttsReady = false
    private var currentLocaleTag = "hi-IN"
    private var currentSpeechRate = 1.0f
    private var wakeWordMode = false
    private var continuousMode = false

    private val _state = MutableStateFlow(VoiceUiSnapshot())
    val state: StateFlow<VoiceUiSnapshot> = _state.asStateFlow()

    init {
        initTts()
    }

    private fun initTts() {
        try {
            textToSpeech = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true
                applyTtsConfig(currentLocaleTag, currentSpeechRate)
                val voiceNames = textToSpeech?.voices
                    ?.filter { it.locale.language == "hi" || it.locale.language == "en" }
                    ?.sortedBy { it.name }
                    ?.take(12)
                    ?.map { "${it.locale.displayLanguage} (${it.locale.country}) • ${it.name.takeLast(14)}" }
                    .orEmpty()
                _state.value = _state.value.copy(
                    availableVoices = voiceNames,
                    selectedVoiceName = voiceNames.firstOrNull().orEmpty()
                )
                textToSpeech?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        _state.value = _state.value.copy(isSpeaking = true)
                    }

                    override fun onDone(utteranceId: String?) {
                        _state.value = _state.value.copy(isSpeaking = false)
                        if (continuousMode) {
                            mainHandler.postDelayed({ startListening(currentLocaleTag, wakeWordMode, continuousMode) }, 450)
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        _state.value = _state.value.copy(isSpeaking = false)
                    }
                })
            }
        }
        } catch (_: Exception) {
            ttsReady = false
        }
    }

    fun applyTtsConfig(localeTag: String, speechRate: Float) {
        currentLocaleTag = localeTag
        currentSpeechRate = speechRate.coerceIn(0.6f, 1.8f)
        if (!ttsReady) return
        val locale = Locale.forLanguageTag(localeTag)
        textToSpeech?.language = locale
        textToSpeech?.setSpeechRate(currentSpeechRate)
    }

    fun selectVoiceByDisplayLabel(label: String) {
        if (!ttsReady) return
        val suffix = label.substringAfter("• ").trim()
        val match: Voice? = textToSpeech?.voices?.firstOrNull { it.name.endsWith(suffix) }
        if (match != null) {
            textToSpeech?.voice = match
            _state.value = _state.value.copy(selectedVoiceName = label)
        }
    }

    fun speak(text: String) {
        val clean = text
            .replace(Regex("[*#`_]"), "")
            .take(1200)
            .trim()
        if (clean.isEmpty() || !ttsReady) return
        // Auto-detect Devanagari vs English for natural Hindi/English voice pronunciation
        val hasDevanagari = clean.any { it in '\u0900'..'\u097F' }
        val locale = if (hasDevanagari) Locale.forLanguageTag("hi-IN") else Locale.forLanguageTag(currentLocaleTag)
        textToSpeech?.language = locale
        textToSpeech?.setSpeechRate(currentSpeechRate)
        val params = Bundle()
        textToSpeech?.speak(clean, TextToSpeech.QUEUE_FLUSH, params, UUID.randomUUID().toString())
    }

    fun stopSpeaking() {
        textToSpeech?.stop()
        _state.value = _state.value.copy(isSpeaking = false)
    }

    fun startListening(localeTag: String, requireWakeWord: Boolean, continuous: Boolean) {
        currentLocaleTag = localeTag
        wakeWordMode = requireWakeWord
        continuousMode = continuous

        mainHandler.post {
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                _state.value = _state.value.copy(
                    isListening = false,
                    errorMessage = "Android Speech Recognition service is not installed on this device."
                )
                return@post
            }
            stopSpeaking()
            destroyRecognizerInternal()
            val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
            speechRecognizer = recognizer
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    _state.value = _state.value.copy(
                        isListening = true,
                        errorMessage = null,
                        partialTranscript = ""
                    )
                }

                override fun onBeginningOfSpeech() {}

                override fun onRmsChanged(rmsdB: Float) {
                    _state.value = _state.value.copy(rmsDb = rmsdB.coerceIn(0f, 12f))
                }

                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {
                    _state.value = _state.value.copy(isListening = false)
                }

                override fun onError(error: Int) {
                    val msg = when (error) {
                        SpeechRecognizer.ERROR_AUDIO -> "Audio recording error"
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required"
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech network unavailable"
                        SpeechRecognizer.ERROR_NO_MATCH -> "Didn't catch that — tap orb to speak again"
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected"
                        else -> "Speech recognizer error ($error)"
                    }
                    _state.value = _state.value.copy(isListening = false, rmsDb = 0f, errorMessage = msg)
                    if (continuousMode && (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)) {
                        mainHandler.postDelayed({ startListening(currentLocaleTag, wakeWordMode, continuousMode) }, 900)
                    }
                }

                override fun onResults(results: Bundle?) {
                    val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()?.trim().orEmpty()
                    _state.value = _state.value.copy(
                        isListening = false,
                        rmsDb = 0f,
                        partialTranscript = "",
                        lastFinalTranscript = spoken
                    )
                    if (spoken.isBlank()) return

                    val lower = spoken.lowercase()
                    if (lower.contains("stop speaking") || lower.contains("chup") || lower.contains("bolna band") || lower.contains("रुको")) {
                        stopSpeaking()
                        return
                    }

                    val wakeDetected = WAKE_PHRASES.any { lower.contains(it) }
                    if (wakeWordMode && !wakeDetected) {
                        if (continuousMode) {
                            mainHandler.postDelayed({ startListening(currentLocaleTag, wakeWordMode, continuousMode) }, 600)
                        }
                        return
                    }

                    val cleanedCommand = WAKE_PHRASES.fold(spoken) { acc, phrase ->
                        acc.replace(Regex("(?i)$phrase"), "")
                    }.trim().ifEmpty { spoken }

                    _state.value = _state.value.copy(wakeWordTriggered = wakeDetected)
                    onFinalCommand(cleanedCommand)
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull().orEmpty()
                    if (partial.isNotBlank()) {
                        _state.value = _state.value.copy(partialTranscript = partial)
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            }
            try {
                recognizer.startListening(intent)
            } catch (e: Exception) {
                _state.value = _state.value.copy(isListening = false, errorMessage = e.localizedMessage)
            }
        }
    }

    fun stopListening() {
        continuousMode = false
        mainHandler.post {
            try {
                speechRecognizer?.stopListening()
            } catch (_: Exception) {
            }
            _state.value = _state.value.copy(isListening = false, rmsDb = 0f)
        }
    }

    private fun destroyRecognizerInternal() {
        try {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        }
        speechRecognizer = null
    }

    fun release() {
        continuousMode = false
        stopSpeaking()
        mainHandler.post { destroyRecognizerInternal() }
        textToSpeech?.shutdown()
        textToSpeech = null
    }

    companion object {
        private val WAKE_PHRASES = listOf("hey harsh ai", "hey harsh", "harsh ai", "हे हर्ष", "हर्ष एआई")
    }
}
