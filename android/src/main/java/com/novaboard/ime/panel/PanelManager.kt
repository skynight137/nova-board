package com.novaboard.ime.panel

/**
 * Owns the four tool panels' references and their lifecycle, so the service only constructs panels
 * and routes input to them.
 *
 * The draft composer's text is stashed whenever panels are torn down together and restored when the
 * composer next opens; inserting the draft consumes the buffer instead. Individual dismissals
 * mirror the service's historical behaviour exactly (an input-session reset drops
 * clipboard/emoji/GIF but leaves the composer alone).
 */
class PanelManager<C : KeyboardPanel, E : KeyboardPanel, G : KeyboardPanel, D : DraftPanel> {

    var clipboard: C? = null
        private set

    var emoji: E? = null
        private set

    var gif: G? = null
        private set

    var draft: D? = null
        private set

    /** The draft text stashed at the last teardown; restored on the composer's next open. */
    var draftBuffer: String = ""
        private set

    val anyOpen: Boolean
        get() = clipboard != null || emoji != null || gif != null || draft != null

    fun attachClipboard(panel: C) {
        clipboard = panel
    }

    fun attachEmoji(panel: E) {
        emoji = panel
    }

    fun attachGif(panel: G) {
        gif = panel
    }

    fun attachDraft(panel: D) {
        draft = panel
    }

    fun dismissClipboard() {
        clipboard?.dismiss()
        clipboard = null
    }

    fun dismissEmoji() {
        emoji?.dismiss()
        emoji = null
    }

    fun dismissGif() {
        gif?.dismiss()
        gif = null
    }

    fun dismissDraft() {
        draft?.dismiss()
        draft = null
    }

    /** Preserve the composer's current text in [draftBuffer] (no-op without a composer). */
    fun stashDraft() {
        draft?.let { draftBuffer = it.currentText() }
    }

    /** Dismiss every open panel so switching tools starts the next one from a clean state. */
    fun dismissAll() {
        stashDraft()
        dismissClipboard()
        dismissGif()
        dismissEmoji()
        dismissDraft()
    }

    /** The draft was inserted into the editor: the buffer is spent and the composer closes. */
    fun consumeDraft() {
        draftBuffer = ""
        dismissDraft()
    }

    /** Mirror the main keyboard's hotkey-row visibility onto every open panel. */
    fun setHotkeysVisible(visible: Boolean) {
        clipboard?.setHotkeysVisible(visible)
        draft?.setHotkeysVisible(visible)
        gif?.setHotkeysVisible(visible)
        emoji?.setHotkeysVisible(visible)
    }
}
