package com.novaboard.ime.hotkeys

/**
 * Decides the hotkey row's automatic visibility when an input session starts.
 *
 * The row (ESC / ^C / ^Z / ^A / ^X / ^V / nav keys) earns its screen space in terminal
 * editors, where those chords are the primary reason to use it, so a terminal session
 * starts with the row shown. In normal editors it starts hidden, as before. A manual
 * toggle by the user always wins: once they have toggled the row in this input-view
 * session, the policy returns null and the caller leaves the visibility untouched.
 */
object HotkeyVisibilityPolicy {
    /** True/false to force the row's visibility, or null to leave it as the user set it. */
    fun autoVisible(isTerminalEditor: Boolean, userToggled: Boolean): Boolean? =
        if (userToggled) null else isTerminalEditor
}
