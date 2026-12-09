package com.novaboard.ime.editing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InputSessionStateTest {

    @Test
    fun startsAtTokenZeroWithNoSelection() {
        val state = InputSessionState()

        assertEquals(0L, state.token)
        assertEquals(-1, state.selectionStart)
        assertEquals(-1, state.selectionEnd)
        assertFalse(state.hasSelection)
        assertTrue(state.isCurrent(0L))
    }

    @Test
    fun advanceIncrementsTokenAndInvalidatesCapturedTokens() {
        val state = InputSessionState()
        val captured = state.token

        state.advance()

        assertEquals(captured + 1, state.token)
        assertFalse(state.isCurrent(captured))
        assertTrue(state.isCurrent(state.token))
    }

    @Test
    fun advanceClearsSelection() {
        val state = InputSessionState()
        state.updateSelection(2, 7)

        state.advance()

        assertEquals(-1, state.selectionStart)
        assertEquals(-1, state.selectionEnd)
        assertFalse(state.hasSelection)
    }

    @Test
    fun hasSelectionOnlyForValidForwardRange() {
        val state = InputSessionState()

        state.updateSelection(3, 3)
        assertFalse(state.hasSelection)

        state.updateSelection(3, 5)
        assertTrue(state.hasSelection)

        state.updateSelection(-1, 5)
        assertFalse(state.hasSelection)
    }

    @Test
    fun collapseSelectionToEndLeavesCaretAtSelectionEnd() {
        val state = InputSessionState()
        state.updateSelection(2, 7)

        state.collapseSelectionToEnd()

        assertEquals(7, state.selectionStart)
        assertEquals(7, state.selectionEnd)
        assertFalse(state.hasSelection)
    }
}
