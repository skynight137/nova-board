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
    fun bigramEncodeDecodeRoundTripsPairs() {
        val bigrams = mapOf("selamat" to mapOf("pagi" to 7, "makan" to 2), "terima" to mapOf("kasih" to 3))

        assertEquals(
            bigrams,
            PersonalDictionaryStore.decodeBigrams(PersonalDictionaryStore.encodeBigrams(bigrams)),
        )
    }

    @Test
    fun bigramDecodeDropsInvalidEntries() {
        val decoded =
            PersonalDictionaryStore.decodeBigrams(
                """{"a": {"pagi": 3}, "selamat": {"pagi": 0, "makan": 2}, "kosong": {}}"""
            )

        assertEquals(mapOf("selamat" to mapOf("makan" to 2)), decoded)
        assertTrue(PersonalDictionaryStore.decodeBigrams(null).isEmpty())
        assertTrue(PersonalDictionaryStore.decodeBigrams("junk").isEmpty())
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

    @Test
    fun addWordBoostsToManualCountWithoutLowering() {
        val words = mapOf("zebra" to 5, "yak" to 80)

        assertEquals(50, PersonalDictionaryStore.addWord(words, "zebra")["zebra"])
        assertEquals(80, PersonalDictionaryStore.addWord(words, "yak")["yak"])
        assertEquals(50, PersonalDictionaryStore.addWord(words, "new")["new"])
    }

    @Test
    fun purgeFromBigramsRemovesEveryPairInvolvingTheWord() {
        val bigrams =
            mapOf(
                "selamat" to mapOf("pagi" to 5, "malam" to 2),
                "pagi" to mapOf("selamat" to 1),
                "terima" to mapOf("kasih" to 9),
            )

        assertEquals(
            mapOf("selamat" to mapOf("malam" to 2), "terima" to mapOf("kasih" to 9)),
            PersonalDictionaryStore.purgeFromBigrams(bigrams, "pagi"),
        )
    }

    @Test
    fun sortedBigramEntriesOrdersByCountThenPairAlphabetically() {
        val sorted =
            PersonalDictionaryStore.sortedBigramEntries(
                mapOf(
                    "selamat" to mapOf("pagi" to 5, "malam" to 5),
                    "terima" to mapOf("kasih" to 9),
                    "apa" to mapOf("kabar" to 1),
                )
            )

        assertEquals(
            listOf(
                Triple("terima", "kasih", 9),
                Triple("selamat", "malam", 5),
                Triple("selamat", "pagi", 5),
                Triple("apa", "kabar", 1),
            ),
            sorted,
        )
    }
}
