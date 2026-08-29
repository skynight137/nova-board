package com.novaboard.ime.hotkeys

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HotkeyLayoutStoreTest {
    @Test
    fun defaultOrderContainsEveryStandardHotkey() {
        assertEquals(StandardHotkey.DEFAULT_ORDER.toSet(), StandardHotkey.entries.toSet())
    }

    @Test
    fun blankPrefReturnsDefaultOrder() {
        assertEquals(StandardHotkey.DEFAULT_ORDER, HotkeyLayoutStore.parseOrder(null))
        assertEquals(StandardHotkey.DEFAULT_ORDER, HotkeyLayoutStore.parseOrder("   "))
    }

    @Test
    fun parsesShownTokensInOrderAndOmitsHidden() {
        val parsed = HotkeyLayoutStore.parseOrder("del,esc,ctrl")
        // Only the stored (shown) tokens are returned, in order; hidden hotkeys are absent.
        assertEquals(
            listOf(StandardHotkey.DEL, StandardHotkey.ESC, StandardHotkey.CTRL),
            parsed,
        )
        assertTrue(parsed.contains(StandardHotkey.DEL))
        assertFalse(parsed.contains(StandardHotkey.PGDN))
    }

    @Test
    fun unknownTokensAreIgnored() {
        assertEquals(
            listOf(StandardHotkey.ESC, StandardHotkey.TAB),
            HotkeyLayoutStore.parseOrder("esc,tab,bogus"),
        )
    }

    @Test
    fun serializeRoundTrips() {
        val order = listOf(StandardHotkey.F5, StandardHotkey.CTRL, StandardHotkey.ESC)
        assertEquals("f5,ctrl,esc", HotkeyLayoutStore.serializeOrder(order))
        assertEquals(order, HotkeyLayoutStore.parseOrder(HotkeyLayoutStore.serializeOrder(order)))
    }
}
