package com.novaboard.ime.clipboard

/**
 * The clipboard's paste decisions, extracted from the IME service in the same shape as
 * the hotkey controller: every platform effect arrives as a constructor lambda, so the
 * decision logic itself is plain and unit-testable.
 *
 * The service owns the Android pieces — reading the system [android.content.ClipboardManager],
 * committing through the current InputConnection, image commitContent with its permission
 * grant and error toasts, and the history store. This class owns only the choices: which
 * flavor of the current clip to use, when a paste counts as a touch, and when there is
 * nothing to paste.
 */
class ClipboardPasteDispatcher(
    /** A snapshot of the system clipboard's first item, or null when the clip is empty. */
    private val primaryClip: () -> ClipSnapshot?,
    /** Whether an editor is currently connected; a paste with nowhere to go is dropped
     * whole, including its touch. */
    private val editorAvailable: () -> Boolean,
    /** Commits text into the focused editor (with the service's typing-state reset and
     * suggestion refresh); false when there is no live InputConnection. */
    private val commitText: (String) -> Boolean,
    /** Commits a stored image into the editor; the service surfaces failures. */
    private val commitImage: (String?) -> Unit,
    /** Records that a history item was used, restarting its retention clock. */
    private val touchItem: (Long) -> Unit,
) {
    /** What the dispatch decisions need from a clip item: its text flavor and whether it
     * also carries a content URI (the rich-clip signal). */
    data class ClipSnapshot(val text: String?, val hasUriFlavor: Boolean)

    /**
     * Commits the system clipboard's current text flavor into the focused editor. Backs
     * Ctrl+V where a raw chord or an editor-driven paste does the wrong thing: terminals
     * treat ^V as readline's verbatim-quote instead of paste, and some editors chase a
     * rich clip's file flavor and fail instead of pasting its text. Returns false when the
     * clipboard holds no text, so the caller can fall back to its default path.
     */
    fun pastePrimaryClipText(): Boolean {
        val text = primaryClip()?.text
        if (text.isNullOrEmpty()) return false
        return commitText(text)
    }

    /** True when the current clip's first item carries a content URI next to its text. */
    fun primaryClipHasUriFlavor(): Boolean = primaryClip()?.hasUriFlavor == true

    /** Pastes one history item into the editor and counts the paste as a touch, so a clip
     * in active use never ages out under the retention clock. */
    fun pasteItem(item: ClipboardItem) {
        if (!editorAvailable()) return
        when (item.type) {
            ClipType.TEXT -> commitText(item.text ?: "")
            ClipType.IMAGE -> commitImage(item.imageUri)
        }
        touchItem(item.id)
    }
}
