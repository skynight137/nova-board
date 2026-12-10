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
        var packs: List<Map<String, Int>> = emptyList()
        var autoCorrect = true
        var emojiOn = true
        var emoji: String? = null
        var spellOn = true
        var snippets: Map<String, String> = emptyMap()
        var userBlocked: Set<String> = emptySet()
        var offensive: Set<String> = emptySet()
        var offensiveOn = false
        var savedBlocked: Set<String>? = null
        var exceptions: Set<String> = emptySet()
        var savedExceptions: Set<String>? = null
        val misspelled = mutableListOf<Pair<String, String>>()
        val effects = mutableListOf<String>()
        var rendered: List<String>? = null

        val controller =
            SuggestionController(
                typing = typing,
                editorAvailable = { editorAvailable },
                deleteSurroundingText = { count -> effects += "delete:$count" },
                commitText = { text -> effects += "commit:$text" },
                incognito = { incognito },
                loadLanguagePacks = { packs },
                autoCorrectEnabled = { autoCorrect },
                emojiSuggestionsEnabled = { emojiOn },
                emojiForWord = { emoji },
                spellCheckEnabled = { spellOn },
                snippetFor = { snippets[it] },
                loadUserBlockedWords = { userBlocked },
                saveUserBlockedWords = { savedBlocked = it },
                loadOffensiveWords = { offensive },
                offensiveBlockingEnabled = { offensiveOn },
                loadAutocorrectExceptions = { exceptions },
                saveAutocorrectExceptions = { savedExceptions = it },
                markMisspelled = { w, s -> misspelled += w to s },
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
    fun finishWordCorrectsATypoInsteadOfLearningIt() {
        val h = Harness()
        h.packs = listOf(mapOf("the" to 100, "and" to 90))
        h.type("teh")

        h.controller.finishWord {
            h.effects += "commit: "
            " "
        }

        assertEquals(listOf("commit: ", "delete:4", "commit:the "), h.effects)
        assertEquals("the", h.typing.previousWord)
        assertFalse(h.controller.dictionarySnapshot().containsKey("teh"))
        assertTrue(h.controller.dictionarySnapshot().containsKey("the"))
    }

    @Test
    fun finishWordWithAutoCorrectOffLearnsTheTypedWord() {
        val h = Harness()
        h.packs = listOf(mapOf("the" to 100))
        h.autoCorrect = false
        h.type("teh")

        h.controller.finishWord {
            h.effects += "commit: "
            " "
        }

        assertEquals(listOf("commit: "), h.effects)
        assertEquals("teh", h.typing.previousWord)
    }

    @Test
    fun backspaceUndoRestoresTheOriginalWordAfterACorrection() {
        val h = Harness()
        h.packs = listOf(mapOf("the" to 100))
        h.type("teh")
        h.controller.finishWord {
            h.effects += "commit: "
            " "
        }

        assertTrue(h.controller.undoLastCorrection())

        assertEquals(
            listOf("commit: ", "delete:4", "commit:the ", "delete:4", "commit:teh "),
            h.effects,
        )
        assertEquals("teh", h.typing.previousWord)
        // A second backspace is a normal backspace again.
        assertFalse(h.controller.undoLastCorrection())
    }

    @Test
    fun undoIsUnavailableOnceNewCharactersAreTyped() {
        val h = Harness()
        h.packs = listOf(mapOf("the" to 100))
        h.type("teh")
        h.controller.finishWord {
            h.effects += "commit: "
            " "
        }
        h.type("x")

        assertFalse(h.controller.undoLastCorrection())
    }

    @Test
    fun refreshPrependsTheEmojiSuggestionForTheCurrentWord() {
        val h = Harness()
        h.emoji = "❤️"
        h.type("love")

        h.controller.refresh()

        assertEquals("❤️", h.rendered!!.first())
        assertTrue(h.rendered!!.contains("love"))
    }

    @Test
    fun refreshOmitsTheEmojiSuggestionWhenDisabled() {
        val h = Harness()
        h.emoji = "❤️"
        h.emojiOn = false
        h.type("love")

        h.controller.refresh()

        assertFalse(h.rendered!!.contains("❤️"))
    }

    @Test
    fun finishWordMarksAnUnknownWordAsMisspelled() {
        val h = Harness()
        h.packs = listOf(mapOf("the" to 100))
        h.autoCorrect = false
        h.type("blorp")

        h.controller.finishWord {
            h.effects += "commit: "
            " "
        }

        assertEquals(listOf("blorp" to " "), h.misspelled)
    }

    @Test
    fun finishWordDoesNotMarkKnownWordsOrWhenSpellCheckIsOff() {
        val known = Harness()
        known.packs = listOf(mapOf("the" to 100))
        known.autoCorrect = false
        known.type("the")
        known.controller.finishWord {
            known.effects += "commit: "
            " "
        }
        assertTrue(known.misspelled.isEmpty())

        val off = Harness()
        off.spellOn = false
        off.autoCorrect = false
        off.type("blorp")
        off.controller.finishWord {
            off.effects += "commit: "
            " "
        }
        assertTrue(off.misspelled.isEmpty())
    }

    @Test
    fun finishingASnippetCodeExpandsItInsteadOfLearningIt() {
        val h = Harness()
        h.snippets = mapOf("@@email" to "me@example.com")
        h.type("@@email")

        h.controller.finishWord {
            h.effects += "commit: "
            " "
        }

        assertEquals(listOf("delete:7", "commit:me@example.com", "commit: ", "render"), h.effects)
        assertEquals("me@example.com", h.typing.previousWord)
        assertFalse(h.controller.dictionarySnapshot().containsKey("@@email"))
    }

    @Test
    fun snippetLookupToleratesSentenceStartCapitalisation() {
        val h = Harness()
        h.snippets = mapOf("eml" to "me@example.com")
        h.type("Eml")

        h.controller.finishWord { " " }

        assertTrue(h.effects.contains("commit:me@example.com"))
        assertEquals("me@example.com", h.typing.previousWord)
    }

    @Test
    fun snippetsDoNotExpandWhileIncognito() {
        val h = Harness()
        h.snippets = mapOf("@@email" to "me@example.com")
        h.incognito = true
        h.type("@@email")

        h.controller.finishWord {
            h.effects += "commit: "
            " "
        }

        assertEquals(listOf("commit: "), h.effects)
    }

    @Test
    fun multiWordExpansionResumesTrackingFromItsLastWord() {
        val h = Harness()
        h.snippets = mapOf("@@addr" to "Jalan Merdeka 10")
        h.type("@@addr")

        h.controller.finishWord { " " }

        assertEquals("10", h.typing.previousWord)
    }

    @Test
    fun clearLearnedDataForgetsLearnedWords() {
        val h = Harness()
        h.controller.learnIfAllowed("zanzibar")
        assertTrue(h.controller.dictionarySnapshot().containsKey("zanzibar"))

        h.controller.clearLearnedData()

        assertFalse(h.controller.dictionarySnapshot().containsKey("zanzibar"))
    }

    @Test
    fun longPressOnLearnedWordDeletesIt() {
        val h = Harness()
        h.controller.learnIfAllowed("zebra")

        assertEquals(
            SuggestionController.LongPressAction.DELETE_LEARNED,
            h.controller.longPressActionFor("zebra"),
        )
        assertEquals(
            SuggestionController.LongPressAction.DELETE_LEARNED,
            h.controller.performLongPressAction("zebra"),
        )
        // No longer learned: a second long-press would block it instead.
        assertEquals(
            SuggestionController.LongPressAction.BLOCK,
            h.controller.longPressActionFor("zebra"),
        )
    }

    @Test
    fun longPressOnPackWordBlocksPersistsAndRerenders() {
        val h = Harness()
        h.packs = listOf(mapOf("coffee" to 39, "banana" to 38))
        h.type("coff")
        h.controller.refresh()
        assertTrue(h.rendered!!.contains("coffee"))

        assertEquals(
            SuggestionController.LongPressAction.BLOCK,
            h.controller.performLongPressAction("coffee"),
        )

        assertEquals(setOf("coffee"), h.savedBlocked)
        assertFalse(h.rendered!!.contains("coffee"))
    }

    @Test
    fun offensiveListAppliesOnlyWhileItsToggleIsOn() {
        val h = Harness()
        h.packs = listOf(mapOf("coffee" to 39, "banana" to 38))
        h.offensive = setOf("coffee")
        h.type("coff")

        h.controller.refresh()
        assertTrue(h.rendered!!.contains("coffee"))

        h.offensiveOn = true
        h.controller.reloadWordLists()
        h.controller.refresh()
        assertFalse(h.rendered!!.contains("coffee"))
    }

    @Test
    fun undoingACorrectionTeachesAnException() {
        val h = Harness()
        h.packs = listOf(mapOf("receive" to 90))
        h.type("recieve")
        h.controller.finishWord { " " }
        assertTrue(h.effects.contains("commit:receive "))

        assertTrue(h.controller.undoLastCorrection())
        assertEquals(setOf("recieve"), h.savedExceptions)

        // The same word is never corrected again.
        h.effects.clear()
        h.type("recieve")
        h.controller.finishWord { " " }
        assertFalse(h.effects.contains("commit:receive "))
    }

    @Test
    fun longPressIgnoresEmojiPhrasesAndBlanks() {
        val h = Harness()

        assertEquals(null, h.controller.longPressActionFor("❤️"))
        assertEquals(null, h.controller.longPressActionFor("two words"))
        assertEquals(null, h.controller.longPressActionFor(""))
    }
}
