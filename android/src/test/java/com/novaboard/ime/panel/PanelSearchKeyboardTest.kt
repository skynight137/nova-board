package com.novaboard.ime.panel

import com.novaboard.ime.hotkeys.HotkeyAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PanelSearchKeyboardTest {
    @Test
    fun `ctrl shortcuts map to context-menu ids`() {
        assertEquals(android.R.id.selectAll, PanelSearchKeyboard.resolveCtrlShortcut('a'))
        assertEquals(android.R.id.selectAll, PanelSearchKeyboard.resolveCtrlShortcut('A'))
        assertEquals(android.R.id.copy, PanelSearchKeyboard.resolveCtrlShortcut('c'))
        assertEquals(android.R.id.cut, PanelSearchKeyboard.resolveCtrlShortcut('x'))
        assertEquals(android.R.id.paste, PanelSearchKeyboard.resolveCtrlShortcut('v'))
    }

    @Test
    fun `non-shortcut characters have no mapping`() {
        assertNull(PanelSearchKeyboard.resolveCtrlShortcut('z'))
        assertNull(PanelSearchKeyboard.resolveCtrlShortcut('1'))
        assertNull(PanelSearchKeyboard.resolveCtrlShortcut(' '))
    }

    @Test
    fun `tab hotkey inserts a single space`() {
        assertEquals(" ", PanelSearchKeyboard.searchHotkeyInsertText(HotkeyAction.TAB))
    }

    @Test
    fun `caret hotkeys have no inline insert text`() {
        assertNull(PanelSearchKeyboard.searchHotkeyInsertText(HotkeyAction.ESC))
        assertNull(PanelSearchKeyboard.searchHotkeyInsertText(HotkeyAction.DEL))
        assertNull(PanelSearchKeyboard.searchHotkeyInsertText(HotkeyAction.HOME))
        assertNull(PanelSearchKeyboard.searchHotkeyInsertText(HotkeyAction.END))
        assertNull(PanelSearchKeyboard.searchHotkeyInsertText(HotkeyAction.PGUP))
        assertNull(PanelSearchKeyboard.searchHotkeyInsertText(HotkeyAction.PGDN))
    }
}
