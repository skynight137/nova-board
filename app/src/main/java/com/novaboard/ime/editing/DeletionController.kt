package com.novaboard.ime.editing

/**
 * The narrow slice of an editor that deletion needs. The service adapts this
 * to the live InputConnection; tests stub it directly, including Type-Null
 * Editors whose textBeforeCursor returns null and whose surrounding-text
 * deletes are ignored by the host.
 */
interface DeletingEditor {
    fun textBeforeCursor(maxChars: Int): String?

    fun deleteSurroundingText(beforeChars: Int, afterChars: Int): Boolean
}

/** What a single backspace did, so the caller can maintain its tracked word. */
sealed interface BackspaceResult {
    /** Removed utf16Units through the connection; shrink the tracked word by that much. */
    data class Deleted(
        val utf16Units: Int,
    ) : BackspaceResult

    /** Removed text via key events; the tracked word is no longer knowable. */
    data object KeyDeleted : BackspaceResult

    /** Nothing before the cursor to remove. */
    data object Idle : BackspaceResult
}

/** What a word-level quick delete did. */
sealed interface QuickDeleteResult {
    data class Deleted(
        val utf16Units: Int,
    ) : QuickDeleteResult

    data class KeyBurst(
        val events: Int,
    ) : QuickDeleteResult
}

/**
 * Key-event burst size for quick delete in a Type-Null Editor where the text
 * before the cursor cannot be observed. Bounded so an unobservable buffer
 * cannot trigger an unbounded run of deletes.
 */
const val KEY_EVENT_QUICK_DELETE_BURST = 10

/**
 * Routes Deletion Paths either through InputConnection text mutation or, in
 * Type-Null Editors, as raw KEYCODE_DEL key events.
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
        val textBeforeCursor = editor.textBeforeCursor(BEFORE_CURSOR_LIMIT).orEmpty()
        val deletionCount = previousCodePointDeletionCount(textBeforeCursor)
        if (deletionCount == 0) return BackspaceResult.Idle
        editor.deleteSurroundingText(deletionCount, 0)
        return BackspaceResult.Deleted(deletionCount)
    }

    fun quickDelete(): QuickDeleteResult {
        if (editor == null) return QuickDeleteResult.KeyBurst(0)
        if (!typeNull) {
            val count = previousWordDeletionCount(editor.textBeforeCursor(BEFORE_CURSOR_LIMIT).orEmpty())
            if (count > 0) {
                editor.deleteSurroundingText(count, 0)
                return QuickDeleteResult.Deleted(count)
            }
            return QuickDeleteResult.KeyBurst(0)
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
