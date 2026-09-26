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

    /**
     * A demand for raw DEL key events — at most ONE per call. Bursts are deliberately not
     * pre-computed ([events] is never > 1): the hold repeat re-measures the buffer on the next
     * tick, so pacing comes from observation, not from an assumed word length. events == 0 means
     * the editor exposed nothing deletable and no probe is warranted.
     */
    data class KeyBurst(val events: Int) : QuickDeleteResult

    /**
     * Nothing to delete or no observable text: the delete is a no-op. No key chord is sent, because
     * browsers bind Ctrl+W to close-tab — ticking it on an empty webview field would close the
     * user's tab on every repeat press.
     */
    data object Idle : QuickDeleteResult
}

/**
 * Routes Deletion Paths either through InputConnection text mutation or, when we cannot prove we
 * own the text before the cursor, as raw KEYCODE_DEL key events.
 *
 * Word-level deletes send DEL key events only, never Ctrl+W: IME-sent ctrl-chords don't reliably
 * reach terminal emulators (Termux), and browsers bind Ctrl+W to close-tab. The only channel every
 * host honors is a DEL key event, so a quick-delete on a host that exposes no buffer still removes
 * exactly one character (a char-DEL), repeated at the hold cadence, rather than risking a close-tab
 * or deleting nothing.
 *
 * The IME cannot tell whose text sits before the cursor, so it must not assume a surrounding-text
 * delete will be honored for committed text. The only channel every host editor honors for
 * foreign/foreign-origin text (pasted, pre-filled, typed by another keyboard, shell history recall)
 * is a DEL key event. We therefore use connection deletes ONLY while we own the text immediately
 * before the cursor (i.e. we just typed it into `currentWord`), and send key events otherwise — the
 * strategy SwiftKey and other robust IMEs use. When a connection delete is attempted but the host
 * ignores it or hides its buffer, deletion still falls back to key events.
 *
 * There is deliberately NO terminal (type-null) check: every editor takes the same measured path.
 * Hosts that ignore connection edits — terminals like Termux — fail the delete verification and
 * fall back to DEL key events, which is exactly what the old type-null branch produced. Dropping
 * the classifier removes the risk of misclassifying web editors (and losing word-by-word there)
 * without changing terminal behavior.
 *
 * KEY BURSTS ARE GONE: the controller never pre-computes "this word = N queued DELs". When a
 * connection delete is not verified it demands exactly ONE DEL key event for this tick
 * ([QuickDeleteResult.KeyBurst] with events <= 1). The hold repeat re-measures on every tick, so
 * deletion paces itself at one character per tick — self-correcting against hosts that delete
 * nothing, one char, or a whole word per event, and stopping mid-word the instant the finger lifts.
 * Same channel and cadence Gboard-style keyboards use; if a word disappears per tick it is because
 * the host deleted it, not because NovaBoard assumed a length.
 */
