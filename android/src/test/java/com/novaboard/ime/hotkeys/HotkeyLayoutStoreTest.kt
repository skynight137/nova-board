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
    fun blankPrefReturnsFreshInstallSet() {
        // A fresh install shows every standard hotkey, including the one-tap control keys: they are
        // the replacement for the removed Terminal-mode setting, so ^C must work without setup.
        assertEquals(StandardHotkey.DEFAULT_SHOWN, HotkeyLayoutStore.parseOrder(null))
        assertEquals(StandardHotkey.DEFAULT_SHOWN, HotkeyLayoutStore.parseOrder("   "))
        assertTrue(StandardHotkey.DEFAULT_SHOWN.contains(StandardHotkey.CTRL_C))
    }

    @Test
    fun defaultOrderListsControlKeysAfterTheClassicOnes() {
        // Order matters: DEFAULT_ORDER drives the Hotkey Order page, so the ^C/^Z/... keys sort
        // after everything a user already knows.
        assertTrue(StandardHotkey.DEFAULT_ORDER.containsAll(StandardHotkey.entries))
        assertEquals(controlKeys(), StandardHotkey.DEFAULT_ORDER.takeLast(controlKeys().size))
    }

    @Test
    fun newFunctionKeysShipHiddenButSelectable() {
        // The fresh-install row stays lean: F1-F4, F6-F12 and INS exist (tickable on the Hotkey
        // Order page, draggable into the row) but are NOT shown by default. F5 keeps its
        // historical spot so upgraders see no change until they opt in.
        val hidden =
            setOf(
                StandardHotkey.F1,
                StandardHotkey.F2,
                StandardHotkey.F3,
                StandardHotkey.F4,
                StandardHotkey.F6,
                StandardHotkey.INS,
            )
        assertTrue(hidden.all { it in StandardHotkey.DEFAULT_ORDER })
        assertTrue(hidden.none { it in StandardHotkey.DEFAULT_SHOWN })
        assertTrue(StandardHotkey.F5 in StandardHotkey.DEFAULT_SHOWN)
        // DEFAULT_SHOWN preserves DEFAULT_ORDER's relative order.
        assertEquals(
            StandardHotkey.DEFAULT_ORDER.filter { it in StandardHotkey.DEFAULT_SHOWN },
            StandardHotkey.DEFAULT_SHOWN,
        )
    }

    @Test
    fun addedFunctionKeysParseAndRoundTrip() {
        val parsed = HotkeyLayoutStore.parseOrder("f1,f12,ins,f10")
        assertEquals(
            listOf(
                StandardHotkey.F1,
                StandardHotkey.F12,
                StandardHotkey.INS,
                StandardHotkey.F10,
            ),
            parsed,
        )
        assertEquals("f1,f12,ins,f10", HotkeyLayoutStore.serializeOrder(parsed))
    }

    @Test
    fun controlKeysRoundTripThroughStorage() {
        val order = StandardHotkey.DEFAULT_SHOWN
        assertEquals(order, HotkeyLayoutStore.parseOrder(HotkeyLayoutStore.serializeOrder(order)))
    }

    @Test
    fun controlKeysMapToTheirLetters() {
        assertEquals('c', HotkeyAction.CTRL_C.controlChar)
        assertEquals('z', HotkeyAction.CTRL_Z.controlChar)
        assertEquals('a', HotkeyAction.CTRL_A.controlChar)
        assertEquals('x', HotkeyAction.CTRL_X.controlChar)
        assertEquals('v', HotkeyAction.CTRL_V.controlChar)
        // Classic keys carry no control char, so they keep their existing dispatch behaviour.
        assertEquals(null, HotkeyAction.ESC.controlChar)
    }

    private fun controlKeys() = StandardHotkey.entries.filter { it.token.startsWith("ctrl_") }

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
