package com.novaboard.ime.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.Toast
import com.novaboard.ime.util.AppLog
import com.novaboard.ime.editing.acceptsInputSessionResult

/**
 * Owns the speech-recognition lifecycle for voice typing: permission gate, recognizer
 * creation, session/generation guarding of late callbacks, live partial display, and
 * final-result commit. Extracted from NovaBoardService so the state machine can be
 * reviewed (and its pure pieces unit-tested) without the service around it; every
 * service effect arrives through a narrow lambda.
 */
class VoiceTypingController(
    private val context: Context,
    /** The service's current input-session token; callbacks from older sessions are dropped. */
    private val activeSessionToken: () -> Long,
    /** Commits text to the current editor (the service resolves the InputConnection). */
    private val commitText: (String) -> Unit,
    /** Shows an in-progress transcription (the service renders it in the suggestion strip). */
    private val showPartial: (String) -> Unit,
    /** Called whenever listening stops so the service can restore its suggestion strip. */
    private val onStopped: () -> Unit,
    /** BCP-47 tag for recognition, or null to leave the recognizer at the device default. */
    private val languageTag: () -> String?,
    /** Opens the settings screen to request microphone access. */
    private val requestMicrophoneAccess: () -> Unit,
) {

    private var speechRecognizer: SpeechRecognizer? = null
    private var recognizerGeneration = 0L

    var isListening: Boolean = false
        private set

    fun toggle() {
        if (isListening) stop() else start()
    }

    fun start() {
        if (
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
                PackageManager.PERMISSION_GRANTED
        ) {
            Toast.makeText(
                    context,
                    "Grant microphone access in NovaBoard settings first",
                    Toast.LENGTH_LONG,
                )
                .show()
            requestMicrophoneAccess()
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            Toast.makeText(
                    context,
                    "Speech recognition isn't available on this device",
                    Toast.LENGTH_SHORT,
                )
                .show()
            return
        }
        stop()
        val session = activeSessionToken()
        val generation = ++recognizerGeneration
        val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
        speechRecognizer = recognizer
        recognizer.setRecognitionListener(
            object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}

                override fun onBeginningOfSpeech() {}

                override fun onRmsChanged(rmsdB: Float) {}

                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {}

                override fun onError(error: Int) {
                    if (!accepts(recognizer, session, generation)) {
                        recognizer.destroy()
                        return
                    }
                    isListening = false
                    speechRecognizer = null
                    recognizer.destroy()
                    onStopped()
                    val message =
                        if (
                            error == SpeechRecognizer.ERROR_NO_MATCH ||
                                error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                        ) {
                            "No speech detected — tap the microphone and speak"
                        } else {
                            "Voice typing stopped (${voiceErrorMessage(error)})"
                        }
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                }

                override fun onResults(results: Bundle?) {
                    if (!accepts(recognizer, session, generation)) {
                        recognizer.destroy()
                        return
                    }
                    val text =
                        results
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                    if (!text.isNullOrBlank()) commitText("$text ")
                    isListening = false
                    recognizer.destroy()
                    speechRecognizer = null
                    onStopped()
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    if (!accepts(recognizer, session, generation)) return
                    val text =
                        partialResults
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                    if (!text.isNullOrBlank()) showPartial(text)
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            }
        )
        val intent =
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
                )
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                // Recognition follows the languages enabled in Settings; with none
                // enabled the extra is omitted and the device default applies.
                languageTag()?.let { putExtra(RecognizerIntent.EXTRA_LANGUAGE, it) }
            }
        runCatching { recognizer.startListening(intent) }
            .onSuccess { isListening = true }
            .onFailure {
                AppLog.w("VoiceTyping", "Voice recognition could not start", it)
                stop()
                Toast.makeText(context, "Voice typing could not start", Toast.LENGTH_SHORT).show()
            }
    }

    fun stop() {
        recognizerGeneration++
        speechRecognizer?.stopListening()
        speechRecognizer?.destroy()
        speechRecognizer = null
        isListening = false
        onStopped()
    }

    private fun accepts(recognizer: SpeechRecognizer, session: Long, generation: Long): Boolean =
        acceptsInputSessionResult(
            resultSession = session,
            activeSession = activeSessionToken(),
            resultRecognizer = generation,
            activeRecognizer = recognizerGeneration,
        ) && recognizer === speechRecognizer
}

/** Human-readable label for a [SpeechRecognizer] error code. */
fun voiceErrorMessage(error: Int): String =
    when (error) {
        SpeechRecognizer.ERROR_AUDIO -> "audio error"
        SpeechRecognizer.ERROR_CLIENT -> "client error"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "microphone permission required"
        SpeechRecognizer.ERROR_NETWORK,
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "network unavailable"
        SpeechRecognizer.ERROR_NO_MATCH -> "no speech detected"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "recognizer busy"
        SpeechRecognizer.ERROR_SERVER -> "recognition server error"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "speech timeout"
        else -> "error $error"
    }