class DeletionController(
    private val editor: DeletingEditor?,
    private val ownsText: Boolean,
    private val sendKeyDeletes: (count: Int) -> Unit,
) {
    fun backspace(): BackspaceResult {
        if (editor == null) return BackspaceResult.Idle
        if (!ownsText) {
            sendKeyDeletes(1)
            return BackspaceResult.KeyDeleted
        }
        val before = editor.textBeforeCursor(AppConfig.BEFORE_CURSOR_LIMIT).orEmpty()
        val deletionCount = previousCodePointDeletionCount(before)
        if (deletionCount > 0) {
            editor.deleteSurroundingText(deletionCount, 0)
            // We committed this text ourselves (ownsText), and we just asked the host to remove
            // exactly one code point of it — TRUST that delete. Re-reading to verify is what
            // double-deleted on web editors: Chrome serves the PRE-DELETE text on the immediate
            // re-read (device-logged stale buffer, same class as the 2026-09-22 freeze), the
            // verification "fails", and the DEL fallback then removed a SECOND character for a
            // single tap ("ex" -> both gone; "ex " -> only one, because the space cleared
            // ownsText). A raw DEL stays the path only when no delete was issued (empty/hidden
            // buffer, e.g. Termux), where it is the channel the host honors.
            return BackspaceResult.Deleted(deletionCount)
        }
        // Nothing measurable to delete through the connection (hidden or empty buffer): the raw
        // DEL key event is the only channel those editors honor.
        sendKeyDeletes(1)
        return BackspaceResult.KeyDeleted
    }

    /**
     * Did the re-read prove the delete happened? A shorter re-read is a yes. An EQUAL-length
     * re-read is also a yes when the before-read filled the whole window: the read was truncated,
     * so a successful delete just shifts the window and the length cannot drop — only the content
     * moves. A byte-identical re-read means the host ignored the call or its cache is stale; the
     * caller's single-DEL fallback covers both.
     */
    private fun deleteVerified(before: String, after: String, windowLimit: Int): Boolean =
        after.length < before.length || (before.length >= windowLimit && after != before)

    fun quickDelete(): QuickDeleteResult {
        if (editor == null) return QuickDeleteResult.KeyBurst(0)
        // Editors that expose their buffer (the vast majority, terminals included via
        // getSurroundingText) get the word deleted through the
        // connection:
        // atomic (one word vanishes at once) rather than a visible character-by-character stream.
        val direct = editor.textBeforeCursor(AppConfig.BEFORE_CURSOR_LIMIT)
        if (!direct.isNullOrEmpty()) {
            val count = quickDeleteCount(direct)
            if (count > 0) {
                editor.deleteSurroundingText(count, 0)
                val after = editor.textBeforeCursor(AppConfig.BEFORE_CURSOR_LIMIT).orEmpty()
                if (deleteVerified(direct, after, AppConfig.BEFORE_CURSOR_LIMIT)) {
                    // A truncated window cannot show the length drop; the measured count is what
                    // left the buffer.
                    return QuickDeleteResult.Deleted(
                        (direct.length - after.length).takeIf { it > 0 } ?: count
                    )
                }
                // Host ignored the surrounding-text delete: demand ONE DEL for this tick. The
                // next tick re-measures, so whatever the host actually removed is discovered,
                // never assumed — and a pre-computed burst cannot over- or under-delete.
                return QuickDeleteResult.KeyBurst(1)
            }
            return QuickDeleteResult.KeyBurst(0)
        }
        // Direct buffer withheld: try getSurroundingText (webviews expose this even when
        // getTextBeforeCursor is hidden). The surrounding channel can also VERIFY a connection
        // delete — re-reading it shows whether the word actually went — so delete the word
        // atomically and fall back to a DEL burst only when the host ignores the call. Without the
        // verification a transiently-empty direct read (WebView timing) downgrades every word
        // delete to a visible character-by-character burst.
        val observed = editor.surroundingTextBeforeCursor()
        val viaSurrounding = observed.orEmpty()
        val count = if (viaSurrounding.isEmpty()) 0 else quickDeleteCount(viaSurrounding)
        if (count > 0) {
            editor.deleteSurroundingText(count, 0)
            val after = editor.surroundingTextBeforeCursor().orEmpty()
            if (deleteVerified(viaSurrounding, after, AppConfig.SURROUNDING_TEXT_LIMIT)) {
                return QuickDeleteResult.Deleted(
                    (viaSurrounding.length - after.length).takeIf { it > 0 } ?: count
                )
            }
            // Unverified: one DEL this tick; the next tick re-measures (see class doc).
            return QuickDeleteResult.KeyBurst(1)
        }
        // Nothing measurable through either channel. This is NOT proof of an empty field:
        // Chrome's web editors (device log 2026-09-22 22:49, com.chrome.dev) answer "" on BOTH
        // getTextBeforeCursor and getSurroundingText right after a successful
        // deleteSurroundingText, even while the field still holds text — the cache only
        // refreshes once a key event lands. A DEL on a genuinely empty field is a harmless
        // no-op, so when no word can be measured, demand a single-DEL probe with the one channel
        // every host honors; this keeps a held quick-delete making progress instead of freezing.
        return QuickDeleteResult.KeyBurst(1)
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
