package com.novaboard.ime.settings

/**
 * Expand/collapse state for the Settings home sections. The home list is long, so
 * sections start collapsed (search still reaches every destination) and the user's
 * toggles are persisted; this object holds the pure state transitions.
 */
object SettingsSections {

    const val KEYBOARD = "keyboard"
    const val APP = "app"

    val ALL: List<String> = listOf(KEYBOARD, APP)

    /** Sections collapsed before the user has toggled anything: all of them. */
    fun defaultCollapsed(): Set<String> = ALL.toSet()

    /** The collapsed set after tapping [key]'s header. */
    fun toggled(collapsed: Set<String>, key: String): Set<String> =
        if (key in collapsed) collapsed - key else collapsed + key

    /** Effective collapsed set: the stored one, or the default when never stored. */
    fun effective(stored: Set<String>?): Set<String> = stored ?: defaultCollapsed()
}
