package com.novaboard.ime.suggestion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SuggestionEngineTest {

    @Test
    fun emptyWordUsesPreviousWordBigramsBeforeFrequencyFillers() {
        val suggestions = SuggestionEngine().suggest("", "I")

        assertEquals(listOf("am", "think", "know"), suggestions)
    }

    @Test
    fun completionAlwaysPreservesTheTypedPrefix() {
        val prefix = "th"
        val suggestions = SuggestionEngine().suggest(prefix, null)

        assertTrue(suggestions.any { it.equals(prefix, ignoreCase = true) })
        assertTrue(suggestions.size <= 3)
    }

    @Test
    fun learningAddsAnUnknownWordToFutureCompletions() {
        val engine = SuggestionEngine()

        engine.learn("novaboard")

        assertTrue(engine.suggest("nova", null).contains("novaboard"))
        assertFalse(engine.suggest("n", null).isEmpty())
    }

    @Test
    fun clearingLearnedDataRestoresTheBuiltInDictionary() {
        val engine = SuggestionEngine()
        engine.learn("novaboard")

        engine.clearLearnedData()

        assertFalse(engine.suggest("nova", null).contains("novaboard"))
        assertEquals(listOf("am", "think", "know"), engine.suggest("", "I"))
    }

    @Test
    fun dictionarySnapshotExposesSeedAndLearnedWords() {
        val engine = SuggestionEngine()
        engine.learn("novaboard")

        val snapshot = engine.dictionarySnapshot()

        assertTrue(snapshot.containsKey("the"))
        assertTrue(snapshot.containsKey("novaboard"))
    }

    @Test
    fun dictionarySnapshotTracksClearedLearnedData() {
        val engine = SuggestionEngine()
        engine.learn("novaboard")

        engine.clearLearnedData()

        assertFalse(engine.dictionarySnapshot().containsKey("novaboard"))
    }

    @Test
    fun learnedWordsOutrankMoreFrequentSeededWords() {
        val engine = SuggestionEngine()
        // "the" is the highest-frequency seed word; ensure a learned word wins for the same prefix.
        engine.learn("thunder")

        val suggestions = engine.suggest("th", null)

        assertTrue(suggestions.contains("thunder"))
        assertTrue(suggestions.indexOf("thunder") < suggestions.indexOf("the"))
    }

    @Test
    fun learnedWordsSurfaceAsNextWordPredictions() {
        val engine = SuggestionEngine()
        engine.learn("novaboard")

        val suggestions = engine.suggest("", null)

        assertTrue(suggestions.contains("novaboard"))
    }

    @Test
    fun expandedDictionaryCompletesCommonContentWords() {
        val engine = SuggestionEngine()

        assertTrue(engine.suggest("hosp", null).contains("hospital"))
        assertTrue(engine.suggest("coff", null).contains("coffee"))
        assertTrue(engine.suggest("ban", null).contains("banana"))
    }

    @Test
    fun dictionaryIsSubstantiallyLargerThanTheOriginalSeed() {
        val snapshot = SuggestionEngine().dictionarySnapshot()

        assertTrue(snapshot.size >= 150)
    }
}
