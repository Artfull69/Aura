package com.example.voice

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

private const val TAG = "AuraVoiceService"

data class VoiceServiceState(
    val ttsReady: Boolean = false,
    val isSpeaking: Boolean = false,
    val isListening: Boolean = false,
    val speechRecognitionAvailable: Boolean = false,
    val rmsDb: Float = 0f
)

/**
 * Abstraction for Aura's Text-to-Speech and Speech-to-Text engine so hands-free
 * conversation loops can be driven and unit-tested cleanly.
 */
interface VoiceService {
    val state: StateFlow<VoiceServiceState>
    fun updateVoiceParams(rate: Float, pitch: Float)
    fun isSpeechRecognitionAvailable(): Boolean
    fun speak(text: String, onFinished: (() -> Unit)? = null)
    fun stopSpeaking()
    fun startListening(
        onPartialText: (String) -> Unit,
        onFinalResult: (String) -> Unit,
        onError: (errorMessage: String, errorCode: Int) -> Unit
    )
    fun stopListening()
    fun release()
}

/**
 * Combines Android [SpeechRecognizer] (Speech-to-Text) and [TextToSpeech] with
 * [UtteranceProgressListener] to support continuous hands-free interaction with Aura.
 */
class AuraVoiceService(private val context: Context) : VoiceService {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val utteranceSeq = AtomicLong(0L)

    private var tts: TextToSpeech? = null
    private var speechRecognizer: SpeechRecognizer? = null

    @Volatile
    private var speechRate: Float = 1.02f
    @Volatile
    private var speechPitch: Float = 1.08f
    @Volatile
    private var activeUtteranceId: String? = null
    @Volatile
    private var pendingOnFinished: (() -> Unit)? = null

    private val _state = MutableStateFlow(
        VoiceServiceState(
            speechRecognitionAvailable = runCatching {
                SpeechRecognizer.isRecognitionAvailable(context.applicationContext)
            }.getOrDefault(false)
        )
    )
    override val state: StateFlow<VoiceServiceState> = _state.asStateFlow()

    init {
        initializeTts()
    }

