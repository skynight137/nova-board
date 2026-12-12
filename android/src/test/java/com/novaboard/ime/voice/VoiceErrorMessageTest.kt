package com.novaboard.ime.voice

import android.speech.SpeechRecognizer
import com.novaboard.ime.R
import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceErrorMessageTest {

    @Test
    fun mapsKnownErrorCodes() {
        assertEquals(R.string.voice_error_audio, voiceErrorMessageRes(SpeechRecognizer.ERROR_AUDIO))
        assertEquals(
            R.string.voice_error_permission,
            voiceErrorMessageRes(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS),
        )
        assertEquals(
            R.string.voice_error_network,
            voiceErrorMessageRes(SpeechRecognizer.ERROR_NETWORK),
        )
        assertEquals(
            R.string.voice_error_network,
            voiceErrorMessageRes(SpeechRecognizer.ERROR_NETWORK_TIMEOUT),
        )
        assertEquals(
            R.string.voice_error_no_match,
            voiceErrorMessageRes(SpeechRecognizer.ERROR_NO_MATCH),
        )
        assertEquals(
            R.string.voice_error_timeout,
            voiceErrorMessageRes(SpeechRecognizer.ERROR_SPEECH_TIMEOUT),
        )
    }

    @Test
    fun unknownCodesFallBackToTheRawCode() {
        assertEquals(R.string.voice_error_unknown, voiceErrorMessageRes(999))
    }
}
