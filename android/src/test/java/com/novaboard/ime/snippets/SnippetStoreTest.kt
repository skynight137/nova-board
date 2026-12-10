package com.novaboard.ime.snippets

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SnippetStoreTest {

    @Test
    fun encodeDecodeRoundTripsSnippets() {
        val snippets = mapOf("@@email" to "me@example.com", "@@addr" to "Jalan Merdeka 10")

        assertEquals(snippets, SnippetStore.decode(SnippetStore.encode(snippets)))
    }

    @Test
    fun decodeDropsCodesThatCouldNeverBeTypedAsOneWord() {
        val decoded =
            SnippetStore.decode(
                """{"ok@@": "yes", "has space": "no", "dot.code": "no", "x": "no", "blank@@": "  "}"""
            )

        assertEquals(mapOf("ok@@" to "yes"), decoded)
        assertTrue(SnippetStore.decode(null).isEmpty())
        assertTrue(SnippetStore.decode("junk").isEmpty())
    }

    @Test
    fun codeValidationFollowsTheTypingTracker() {
        assertTrue(SnippetStore.isValidCode("@@email"))
        assertTrue(SnippetStore.isValidCode("brb"))
        assertFalse(SnippetStore.isValidCode("x"))
        assertFalse(SnippetStore.isValidCode("two words"))
        assertFalse(SnippetStore.isValidCode("end."))
        assertFalse(SnippetStore.isValidCode("hey!"))
        assertFalse(SnippetStore.isValidCode("a,b"))
    }

    @Test
    fun sortedEntriesAreAlphabeticalByCode() {
        val entries = SnippetStore.sortedEntries(mapOf("zz" to "1", "aa" to "2", "mm" to "3"))

        assertEquals(listOf("aa", "mm", "zz"), entries.map { it.first })
    }
}
