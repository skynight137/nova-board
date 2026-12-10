package com.novaboard.ime.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalDictionaryStoreTest {

    @Test
    fun encodeDecodeRoundTripsWords() {
        val words = mapOf("halo" to 25, "terima" to 10, "kasih" to 5)

        assertEquals(words, PersonalDictionaryStore.decode(PersonalDictionaryStore.encode(words)))
    }

    @Test
    fun decodeDropsInvalidEntries() {
        val decoded = PersonalDictionaryStore.decode("""{"a": 5, "ok": 3, "zero": 0, "neg": -2}""")

        assertEquals(mapOf("ok" to 3), decoded)
    }

    @Test
    fun decodeOfMissingOrMalformedDataIsEmpty() {
        assertTrue(PersonalDictionaryStore.decode(null).isEmpty())
        assertTrue(PersonalDictionaryStore.decode("").isEmpty())
        assertTrue(PersonalDictionaryStore.decode("not json").isEmpty())
        assertTrue(PersonalDictionaryStore.decode("[1,2]").isEmpty())
    }

    @Test
    fun sortedEntriesOrdersByCountDescendingThenAlphabetically() {
        val sorted =
            PersonalDictionaryStore.sortedEntries(
                mapOf("beta" to 10, "alpha" to 10, "gamma" to 30, "delta" to 1)
            )

        assertEquals(
            listOf("gamma" to 30, "alpha" to 10, "beta" to 10, "delta" to 1),
            sorted,
        )
    }
}
