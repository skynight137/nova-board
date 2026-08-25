package com.novaboard.ime.view

import com.novaboard.ime.model.Key
import com.novaboard.ime.model.KeyType

/**
 * Decides whether a long-press popup should be offered for [key].
 *
 * The two flags are intentionally decoupled: accented-character popups on letter keys
 * ([KeyType.CHAR]) are governed solely by [accentedCharacters], while popups on symbol and
 * number keys are governed solely by [longPressSymbols]. Neither flag gates the other.
 */
fun shouldShowPopup(
    key: Key,
    longPressSymbols: Boolean,
    accentedCharacters: Boolean,
): Boolean {
    if (key.popupChars.isEmpty()) return false
    return if (key.type == KeyType.CHAR) accentedCharacters else longPressSymbols
}