    private fun initializeTts() {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val engine = tts ?: return@TextToSpeech
                val langRes = engine.setLanguage(Locale.US)
                val ready = langRes != TextToSpeech.LANG_MISSING_DATA &&
                    langRes != TextToSpeech.LANG_NOT_SUPPORTED
                if (ready) {
                    engine.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            if (utteranceId == activeUtteranceId) {
                                _state.update { it.copy(isSpeaking = true) }
                            }
                        }

                        override fun onDone(utteranceId: String?) {
                            if (utteranceId == activeUtteranceId) {
                                _state.update { it.copy(isSpeaking = false) }
                                val callback = pendingOnFinished
                                pendingOnFinished = null
                                activeUtteranceId = null
                                if (callback != null) {
                                    runOnMain { callback() }
                                }
                            }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            handleTtsError(utteranceId)
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            handleTtsError(utteranceId)
                        }
                    })
                } else {
                    Log.w(TAG, "TTS English locale missing or unsupported.")
                }
                _state.update { it.copy(ttsReady = ready) }
            } else {
                Log.w(TAG, "TTS initialization failed with status: $status")
                _state.update { it.copy(ttsReady = false) }
            }
        }
    }

    private fun handleTtsError(utteranceId: String?) {
        if (utteranceId == activeUtteranceId) {
            _state.update { it.copy(isSpeaking = false) }
            pendingOnFinished = null
            activeUtteranceId = null
        }
    }

    override fun updateVoiceParams(rate: Float, pitch: Float) {
        speechRate = rate.coerceIn(0.6f, 1.6f)
        speechPitch = pitch.coerceIn(0.6f, 1.5f)
    }

    override fun isSpeechRecognitionAvailable(): Boolean {
        val available = runCatching {
            SpeechRecognizer.isRecognitionAvailable(context.applicationContext)
        }.getOrDefault(false)
        _state.update { it.copy(speechRecognitionAvailable = available) }
        return available
    }

    override fun speak(text: String, onFinished: (() -> Unit)?) {
        val clean = sanitizeForSpeech(text)
        if (clean.isEmpty()) {
            onFinished?.invoke()
            return
        }
        val engine = tts
        if (engine == null || !_state.value.ttsReady) {
            Log.w(TAG, "TTS not ready; skipping spoken playback.")
            onFinished?.invoke()
            return
        }

        // Prevent the recognizer from picking up Aura's own spoken output.
        stopListening()

        val utteranceId = "aura_utterance_${utteranceSeq.incrementAndGet()}"
        activeUtteranceId = utteranceId
        pendingOnFinished = onFinished

        engine.setSpeechRate(speechRate)
        engine.setPitch(speechPitch)
        val result = engine.speak(clean, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        if (result == TextToSpeech.ERROR) {
            activeUtteranceId = null
            pendingOnFinished = null
            _state.update { it.copy(isSpeaking = false) }
            onFinished?.invoke()
        }
    }

    override fun stopSpeaking() {
        activeUtteranceId = null
        pendingOnFinished = null
        runCatching { tts?.stop() }
        _state.update { it.copy(isSpeaking = false) }
    }

    override fun startListening(
        onPartialText: (String) -> Unit,
        onFinalResult: (String) -> Unit,
        onError: (errorMessage: String, errorCode: Int) -> Unit
    ) {
        if (!isSpeechRecognitionAvailable()) {
            onError(
                "On-device voice recognition isn't available on this device.",
                ERROR_UNAVAILABLE
            )
            return
        }

        // Stop any spoken playback before opening the microphone.
        stopSpeaking()

        runOnMain {
            destroyRecognizerInternal()
            val recognizer = SpeechRecognizer.createSpeechRecognizer(context.applicationContext)
            speechRecognizer = recognizer

            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    _state.update { it.copy(isListening = true, rmsDb = 0f) }
                }

                override fun onBeginningOfSpeech() {}

                override fun onRmsChanged(rmsdB: Float) {
                    _state.update { it.copy(rmsDb = rmsdB.coerceIn(0f, 12f)) }
                }

                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {
                    _state.update { it.copy(isListening = false, rmsDb = 0f) }
                }

                override fun onError(error: Int) {
                    _state.update { it.copy(isListening = false, rmsDb = 0f) }
                    onError(mapRecognizerError(error), error)
                }

                override fun onResults(results: Bundle?) {
                    _state.update { it.copy(isListening = false, rmsDb = 0f) }
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val transcript = matches?.firstOrNull()?.trim().orEmpty()
                    if (transcript.isNotEmpty()) {
                        onFinalResult(transcript)
                    } else {
                        onError("Didn't catch any words.", SpeechRecognizer.ERROR_NO_MATCH)
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val partial = matches?.firstOrNull()?.trim().orEmpty()
                    if (partial.isNotEmpty()) {
                        onPartialText(partial)
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.US.toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
            }

            try {
                _state.update { it.copy(isListening = true) }
                recognizer.startListening(intent)
            } catch (e: SecurityException) {
                Log.e(TAG, "Missing microphone permission", e)
                _state.update { it.copy(isListening = false, rmsDb = 0f) }
                onError("Microphone permission is required.", SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start speech recognizer", e)
                _state.update { it.copy(isListening = false, rmsDb = 0f) }
                onError(e.localizedMessage ?: "Voice input couldn't start.", ERROR_UNAVAILABLE)
            }
        }
    }

    override fun stopListening() {
        runOnMain {
            destroyRecognizerInternal()
            _state.update { it.copy(isListening = false, rmsDb = 0f) }
        }
    }

    override fun release() {
        stopSpeaking()
        stopListening()
        runOnMain {
            tts?.shutdown()
            tts = null
            _state.update { VoiceServiceState(speechRecognitionAvailable = it.speechRecognitionAvailable) }
        }
    }

    private fun destroyRecognizerInternal() {
        speechRecognizer?.let {
            runCatching { it.stopListening() }
            runCatching { it.destroy() }
        }
        speechRecognizer = null
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    companion object {
        const val ERROR_UNAVAILABLE = -1
        private val EMOJI_REGEX = Regex("[\\uD83C-\\uDBFF\\uDC00-\\uDFFF]+|[\\u2600-\\u27BF]")
        private val MARKDOWN_CHARS_REGEX = Regex("[*_`~#]+")

        fun sanitizeForSpeech(rawText: String): String {
            return rawText
                .replace(EMOJI_REGEX, "")
                .replace(MARKDOWN_CHARS_REGEX, " ")
                .replace(Regex("\\s+"), " ")
                .trim()
        }

        fun mapRecognizerError(error: Int): String = when (error) {
            SpeechRecognizer.ERROR_NO_MATCH -> "Didn't catch that — try speaking again."
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected."
            SpeechRecognizer.ERROR_AUDIO -> "Microphone audio error."
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is required."
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Voice recognition needs a connection."
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognizer is busy — try again."
            else -> "Voice input couldn't start (code $error)."
        }
    }
}
