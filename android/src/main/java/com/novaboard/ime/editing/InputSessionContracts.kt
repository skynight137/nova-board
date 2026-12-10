package com.novaboard.ime.editing

/**
 * Pure acceptance rules for callbacks that can outlive an editor or recognizer. The service remains
 * the owner of the actual session and recognizer counters.
 */
fun acceptsInputSessionResult(
    resultSession: Long,
    activeSession: Long,
    resultRecognizer: Long,
    activeRecognizer: Long,
): Boolean = resultSession == activeSession && resultRecognizer == activeRecognizer

fun shouldResetTrackedTyping(
    oldSelectionStart: Int,
    oldSelectionEnd: Int,
    newSelectionStart: Int,
    newSelectionEnd: Int,
    trackedWord: String,
    textBeforeCursor: String,
    previousWord: String? = null,
): Boolean {
    if (oldSelectionStart == newSelectionStart && oldSelectionEnd == newSelectionEnd) {
        return false
    }
    if (trackedWord.isNotEmpty()) return !textBeforeCursor.endsWith(trackedWord)
    // The tracked word is empty. When a word was just promoted to previousWord by our
    // own word-boundary commit (space, punctuation, Enter), the selection change that
    // commit causes must not wipe the promotion again — the cursor still sits right
    // after the promoted word plus its separator(s). Any other position (the user
    // tapped elsewhere, the editor rewrote the text) invalidates the tracked context.
    if (previousWord.isNullOrEmpty()) return true
    val core = textBeforeCursor.trimEnd(' ', '\n', ',', '.', '!', '?', ';', ':')
    return !core.endsWith(previousWord)
}
