package com.novaboard.ime.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WordSetStoreTest {

    @Test
    fun encodeDecodeRoundTripsSorted() {
        val words = setOf("zebra", "apple", "mango")

        assertEquals(words, WordSetStore.decode(WordSetStore.encode(words)))
        assertEquals("""["apple","mango","zebra"]""", WordSetStore.encode(words))
    }

    @Test
    fun decodeDropsJunkAndShortEntries() {
        assertEquals(
            setOf("coffee"),
            WordSetStore.decode("""["Coffee", "x", "", 42, null]"""),
        )
    }

    @Test
    fun normalizeWordAcceptsSingleWordsAndRejectsTheRest() {
        assertEquals("coffee", WordSetStore.normalizeWord("  Coffee "))
        assertEquals("don't", WordSetStore.normalizeWord("don't"))
        assertEquals(null, WordSetStore.normalizeWord("x"))
        assertEquals(null, WordSetStore.normalizeWord("two words"))
        assertEquals(null, WordSetStore.normalizeWord("42"))
        assertEquals(null, WordSetStore.normalizeWord("   "))
    }

    @Test
    fun decodeToleratesMissingOrMalformedData() {
        assertTrue(WordSetStore.decode(null).isEmpty())
        assertTrue(WordSetStore.decode("").isEmpty())
        assertTrue(WordSetStore.decode("not json").isEmpty())
        assertTrue(WordSetStore.decode("""{"a":1}""").isEmpty())
    }
}
