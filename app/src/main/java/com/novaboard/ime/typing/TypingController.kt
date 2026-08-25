package com.novaboard.ime.typing

import com.novaboard.ime.editing.BackspaceResult

/**
 * Android-free holder for the in-flight typing word and the previously committed word.
 *
 * The service performs the actual InputConnection edits, but delegates the bookkeeping here so the
 * word-tracking behavior (append, promote-on-space, shrink-on-backspace, promote-on-pick) can be
 * unit-tested without an InputMethodService. This mirrors the narrow-slice pattern used by
 * [com.novaboard.ime.editing.DeletionController].
 */
class TypingController {
    val currentWord = StringBuilder()
    var previousWord: String? = null
        private set

    fun reset() {
        currentWord.clear()
        previousWord = null
    }

    fun append(text: String) {
        currentWord.append(text)
    }

    /**
     * Promotes the current word to [previousWord] (when non-empty) and clears it — used by the
     * space/comma/period paths that commit the typed word and advance to the next one.
     */
    fun consumeCurrentWord() {
        if (currentWord.isNotEmpty()) previousWord = currentWord.toString()
        currentWord.clear()
    }

    /** Promotes an explicit picked word to [previousWord] and clears the current word. */
    fun advanceTo(word: String) {
        if (word.isNotEmpty()) previousWord = word
        currentWord.clear()
    }

    /** Shrinks or clears the tracked word to reflect what a backspace removed. */
    fun applyBackspace(result: BackspaceResult) {
        when (result) {
            is BackspaceResult.Deleted ->
                repeat(result.utf16Units.coerceAtMost(currentWord.length)) {
                    currentWord.deleteCharAt(currentWord.length - 1)
                }
            BackspaceResult.KeyDeleted -> currentWord.clear()
            BackspaceResult.Idle -> Unit
        }
    }
}
