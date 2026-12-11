package com.novaboard.ime.suggestion

import com.novaboard.ime.typing.TypingController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SuggestionPersistenceTest {

    private fun controller(
        store: MutableMap<String, Int>,
        saves: MutableList<Map<String, Int>>,
    ): SuggestionController =
        SuggestionController(
            typing = TypingController(),
            editorAvailable = { true },
            deleteSurroundingText = {},
            commitText = {},
            incognito = { false },
            render = {},
            loadPersonalWords = { store.toMap() },
            savePersonalWords = { words ->
                saves.add(words)
                store.clear()
                store.putAll(words)
            },
        )

    @Test
    fun constructionDoesNotLoadAndFirstUseLoadsOnce() {
        // Regression: the service constructs the controller before its context is attached,
        // so touching the store in init crashed the IME on startup.
        var loads = 0
        val controller =
            SuggestionController(
                typing = TypingController(),
                editorAvailable = { true },
                deleteSurroundingText = {},
                commitText = {},
                incognito = { false },
                render = {},
                loadPersonalWords = {
                    loads++
                    mapOf("selamat" to 40)
                },
                savePersonalWords = {},
            )

        assertEquals(0, loads)
        controller.dictionarySnapshot()
        assertEquals(1, loads)
        controller.refresh()
        assertEquals(1, loads)
    }

    @Test
    fun finishingTwoWordsPersistsTheirPair() {
        val typing = TypingController()
        val bigramSaves = mutableListOf<Map<String, Map<String, Int>>>()
        val controller =
            SuggestionController(
                typing = typing,
                editorAvailable = { true },
                deleteSurroundingText = {},
                commitText = {},
                incognito = { false },
                render = {},
                loadPersonalWords = { emptyMap() },
                savePersonalWords = {},
                loadPersonalBigrams = { emptyMap() },
                savePersonalBigrams = { bigramSaves.add(it) },
            )

        typing.append("selamat")
        controller.commitPendingWord()
        typing.append("pagi")
        controller.commitPendingWord()

        assertEquals(mapOf("selamat" to mapOf("pagi" to 1)), bigramSaves.last())
    }

    @Test
    fun gestureBoostsCombinePackRankAndPersonalCounts() {
        val typing = TypingController()
        val controller =
            SuggestionController(
                typing = typing,
                editorAvailable = { true },
                deleteSurroundingText = {},
                commitText = {},
                incognito = { false },
                render = {},
                loadPersonalWords = { emptyMap() },
                savePersonalWords = {},
                loadPersonalBigrams = { emptyMap() },
                savePersonalBigrams = {},
                loadLanguageBigrams = { mapOf("selamat" to listOf("kasih", "pagi")) },
            )

        typing.append("selamat")
        controller.commitPendingWord()
        typing.append("pagi")
        controller.commitPendingWord()
        typing.append("selamat")
        controller.commitPendingWord()

        // Previous word is "selamat": pack rank gives kasih 30 and pagi 24; the learned
        // pair selamat->pagi (+20) lifts pagi above kasih.
        val boosts = controller.gestureContextBoosts()
        assertEquals(30, boosts["kasih"])
        assertEquals(24 + 20, boosts["pagi"])
    }

    @Test
    fun gestureBoostsEmptyWithoutPreviousWord() {
        val controller =
            SuggestionController(
                typing = TypingController(),
                editorAvailable = { true },
                deleteSurroundingText = {},
                commitText = {},
                incognito = { false },
                render = {},
                loadLanguageBigrams = { mapOf("selamat" to listOf("pagi")) },
            )

        assertTrue(controller.gestureContextBoosts().isEmpty())
    }

    @Test
    fun pairLearningRespectsTheToggleAndIncognito() {
        fun run(enabled: Boolean, incognito: Boolean): List<Map<String, Map<String, Int>>> {
            val typing = TypingController()
            val saves = mutableListOf<Map<String, Map<String, Int>>>()
            val controller =
                SuggestionController(
                    typing = typing,
                    editorAvailable = { true },
                    deleteSurroundingText = {},
                    commitText = {},
                    incognito = { incognito },
                    render = {},
                    loadPersonalWords = { emptyMap() },
                    savePersonalWords = {},
                    loadPersonalBigrams = { emptyMap() },
                    savePersonalBigrams = { saves.add(it) },
                    personalBigramLearningEnabled = { enabled },
                )
            typing.append("selamat")
            controller.commitPendingWord()
            typing.append("pagi")
            controller.commitPendingWord()
            return saves
        }

        assertTrue(run(enabled = false, incognito = false).isEmpty())
        assertTrue(run(enabled = true, incognito = true).isEmpty())
        assertTrue(run(enabled = true, incognito = false).isNotEmpty())
    }

    @Test
    fun removingAPersonalWordPersistsTheRemoval() {
        val store = mutableMapOf("selamat" to 40, "pagi" to 10)
        val saves = mutableListOf<Map<String, Int>>()
        val controller = controller(store, saves)

        controller.removePersonalWord("selamat")

        assertEquals(mapOf("pagi" to 10), store)
        assertEquals(mapOf("pagi" to 10), saves.last())
        assertFalse(controller.dictionarySnapshot().containsKey("selamat"))
    }

    @Test
    fun learningPersistsPersonalWords() {
        val store = mutableMapOf<String, Int>()
        val saves = mutableListOf<Map<String, Int>>()
        val controller = controller(store, saves)

        controller.learnIfAllowed("halo")

        assertTrue(saves.isNotEmpty())
        assertEquals(5, store["halo"])
    }

    @Test
    fun startupRestoresPersistedWords() {
        val store = mutableMapOf("selamat" to 40)
        val controller = controller(store, mutableListOf())

        assertEquals(40, controller.dictionarySnapshot()["selamat"])
    }

    @Test
    fun reloadPicksUpExternallyReplacedWords() {
        val store = mutableMapOf<String, Int>()
        val controller = controller(store, mutableListOf())

        store["impor"] = 30
        controller.reloadPersonalWords()

        assertEquals(30, controller.dictionarySnapshot()["impor"])
    }

    @Test
    fun clearingAlsoClearsTheStore() {
        val store = mutableMapOf<String, Int>()
        val saves = mutableListOf<Map<String, Int>>()
        val controller = controller(store, saves)
        controller.learnIfAllowed("halo")

        controller.clearLearnedData()

        assertEquals(emptyMap<String, Int>(), saves.last())
        assertTrue(store.isEmpty())
    }

    @Test
    fun learnsAreBatchedUntilFlush() {
        val store = mutableMapOf<String, Int>()
        val saves = mutableListOf<Map<String, Int>>()
        val scheduled = mutableListOf<() -> Unit>()
        val controller =
            SuggestionController(
                typing = TypingController(),
                editorAvailable = { true },
                deleteSurroundingText = {},
                commitText = {},
                incognito = { false },
                render = {},
                loadPersonalWords = { store.toMap() },
                savePersonalWords = { words ->
                    saves.add(words)
                    store.clear()
                    store.putAll(words)
                },
                postDelayed = { _, action -> scheduled.add(action) },
            )

        controller.learnIfAllowed("halo")
        controller.learnIfAllowed("dunia")

        // Nothing persisted yet, and only one flush was scheduled for both.
        assertTrue(saves.isEmpty())
        assertEquals(1, scheduled.size)

        scheduled.single().invoke()

        assertEquals(1, saves.size)
        assertEquals(setOf("halo", "dunia"), store.keys)
    }

    @Test
    fun unlimitedLimitKeepsEveryLearnedWord() {
        val engine = SuggestionEngine()
        engine.personalMaxSize = 0

        repeat(3000) { engine.learn("kata$it") }

        assertEquals(3000, engine.personalWords().size)
    }

    @Test
    fun shrinkingTheLimitTrimsLeastFrequentWords() {
        val engine = SuggestionEngine()
        engine.personalMaxSize = 0
        engine.restorePersonalWords(mapOf("sering" to 100, "jarang" to 5, "sedang" to 50))

        engine.personalMaxSize = 2

        assertEquals(setOf("sering", "sedang"), engine.personalWords().keys)
    }

    @Test
    fun restoreRespectsTheUserLimit() {
        val engine = SuggestionEngine()
        engine.personalMaxSize = 2

        engine.restorePersonalWords(mapOf("sering" to 100, "jarang" to 5, "sedang" to 50))

        assertEquals(setOf("sering", "sedang"), engine.personalWords().keys)
    }

    @Test
    fun engineRestoreFiltersInvalidEntries() {
        val engine = SuggestionEngine()

        engine.restorePersonalWords(mapOf("baik" to 10, "x" to 5, "nol" to 0))

        assertEquals(mapOf("baik" to 10), engine.personalWords())
    }
}
