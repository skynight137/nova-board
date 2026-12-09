package com.novaboard.ime.editing

/**
 * The input session's identity and selection, extracted from the IME service as a plain holder in
 * the narrow-slice pattern of [com.novaboard.ime.typing.TypingController].
 *
 * The token is the staleness guard for every async callback the service posts (GIF downloads,
 * cursor/delete repeats, voice results): a callback captures the token when it is scheduled and
 * only delivers while [isCurrent] still holds. The selection mirrors the editor's last reported
 * selection, which the backspace path consults to decide between deleting a selection and
 * deleting a character. Both used to be loose fields mutated from a half-dozen lifecycle and
 * callback sites; keeping them here makes the reset/update rules unit-testable and gives the
 * next reader one place to check.
 */
class InputSessionState {
    /** Monotonic session identity; see the class doc for the staleness-guard contract. */
    var token: Long = 0L
        private set

    var selectionStart: Int = -1
        private set

    var selectionEnd: Int = -1
        private set

    /** True when the editor reports a real (non-collapsed, valid) selection range. */
    val hasSelection: Boolean
        get() = selectionStart >= 0 && selectionEnd > selectionStart

    /** Whether [candidate] — a token captured earlier — still names the live session. */
    fun isCurrent(candidate: Long): Boolean = candidate == token

    /** Starts a new session: the token advances (staleness-invalidating old callbacks) and the
     * selection is forgotten, matching the service's reset-on-start/finish behavior. */
    fun advance() {
        token++
        clearSelection()
    }

    /** Records the editor's newly reported selection. */
    fun updateSelection(start: Int, end: Int) {
        selectionStart = start
        selectionEnd = end
    }

    fun clearSelection() {
        selectionStart = -1
        selectionEnd = -1
    }

    /** Collapses the selection to its end — after a selection delete, the caret sits there. */
    fun collapseSelectionToEnd() {
        selectionStart = selectionEnd
    }
}
