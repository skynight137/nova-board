package com.novaboard.ime.view

import com.novaboard.ime.model.Key
import com.novaboard.ime.model.KeyType
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PopupPolicyTest {
    private fun key(type: KeyType, popupChars: List<String>) =
        Key(type, "x", 'x'.code, popupChars)

    @Test
    fun popupShowsForAnyKeyWithAlternatesWhenEnabled() {
        assertTrue(shouldShowPopup(key(KeyType.CHAR, listOf("è", "é")), longPressSymbols = true))
        assertTrue(shouldShowPopup(key(KeyType.SYMBOLS, listOf("£", "¥")), longPressSymbols = true))
    }

    @Test
    fun popupHiddenWhenSwitchOff() {
        assertFalse(shouldShowPopup(key(KeyType.CHAR, listOf("è", "é")), longPressSymbols = false))
        assertFalse(shouldShowPopup(key(KeyType.SYMBOLS, listOf("£", "¥")), longPressSymbols = false))
    }

    @Test
    fun emptyAlternatesNeverShowPopup() {
        assertFalse(shouldShowPopup(key(KeyType.CHAR, emptyList()), longPressSymbols = true))
        assertFalse(shouldShowPopup(key(KeyType.SYMBOLS, emptyList()), longPressSymbols = true))
    }
}
