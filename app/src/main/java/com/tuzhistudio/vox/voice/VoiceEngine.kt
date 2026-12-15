package com.tuzhistudio.vox.voice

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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Locale

import androidx.compose.runtime.Immutable

@Immutable
data class VoiceUiState(
    val isListening: Boolean = false,
    val isContinuousMode: Boolean = false,
    val isSpeaking: Boolean = false,
    val partialTranscript: String = "",
    val rmsLevel: Float = 0f,
    val recognizerAvailable: Boolean = true,
    val errorMessage: String? = null
)

class VoiceEngine(
    context: Context,
    private val onFinalTranscript: (String) -> Unit
) : TextToSpeech.OnInitListener {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var currentLocale = "en-IN"
    private var continuousActive = false

    private val _state = MutableStateFlow(
        VoiceUiState(recognizerAvailable = SpeechRecognizer.isRecognitionAvailable(appContext))
    )
    val state: StateFlow<VoiceUiState> = _state.asStateFlow()

    init {
        tts = TextToSpeech(appContext, this)
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                _state.update { it.copy(isSpeaking = true) }
            }

            override fun onDone(utteranceId: String?) {
                _state.update { it.copy(isSpeaking = false) }
                if (continuousActive) {
                    mainHandler.postDelayed({ startInternal() }, 350)
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                _state.update { it.copy(isSpeaking = false) }
                if (continuousActive) {
                    mainHandler.postDelayed({ startInternal() }, 350)
                }
            }
        })
    }

    override fun onInit(status: Int) {
        ttsReady = status == TextToSpeech.SUCCESS
        if (ttsReady) {
            tts?.language = Locale.forLanguageTag(currentLocale)
        }
    }

    fun startListening(continuous: Boolean, localeTag: String) {
        currentLocale = localeTag
        continuousActive = continuous
        _state.update { it.copy(isContinuousMode = continuous, errorMessage = null) }
        mainHandler.post {
            if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
                _state.update {
                    it.copy(
                        recognizerAvailable = false,
                        isListening = false,
                        errorMessage = "Speech recognition service unavailable on this device. You can still type commands below."
                    )
                }
                return@post
            }
            startInternal()
        }
    }

    fun stopListening() {
        continuousActive = false
        mainHandler.post {
            runCatching { speechRecognizer?.stopListening() }
            runCatching { speechRecognizer?.cancel() }
            _state.update {
                it.copy(
                    isListening = false,
                    isContinuousMode = false,
                    rmsLevel = 0f,
                    partialTranscript = ""
                )
            }
        }
    }

    fun pauseListeningForCommand() {
        continuousActive = false
        mainHandler.post {
            runCatching { speechRecognizer?.cancel() }
            _state.update {
                it.copy(isListening = false, rmsLevel = 0f, partialTranscript = "")
            }
        }
    }

    fun resumeListeningAfterCommand(localeTag: String, continuous: Boolean) {
        if (!continuous) return
        currentLocale = localeTag
        continuousActive = true
        _state.update { it.copy(isContinuousMode = true, errorMessage = null) }
        mainHandler.postDelayed({
            if (continuousActive && !_state.value.isSpeaking) startInternal()
        }, 250)
    }

    fun speak(text: String) {
        if (text.isBlank() || !ttsReady) return
        mainHandler.post {
            if (_state.value.isListening) {
                runCatching { speechRecognizer?.cancel() }
                _state.update { it.copy(isListening = false) }
            }
            tts?.language = Locale.forLanguageTag(currentLocale)
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "vox_reply_${System.currentTimeMillis()}")
        }
    }

    fun stopSpeaking() {
        mainHandler.post {
            runCatching { tts?.stop() }
            _state.update { it.copy(isSpeaking = false) }
        }
    }

    private fun startInternal() {
        if (_state.value.isSpeaking) return
        ensureRecognizer()
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, currentLocale)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        try {
            speechRecognizer?.startListening(intent)
            _state.update { it.copy(isListening = true, partialTranscript = "", errorMessage = null) }
        } catch (e: Exception) {
            _state.update {
                it.copy(
                    isListening = false,
                    errorMessage = e.localizedMessage ?: "Failed to start microphone"
                )
            }
        }
    }

    private fun ensureRecognizer() {
        if (speechRecognizer != null) return
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(appContext).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    _state.update { it.copy(isListening = true, errorMessage = null) }
                }

                override fun onBeginningOfSpeech() {}

                override fun onRmsChanged(rmsdB: Float) {
                    val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                    if (kotlin.math.abs(normalized - _state.value.rmsLevel) >= 0.05f) {
                        _state.update { it.copy(rmsLevel = normalized) }
                    }
                }

                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {
                    _state.update { it.copy(rmsLevel = 0f) }
                }

                override fun onError(error: Int) {
                    _state.update { it.copy(isListening = false, rmsLevel = 0f) }
                    val isNoMatchOrTimeout =
                        error == SpeechRecognizer.ERROR_NO_MATCH ||
                            error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT

                    if (continuousActive && (isNoMatchOrTimeout || error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY)) {
                        mainHandler.postDelayed({
                            if (continuousActive) startInternal()
                        }, 500)
                    } else if (!isNoMatchOrTimeout) {
                        val msg = when (error) {
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required"
                            SpeechRecognizer.ERROR_AUDIO -> "Audio recording error"
                            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                                "Speech recognition network error"
                            else -> "Speech recognition error ($error)"
                        }
                        _state.update { it.copy(errorMessage = msg, isContinuousMode = false) }
                        continuousActive = false
                    }
                }

                override fun onResults(results: Bundle?) {
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val best = matches?.firstOrNull()?.trim().orEmpty()
                    _state.update {
                        it.copy(isListening = false, partialTranscript = "", rmsLevel = 0f)
                    }
                    if (best.isNotEmpty()) {
                        onFinalTranscript(best)
                    }
                    if (continuousActive && !_state.value.isSpeaking) {
                        mainHandler.postDelayed({
                            if (continuousActive && !_state.value.isSpeaking) startInternal()
                        }, 600)
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        .orEmpty()
                    if (partial.isNotEmpty()) {
                        _state.update { it.copy(partialTranscript = partial) }
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }
    }

    fun release() {
        continuousActive = false
        mainHandler.post {
            runCatching { speechRecognizer?.destroy() }
            speechRecognizer = null
            runCatching { tts?.stop() }
            runCatching { tts?.shutdown() }
            tts = null
        }
    }
}
