package com.novaboard.ime.view

import com.novaboard.ime.model.Key
import com.novaboard.ime.model.KeyType
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PopupPolicyTest {
    private fun charKey(popupChars: List<String>) =
        Key(KeyType.CHAR, "e", 'e'.code, popupChars)

    private fun symbolKey(popupChars: List<String>) =
        Key(KeyType.SYMBOLS, "#", '#'.code, popupChars)

    @Test
    fun charKeyWithAccentsOnShowsPopup() {
        assertTrue(shouldShowPopup(charKey(listOf("è", "é")), longPressSymbols = false, accentedCharacters = true))
    }

    @Test
    fun charKeyWithAccentsOffHidesPopupEvenIfLongPressSymbolsOn() {
        assertFalse(shouldShowPopup(charKey(listOf("è", "é")), longPressSymbols = true, accentedCharacters = false))
    }

    @Test
    fun charKeyPopupIndependentOfLongPressSymbols() {
        assertFalse(shouldShowPopup(charKey(listOf("è", "é")), longPressSymbols = false, accentedCharacters = false))
        assertTrue(shouldShowPopup(charKey(listOf("è", "é")), longPressSymbols = true, accentedCharacters = true))
    }

    @Test
    fun symbolKeyShowsPopupOnlyWhenLongPressSymbolsOn() {
        assertTrue(shouldShowPopup(symbolKey(listOf("£", "¥")), longPressSymbols = true, accentedCharacters = true))
        assertTrue(shouldShowPopup(symbolKey(listOf("£", "¥")), longPressSymbols = true, accentedCharacters = false))
        assertFalse(shouldShowPopup(symbolKey(listOf("£", "¥")), longPressSymbols = false, accentedCharacters = true))
    }

    @Test
    fun emptyPopupCharsNeverShowsPopup() {
        assertFalse(shouldShowPopup(charKey(emptyList()), longPressSymbols = true, accentedCharacters = true))
        assertFalse(shouldShowPopup(symbolKey(emptyList()), longPressSymbols = true, accentedCharacters = true))
    }
}
