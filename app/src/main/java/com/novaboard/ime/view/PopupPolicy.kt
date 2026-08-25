package com.novaboard.ime.view

import com.novaboard.ime.model.Key

/**
 * Decides whether a long-press popup should be offered for [key].
 *
 * A single switch ([longPressSymbols]) governs every popup: any key that defines
 * [Key.popupChars] (letter accents such as è/é as well as symbol alternatives such as £/¥)
 * shows its alternates on long-press when the switch is on.
 */
fun shouldShowPopup(
    key: Key,
    longPressSymbols: Boolean,
): Boolean = longPressSymbols && key.popupChars.isNotEmpty()
