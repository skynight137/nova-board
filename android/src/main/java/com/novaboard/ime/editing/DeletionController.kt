package com.novaboard.ime.editing

import com.novaboard.ime.AppConfig

/**
 * The narrow slice of an editor that deletion needs. The service adapts this to the live
 * InputConnection; tests stub it directly, including Type-Null Editors whose textBeforeCursor
 * returns null and whose surrounding-text deletes are ignored by the host.
 */
interface DeletingEditor {
    fun textBeforeCursor(maxChars: Int): String?

    fun deleteSurroundingText(beforeChars: Int, afterChars: Int): Boolean

    /**
     * Text immediately before the cursor obtained via
     * [android.view.inputmethod.InputConnection.getSurroundingText] (null when the host provides
     * none). Some editors — notably webviews — withhold their buffer from [textBeforeCursor] yet
     * still expose it here, so this is the second retrieval channel before falling back to a blind
     * key-event burst.
     */
    fun surroundingTextBeforeCursor(): String? = null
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

    /**
     * No word could be measured (unobservable buffer), so a single standard word-backspace chord
     * (Ctrl+W) was sent — the word-rubout terminals and line editors understand natively. Only
     * ever sent to type-null editors: browsers and normal apps bind Ctrl+W to close-tab.
     */
    data object WordBackspace : QuickDeleteResult

    /**
     * Nothing observable in a normal editor: the delete is a no-op. No key chord is sent,
     * because browsers bind Ctrl+W to close-tab — ticking it on an empty webview field would
     * close the user's tab on every repeat press.
     */
    data object Idle : QuickDeleteResult
}

/**
 * Routes Deletion Paths either through InputConnection text mutation or, when we cannot prove we
 * own the text before the cursor, as raw KEYCODE_DEL key events.
 *
 * [typeNull] gates the Ctrl+W fallback and stays strictly type-null (never the manual Terminal
 * mode preference): browsers bind Ctrl+W to close-tab, so a web terminal wrongly classified as
 * a terminal would close the user's tab on every quick-delete press. Terminal mode therefore
 * only widens the Ctrl+letter chord path, where the worst case is a harmless unhandled chord.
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
    private val sendWordBackspace: () -> Unit = {},
) {
    fun backspace(): BackspaceResult {
        if (editor == null) return BackspaceResult.Idle
        if (typeNull || !ownsText) {
            sendKeyDeletes(1)
            return BackspaceResult.KeyDeleted
        }
        val before = editor.textBeforeCursor(AppConfig.BEFORE_CURSOR_LIMIT).orEmpty()
        val deletionCount = previousCodePointDeletionCount(before)
        if (deletionCount > 0) {
            editor.deleteSurroundingText(deletionCount, 0)
        }
        val after = editor.textBeforeCursor(AppConfig.BEFORE_CURSOR_LIMIT).orEmpty()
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
            val observable = observeText()
            // Terminals and webview inputs (Termux, many AI coding prompts) often withhold their
            // buffer from getTextBeforeCursor (returning null or an empty string).
            // getSurroundingText
            // frequently still exposes it, so we fall back to that before resorting to a word
            // backspace.
            // When the buffer is observable we delete the precise word via DEL key events;
            // otherwise
            // we send the standard word-backspace chord (Ctrl+W) — terminals (bash/readline's
            // unix-word-rubout) delete exactly one word, which stays controllable at the repeat
            // cadence, while a blind DEL burst would remove an uncontrollable number of chars.
            if (observable.isNullOrEmpty()) {
                sendWordBackspace()
                return QuickDeleteResult.WordBackspace
            }
            val events = quickDeleteCount(observable)
            sendKeyDeletes(events)
            return QuickDeleteResult.KeyBurst(events)
        }
        // Non-type-null editors that expose their buffer get the word deleted through the
        // connection:
        // atomic (one word vanishes at once) rather than a visible character-by-character stream.
        val direct = editor.textBeforeCursor(AppConfig.BEFORE_CURSOR_LIMIT)
        if (!direct.isNullOrEmpty()) {
            val count = quickDeleteCount(direct)
            if (count > 0) {
                editor.deleteSurroundingText(count, 0)
                val after = editor.textBeforeCursor(AppConfig.BEFORE_CURSOR_LIMIT).orEmpty()
                if (after.length < direct.length) {
                    return QuickDeleteResult.Deleted(direct.length - after.length)
                }
                // Host ignored the surrounding-text delete but its buffer is visible: send exactly
                // the
                // observed word length as DEL key events so a word still goes at a time.
                sendKeyDeletes(count)
                return QuickDeleteResult.KeyBurst(count)
            }
            return QuickDeleteResult.KeyBurst(0)
        }
        // Direct buffer withheld: try getSurroundingText (webviews expose this even when
        // getTextBeforeCursor is hidden). A connection delete can't be verified when the buffer is
        // hidden, so delete the observed word via DEL key events rather than silently doing
        // nothing.
        val viaSurrounding = editor.surroundingTextBeforeCursor()
        val count = if (viaSurrounding.isNullOrEmpty()) 0 else quickDeleteCount(viaSurrounding)
        if (count > 0) {
            sendKeyDeletes(count)
            return QuickDeleteResult.KeyBurst(count)
        }
        // Nothing observable in a normal editor: no-op. The word-backspace chord (Ctrl+W) is
        // reserved for type-null editors because browsers and normal apps bind it to close-tab —
        // sending it on an empty webview field would close the user's tab on every repeat tick.
        return QuickDeleteResult.Idle
    }

    /**
     * Prefer [DeletingEditor.textBeforeCursor]; fall back to
     * [DeletingEditor.surroundingTextBeforeCursor].
     */
    private fun observeText(): String? {
        val direct = editor?.textBeforeCursor(AppConfig.BEFORE_CURSOR_LIMIT)
        if (!direct.isNullOrEmpty()) return direct
        return editor?.surroundingTextBeforeCursor()
    }
}
