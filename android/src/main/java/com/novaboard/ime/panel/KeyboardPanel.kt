package com.novaboard.ime.panel

import android.view.ViewGroup

/** The lifecycle surface every tool panel (clipboard, emoji, GIF, draft) shares. */
interface KeyboardPanel {

    fun show(target: ViewGroup)

    fun dismiss()

    fun setHotkeysVisible(visible: Boolean)
}

/** A [KeyboardPanel] whose text must survive dismissal — the draft composer. */
interface DraftPanel : KeyboardPanel {

    fun currentText(): String

    fun appendDraft(text: String)
}
