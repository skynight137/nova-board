package com.novaboard.ime.testeditor

import org.junit.Assert.assertEquals
import org.junit.Test

class TerminalTextBufferTest {
    @Test
    fun `committed text accumulates in order`() {
        val buffer = TerminalTextBuffer()
        buffer.commit("hello ")
        buffer.commit("brave new world")
        assertEquals("hello brave new world", buffer.text())
    }

    @Test
    fun `deleteBefore trims only the tail`() {
        val buffer = TerminalTextBuffer()
        buffer.commit("hello world")
        buffer.deleteBefore(6)
        assertEquals("hello", buffer.text())
    }

    @Test
    fun `deleteBefore clamps at empty`() {
        val buffer = TerminalTextBuffer()
        buffer.commit("hi")
        buffer.deleteBefore(99)
        assertEquals("", buffer.text())
    }

    @Test
    fun `key events are recorded in order`() {
        val buffer = TerminalTextBuffer()
        buffer.recordKeyEvent("V+CTRL")
        buffer.recordKeyEvent("DEL")
        assertEquals(listOf("V+CTRL", "DEL"), buffer.keyEvents())
    }
}
