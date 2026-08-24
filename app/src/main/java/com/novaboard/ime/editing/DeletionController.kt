package com.novaboard.ime.editing

/**
 * The narrow slice of an editor that deletion needs. The service adapts this to the live
 * InputConnection; tests stub it directly, including Type-Null Editors whose textBeforeCursor
 * returns null and whose surrounding-text deletes are ignored by the host.
 */
interface DeletingEditor {
    fun textBeforeCursor(maxChars: Int): String?

    fun deleteSurroundingText(beforeChars: Int, afterChars: Int): Boolean
}

/** What a single backspace did, so the caller can maintain its tracked word. */
sealed interface BackspaceResult {
    /** Removed utf16Units through the connection; shrink the tracked word by that much. */
    data class Deleted(val utf16Units: Int) : BackspaceResult

    /** Removed text via key events; the tracked word is no longer knowable. */
    data object KeyDeleted : BackspaceResult

    /** Nothing before the cursor to remove. */
    data object Idle : BackspaceResult
}

/** What a word-level quick delete did. */
sealed interface QuickDeleteResult {
    data class Deleted(val utf16Units: Int) : QuickDeleteResult

    data class KeyBurst(val events: Int) : QuickDeleteResult
}

/**
 * Key-event burst size for quick delete in a Type-Null Editor where the text before the cursor
 * cannot be observed. Bounded so an unobservable buffer cannot trigger an unbounded run of deletes.
 */
const val KEY_EVENT_QUICK_DELETE_BURST = 10

/**
 * Routes Deletion Paths either through InputConnection text mutation or, in Type-Null Editors, as
 * raw KEYCODE_DEL key events. Connection deletes are verified by re-reading the buffer; when the
 * host ignores them or hides the buffer (text inserted by key events, e.g. shell history recall),
 * deletion falls back to key events.
 */
class DeletionController(
    private val editor: DeletingEditor?,
    private val typeNull: Boolean,
    private val sendKeyDeletes: (count: Int) -> Unit,
) {
    fun backspace(): BackspaceResult {
        if (editor == null) return BackspaceResult.Idle
        if (typeNull) {
            sendKeyDeletes(1)
            return BackspaceResult.KeyDeleted
        }
        val before = editor.textBeforeCursor(BEFORE_CURSOR_LIMIT).orEmpty()
        val deletionCount = previousCodePointDeletionCount(before)
        if (deletionCount > 0) {
            editor.deleteSurroundingText(deletionCount, 0)
        }
        val after = editor.textBeforeCursor(BEFORE_CURSOR_LIMIT).orEmpty()
        if (after.length < before.length) {
            return BackspaceResult.Deleted(before.length - after.length)
        }
        // The host ignored the surrounding-text delete or hides its buffer
        // from extraction. This is how text inserted by key events (shell
        // history recall, terminal line editing) looks to us: fall back to a
        // raw DEL key event, the only channel those editors honor.
        sendKeyDeletes(1)
        return BackspaceResult.KeyDeleted
    }

    fun quickDelete(): QuickDeleteResult {
        if (editor == null) return QuickDeleteResult.KeyBurst(0)
        if (!typeNull) {
            val before = editor.textBeforeCursor(BEFORE_CURSOR_LIMIT).orEmpty()
            val count = previousWordDeletionCount(before)
            if (count > 0) {
                editor.deleteSurroundingText(count, 0)
                val after = editor.textBeforeCursor(BEFORE_CURSOR_LIMIT).orEmpty()
                if (after.length < before.length) {
                    return QuickDeleteResult.Deleted(before.length - after.length)
                }
            }
            sendKeyDeletes(KEY_EVENT_QUICK_DELETE_BURST)
            return QuickDeleteResult.KeyBurst(KEY_EVENT_QUICK_DELETE_BURST)
        }
        val observable = editor.textBeforeCursor(BEFORE_CURSOR_LIMIT)
        val events =
            if (observable == null) {
                KEY_EVENT_QUICK_DELETE_BURST
            } else {
                previousWordDeletionCount(observable)
            }
        sendKeyDeletes(events)
        return QuickDeleteResult.KeyBurst(events)
    }

    private companion object {
        const val BEFORE_CURSOR_LIMIT = 128
    }
}
