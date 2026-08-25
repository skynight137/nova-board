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
 * Routes Deletion Paths either through InputConnection text mutation or, when we cannot prove we
 * own the text before the cursor, as raw KEYCODE_DEL key events.
 *
 * The IME cannot tell whose text sits before the cursor, so it must not assume a surrounding-text
 * delete will be honored for committed text. The only channel every host editor honors for
 * foreign/foreign-origin text (pasted, pre-filled, typed by another keyboard, shell history recall)
 * is a DEL key event. We therefore use connection deletes ONLY while we own the text immediately
 * before the cursor (i.e. we just typed it into `currentWord`), and send key events otherwise — the
 * strategy SwiftKey and other robust IMEs use. When a connection delete is attempted but the host
 * ignores it or hides its buffer, deletion still falls back to key events.
 */
class DeletionController(
    private val editor: DeletingEditor?,
    private val typeNull: Boolean,
    private val ownsText: Boolean,
    private val sendKeyDeletes: (count: Int) -> Unit,
) {
    fun backspace(): BackspaceResult {
        if (editor == null) return BackspaceResult.Idle
        if (typeNull || !ownsText) {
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
        // from extraction. Fall back to a raw DEL key event, the only channel
        // those editors honor.
        sendKeyDeletes(1)
        return BackspaceResult.KeyDeleted
    }

    fun quickDelete(): QuickDeleteResult {
        if (editor == null) return QuickDeleteResult.KeyBurst(0)
        if (typeNull) {
            val observable = editor.textBeforeCursor(BEFORE_CURSOR_LIMIT)
            val events =
                if (observable == null) {
                    KEY_EVENT_QUICK_DELETE_BURST
                } else {
                    quickDeleteCount(observable)
                }
            sendKeyDeletes(events)
            return QuickDeleteResult.KeyBurst(events)
        }
        // Non-type-null editors expose their buffer, so delete the whole word through the
        // connection. This is atomic (one word vanishes at once) rather than a visible
        // character-by-character key-event stream. If the host ignores the delete (or hides its
        // buffer), the length check fails and we fall back to key events below.
        val before = editor.textBeforeCursor(BEFORE_CURSOR_LIMIT).orEmpty()
        val count = quickDeleteCount(before)
        if (count > 0) {
            editor.deleteSurroundingText(count, 0)
            val after = editor.textBeforeCursor(BEFORE_CURSOR_LIMIT).orEmpty()
            if (after.length < before.length) {
                return QuickDeleteResult.Deleted(before.length - after.length)
            }
        }
        if (count == 0) return QuickDeleteResult.KeyBurst(0)
        sendKeyDeletes(KEY_EVENT_QUICK_DELETE_BURST)
        return QuickDeleteResult.KeyBurst(KEY_EVENT_QUICK_DELETE_BURST)
    }

    private companion object {
        const val BEFORE_CURSOR_LIMIT = 128
    }
}
