package com.novaboard.ime.hotkeys

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HotkeyVisibilityPolicyTest {
    @Test
    fun terminalSessionStartsWithRowShown() {
        assertEquals(true, HotkeyVisibilityPolicy.autoVisible(isTerminalEditor = true, userToggled = false))
    }

    @Test
    fun normalSessionStartsWithRowHidden() {
        assertEquals(false, HotkeyVisibilityPolicy.autoVisible(isTerminalEditor = false, userToggled = false))
    }

    @Test
    fun userToggleWinsInTerminal() {
        assertNull(HotkeyVisibilityPolicy.autoVisible(isTerminalEditor = true, userToggled = true))
    }

    @Test
    fun userToggleWinsInNormalEditor() {
        assertNull(HotkeyVisibilityPolicy.autoVisible(isTerminalEditor = false, userToggled = true))
    }
}
