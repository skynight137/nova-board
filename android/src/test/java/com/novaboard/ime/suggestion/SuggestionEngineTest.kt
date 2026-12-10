package com.novaboard.ime.suggestion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SuggestionEngineTest {

    /** A small stand-in for a bundled language pack. */
    private fun testPack(): Map<String, Int> =
        mapOf(
            "the" to 100,
            "am" to 50,
            "think" to 49,
            "know" to 48,
            "hospital" to 40,
            "coffee" to 39,
            "banana" to 38,
        )

    private fun engineWithPack(): SuggestionEngine =
        SuggestionEngine().apply { setBaseDictionaries(listOf(testPack())) }

    @Test
    fun emptyWordUsesPreviousWordBigramsBeforeFrequencyFillers() {
        val engine =
            SuggestionEngine().apply {
                setBaseDictionaries(listOf(testPack()))
                setBaseBigrams(mapOf("i" to listOf("am", "think", "know")))
            }

        assertEquals(listOf("am", "think", "know"), engine.suggest("", "I"))
    }

    @Test
    fun noLoadedBigramsMeansPredictionsFallBackToFrequentWords() {
        val suggestions = engineWithPack().suggest("", "I")

        assertEquals(listOf("the", "am", "think"), suggestions)
    }

    @Test
    fun learningIgnoresPureSymbolStrings() {
        val engine = engineWithPack()
        engine.learn("❤️")
        engine.learn("!!!")

        assertFalse(engine.personalWords().keys.any { it.none { c -> c.isLetter() } })
    }

    @Test
    fun correctionFindsTranspositionsAndSingleEdits() {
        val engine = engineWithPack()

        assertEquals("the", engine.findCorrection("teh"))
        assertEquals("think", engine.findCorrection("thikn"))
        assertEquals("coffee", engine.findCorrection("cofee"))
        assertEquals("banana", engine.findCorrection("bananna"))
    }

    @Test
    fun correctionRejectsKnownShortAndAlienWords() {
        val engine = engineWithPack()

        assertEquals(null, engine.findCorrection("the"))
        assertEquals(null, engine.findCorrection("hospital"))
        assertEquals(null, engine.findCorrection("am"))
        assertEquals(null, engine.findCorrection("th3"))
        assertEquals(null, engine.findCorrection("zzqq"))
        // Without any enabled pack there is nothing to correct into.
        assertEquals(null, SuggestionEngine().findCorrection("teh"))
    }

    @Test
    fun noEnabledLanguageMeansNoDictionaryCompletions() {
        val suggestions = SuggestionEngine().suggest("th", null)

        assertEquals(listOf("th"), suggestions)
    }

    @Test
    fun completionAlwaysPreservesTheTypedPrefix() {
        val prefix = "th"
        val suggestions = engineWithPack().suggest(prefix, null)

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
    fun removingAPersonalWordStopsSuggestingIt() {
        val engine = SuggestionEngine()
        engine.learn("novaboard")
        assertTrue(engine.suggest("nova", null).contains("novaboard"))

        engine.removePersonalWord("novaboard")

        assertTrue(engine.personalWords().isEmpty())
        assertFalse(engine.suggest("nova", null).contains("novaboard"))
        assertFalse(engine.isKnownWord("novaboard"))
    }

    @Test
    fun removingAWordThatIsAlsoInThePackKeepsThePackWord() {
        val engine = engineWithPack()
        engine.learn("coffee")
        assertTrue(engine.personalWords().containsKey("coffee"))

        engine.removePersonalWord("coffee")

        assertFalse(engine.personalWords().containsKey("coffee"))
        assertTrue(engine.isKnownWord("coffee"))
        assertTrue(engine.suggest("coff", null).contains("coffee"))
    }

    @Test
    fun restoringWordsWithoutALearnedWordForgetsIt() {
        val engine = SuggestionEngine()
        engine.learn("blorp")
        assertTrue(engine.isKnownWord("blorp"))

        engine.restorePersonalWords(mapOf("halo" to 10))

        assertFalse(engine.isKnownWord("blorp"))
        assertFalse(engine.suggest("blo", null).contains("blorp"))
        assertTrue(engine.isKnownWord("halo"))
    }

    @Test
    fun learnedPairsArePredictedInObservationOrder() {
        val engine = SuggestionEngine()
        engine.learnBigram("selamat", "pagi")
        engine.learnBigram("selamat", "pagi")
        engine.learnBigram("selamat", "makan")

        assertEquals(listOf("pagi", "makan"), engine.suggest("", "selamat"))
    }

    @Test
    fun learnedPairOutranksThePackBigram() {
        val engine = engineWithPack()
        engine.setBaseBigrams(mapOf("terima" to listOf("kasih", "jabatan")))
        engine.learnBigram("terima", "banyak")

        val predictions = engine.suggest("", "terima")

        assertEquals("banyak", predictions.first())
        assertTrue(predictions.contains("kasih"))
    }

    @Test
    fun restoringPairsTrimsToThePerPreviousCap() {
        val engine = SuggestionEngine()
        val nexts = (1..12).associate { "word$it" to it }

        engine.restorePersonalBigrams(mapOf("halo" to nexts))

        assertEquals(8, engine.personalBigrams().getValue("halo").size)
        assertEquals(12, engine.personalBigrams().getValue("halo")["word12"])
    }

    @Test
    fun removingAWordPurgesPairsInvolvingIt() {
        val engine = SuggestionEngine()
        engine.learnBigram("halo", "pagi")
        engine.learnBigram("pagi", "makan")

        engine.removePersonalWord("pagi")

        assertTrue(engine.personalBigrams().isEmpty())
    }

    @Test
    fun clearingLearnedDataAlsoClearsPairs() {
        val engine = SuggestionEngine()
        engine.learnBigram("halo", "pagi")

        engine.clearLearnedData()

        assertTrue(engine.personalBigrams().isEmpty())
    }

    @Test
    fun clearingLearnedDataRestoresTheBaseDictionary() {
        val engine = engineWithPack()
        engine.learn("novaboard")

        engine.clearLearnedData()

        assertFalse(engine.suggest("nova", null).contains("novaboard"))
        // No bigram table is loaded in this test, so predictions are the
        // pack's most frequent words.
        assertEquals(listOf("the", "am", "think"), engine.suggest("", "I"))
    }

    @Test
    fun dictionarySnapshotExposesPackAndLearnedWords() {
        val engine = engineWithPack()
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
    fun learnedWordsOutrankMoreFrequentDictionaryWords() {
        val engine = engineWithPack()
        // "the" is the highest-frequency pack word; a learned word must win for the prefix.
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
    fun packWordsCompleteFromTheirPrefixes() {
        val engine = engineWithPack()

        assertTrue(engine.suggest("hosp", null).contains("hospital"))
        assertTrue(engine.suggest("coff", null).contains("coffee"))
        assertTrue(engine.suggest("ban", null).contains("banana"))
    }

    @Test
    fun mergedPacksFormTheActiveDictionary() {
        val first = (1..100).associate { "alpha$it" to 50 }
        val second = (1..100).associate { "beta$it" to 60 }
        val engine = SuggestionEngine()

        engine.setBaseDictionaries(listOf(first, second))

        assertTrue(engine.dictionarySnapshot().size >= 150)
    }

    @Test
    fun strongestFrequencyWinsWhenPacksOverlap() {
        val engine = SuggestionEngine()

        engine.setBaseDictionaries(listOf(mapOf("halo" to 10), mapOf("halo" to 90)))

        assertEquals(90, engine.dictionarySnapshot()["halo"])
    }

    @Test
    fun blockedWordsAreNeverSuggestedLearnedOrGestured() {
        val engine = engineWithPack()
        engine.setBaseBigrams(mapOf("the" to listOf("coffee", "banana")))
        engine.setBlockedWords(setOf("coffee"))

        assertFalse(engine.suggest("coff", null).contains("coffee"))
        assertFalse(engine.suggest("", "the").contains("coffee"))
        assertFalse(engine.dictionarySnapshot().containsKey("coffee"))

        engine.learn("coffee")
        engine.learnBigram("the", "coffee")
        assertFalse(engine.isPersonalWord("coffee"))
        assertTrue(engine.personalBigrams().isEmpty())
    }

    @Test
    fun blockedWordsAreNotCorrectionsAndAreNeverCorrected() {
        val engine = SuggestionEngine()
        engine.setBaseDictionaries(listOf(mapOf("receive" to 90)))

        engine.setBlockedWords(setOf("receive"))
        assertEquals(null, engine.findCorrection("recieve"))

        engine.setBlockedWords(setOf("recieve"))
        assertEquals(null, engine.findCorrection("recieve"))
    }

    @Test
    fun autocorrectExceptionsAreNeverCorrected() {
        val engine = SuggestionEngine()
        engine.setBaseDictionaries(listOf(mapOf("receive" to 90)))
        assertEquals("receive", engine.findCorrection("recieve"))

        engine.setAutocorrectExceptions(setOf("recieve"))

        assertEquals(null, engine.findCorrection("recieve"))
    }
}
