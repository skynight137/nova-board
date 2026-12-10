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
    fun engineRestoreFiltersInvalidEntries() {
        val engine = SuggestionEngine()

        engine.restorePersonalWords(mapOf("baik" to 10, "x" to 5, "nol" to 0))

        assertEquals(mapOf("baik" to 10), engine.personalWords())
    }
}
