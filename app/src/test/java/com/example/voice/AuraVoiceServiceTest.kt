package com.example.voice

import android.content.Context
import android.speech.SpeechRecognizer
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AuraVoiceServiceTest {

    @Test
    fun `sanitizeForSpeech removes emojis and markdown symbols cleanly`() {
        val raw = "Hey Kes! ✨ **Locked in** _stretch_ reminder `in 10m` 🚀"
        val cleaned = AuraVoiceService.sanitizeForSpeech(raw)

        assertEquals("Hey Kes! Locked in stretch reminder in 10m", cleaned)
    }

    @Test
    fun `mapRecognizerError maps speech errors to clear feedback messages`() {
        assertTrue(
            AuraVoiceService.mapRecognizerError(SpeechRecognizer.ERROR_NO_MATCH)
                .contains("catch", ignoreCase = true)
        )
        assertTrue(
            AuraVoiceService.mapRecognizerError(SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                .contains("No speech", ignoreCase = true)
        )
        assertTrue(
            AuraVoiceService.mapRecognizerError(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
                .contains("permission", ignoreCase = true)
        )
        assertTrue(
            AuraVoiceService.mapRecognizerError(SpeechRecognizer.ERROR_NETWORK)
                .contains("connection", ignoreCase = true)
        )
    }

    @Test
    fun `speak invokes onFinished when text is blank and stop methods keep safe state`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val service = AuraVoiceService(context)
        var completed = false

        service.updateVoiceParams(rate = 1.1f, pitch = 1.0f)
        service.speak("✨   ") {
            completed = true
        }

        assertTrue(completed)
        assertFalse(service.state.value.isSpeaking)
        assertFalse(service.state.value.isListening)

        service.stopSpeaking()
        service.stopListening()
        service.release()
    }
}
