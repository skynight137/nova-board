package com.novaboard.ime.suggestion

import com.novaboard.ime.typing.TypingController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SuggestionControllerTest {

    /** Records every platform effect the controller asks for, in order. */
    private class Harness {
        val typing = TypingController()
        var editorAvailable = true
        var incognito = false
        val effects = mutableListOf<String>()
        var rendered: List<String>? = null

        val controller =
            SuggestionController(
                typing = typing,
                editorAvailable = { editorAvailable },
                deleteSurroundingText = { count -> effects += "delete:$count" },
                commitText = { text -> effects += "commit:$text" },
                incognito = { incognito },
                render = { list ->
                    effects += "render"
                    rendered = list
                },
            )

        fun type(word: String) = word.forEach { typing.append(it.toString()) }
    }

    @Test
    fun refreshRendersEngineSuggestionsForCurrentWord() {
        val h = Harness()
        h.type("th")

        h.controller.refresh()

        val expected = SuggestionEngine().suggest("th", null)
        assertEquals(expected, h.rendered)
        assertTrue(h.rendered!!.isNotEmpty())
    }

    @Test
    fun pickDeletesCurrentWordCommitsPickAndRefreshes() {
        val h = Harness()
        h.type("helo")

        h.controller.pick("hello")

        assertEquals(listOf("delete:4", "commit:hello ", "render"), h.effects)
        assertEquals("hello", h.typing.previousWord)
        assertEquals(0, h.typing.currentWord.length)
    }

    @Test
    fun pickWithoutEditorOrWordDoesNothing() {
        val h = Harness()
        h.type("helo")

        h.controller.pick("")
        h.editorAvailable = false
        h.controller.pick("hello")

        assertTrue(h.effects.isEmpty())
        assertEquals("helo", h.typing.currentWord.toString())
    }

    @Test
    fun pickWithEmptyCurrentWordSkipsTheDelete() {
        val h = Harness()

        h.controller.pick("hello")

        assertEquals(listOf("commit:hello ", "render"), h.effects)
    }

    @Test
    fun commitPendingWordPromotesAndLearnsTheWord() {
        val h = Harness()
        h.type("zanzibar")

        h.controller.commitPendingWord()

        assertEquals("zanzibar", h.typing.previousWord)
        assertEquals(0, h.typing.currentWord.length)
        assertTrue(h.controller.dictionarySnapshot().containsKey("zanzibar"))
    }

    @Test
    fun commitPendingWordWithEmptyWordDoesNothing() {
        val h = Harness()

        h.controller.commitPendingWord()

        assertEquals(null, h.typing.previousWord)
        assertTrue(h.effects.isEmpty())
    }

    @Test
    fun incognitoSuppressesLearning() {
        val h = Harness()
        h.incognito = true
        h.type("zanzibar")

        h.controller.commitPendingWord()

        assertFalse(h.controller.dictionarySnapshot().containsKey("zanzibar"))
    }

    @Test
    fun clearLearnedDataForgetsLearnedWords() {
        val h = Harness()
        h.controller.learnIfAllowed("zanzibar")
        assertTrue(h.controller.dictionarySnapshot().containsKey("zanzibar"))

        h.controller.clearLearnedData()

        assertFalse(h.controller.dictionarySnapshot().containsKey("zanzibar"))
    }
}
