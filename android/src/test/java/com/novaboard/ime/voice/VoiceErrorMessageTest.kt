package com.novaboard.ime.voice

import android.speech.SpeechRecognizer
import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceErrorMessageTest {

    @Test
    fun mapsKnownErrorCodes() {
        assertEquals("audio error", voiceErrorMessage(SpeechRecognizer.ERROR_AUDIO))
        assertEquals(
            "microphone permission required",
            voiceErrorMessage(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS),
        )
        assertEquals("network unavailable", voiceErrorMessage(SpeechRecognizer.ERROR_NETWORK))
        assertEquals(
            "network unavailable",
            voiceErrorMessage(SpeechRecognizer.ERROR_NETWORK_TIMEOUT),
        )
        assertEquals("no speech detected", voiceErrorMessage(SpeechRecognizer.ERROR_NO_MATCH))
        assertEquals("speech timeout", voiceErrorMessage(SpeechRecognizer.ERROR_SPEECH_TIMEOUT))
    }

    @Test
    fun unknownCodesFallBackToTheRawCode() {
        assertEquals("error 999", voiceErrorMessage(999))
    }
}
