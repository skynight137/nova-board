package com.novaboard.ime.suggestion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguagePackTest {

    @Test
    fun parsesBigramLines() {
        val parsed = BigramParser.parse("yang\tsama,sangat,paling\nterima\tkasih\n")

        assertEquals(
            mapOf("yang" to listOf("sama", "sangat", "paling"), "terima" to listOf("kasih")),
            parsed,
        )
    }

    @Test
    fun bigramParserSkipsCommentsBlanksAndMalformedLines() {
        val parsed = BigramParser.parse("# comment\n\nno-tab-here\nword\t\nok\tfine,good\n")

        assertEquals(mapOf("ok" to listOf("fine", "good")), parsed)
    }

    @Test
    fun parsesWordFrequencyLines() {
        val parsed = DictionaryParser.parse("yang 97\ndan 96\nthe 100\n")

        assertEquals(mapOf("yang" to 97, "dan" to 96, "the" to 100), parsed)
    }

    @Test
    fun skipsCommentsBlanksAndMalformedLines() {
        val parsed =
            DictionaryParser.parse(
                "# header comment\n" +
                    "\n" +
                    "kata\n" +
                    "kata dua\n" +
                    "nol 0\n" +
                    "negatif -3\n" +
                    "valid 42\n"
            )

        assertEquals(mapOf("valid" to 42), parsed)
    }

    @Test
    fun voiceLanguageTagFollowsTheFirstEnabledPack() {
        assertEquals(
            "en-US",
            preferredVoiceLanguageTag(listOf(LanguagePack.ENGLISH, LanguagePack.INDONESIAN)),
        )
        assertEquals("id-ID", preferredVoiceLanguageTag(listOf(LanguagePack.INDONESIAN)))
        assertEquals(null, preferredVoiceLanguageTag(emptyList()))
    }

    @Test
    fun keepsMultiWordTokensIntact() {
        val parsed = DictionaryParser.parse("thank you 55\n")

        assertTrue(parsed.containsKey("thank you"))
    }

    @Test
    fun wordListParserSkipsCommentsAndLowercases() {
        val parsed = WordListParser.parse("# header\nCoffee\n\n  banana \n#tail\n")

        assertEquals(setOf("coffee", "banana"), parsed)
    }
}
