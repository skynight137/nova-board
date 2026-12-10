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
    fun decodeToleratesMissingOrMalformedData() {
        assertTrue(WordSetStore.decode(null).isEmpty())
        assertTrue(WordSetStore.decode("").isEmpty())
        assertTrue(WordSetStore.decode("not json").isEmpty())
        assertTrue(WordSetStore.decode("""{"a":1}""").isEmpty())
    }
}
