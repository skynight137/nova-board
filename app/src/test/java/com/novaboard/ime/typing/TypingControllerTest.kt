package com.novaboard.ime.typing

import com.novaboard.ime.editing.BackspaceResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TypingControllerTest {
    @Test
    fun appendingAndConsumingPromotesPreviousWord() {
        val controller = TypingController()
        "hello".forEach { controller.append(it.toString()) }

        controller.consumeCurrentWord()

        assertEquals("hello", controller.previousWord)
        assertEquals(0, controller.currentWord.length)
    }

    @Test
    fun consumingAnEmptyWordLeavesPreviousWordUnchanged() {
        val controller = TypingController()
        "abc".forEach { controller.append(it.toString()) }
        controller.consumeCurrentWord() // promotes "abc" to previousWord

        controller.consumeCurrentWord() // now empty

        assertEquals("abc", controller.previousWord)
        assertEquals(0, controller.currentWord.length)
    }

    @Test
    fun advanceToPromotesPickedWordAndClearsCurrent() {
        val controller = TypingController()
        "hell".forEach { controller.append(it.toString()) }

        controller.advanceTo("hello")

        assertEquals("hello", controller.previousWord)
        assertEquals(0, controller.currentWord.length)
    }

    @Test
    fun advanceToEmptyWordDoesNotOverwritePrevious() {
        val controller = TypingController()
        "x".forEach { controller.append(it.toString()) }
        controller.advanceTo("hello") // previousWord becomes "hello"

        controller.advanceTo("") // empty word must not overwrite

        assertEquals("hello", controller.previousWord)
        assertEquals(0, controller.currentWord.length)
    }

    @Test
    fun deletedBackspaceShrinksCurrentWordByUnits() {
        val controller = TypingController()
        "cat".forEach { controller.append(it.toString()) }

        controller.applyBackspace(BackspaceResult.Deleted(2))

        assertEquals("c", controller.currentWord.toString())
    }

    @Test
    fun deletedBackspaceIsBoundedByCurrentWordLength() {
        val controller = TypingController()
        "ab".forEach { controller.append(it.toString()) }

        // Asking to delete more units than exist must not underflow the buffer.
        controller.applyBackspace(BackspaceResult.Deleted(10))

        assertEquals(0, controller.currentWord.length)
    }

    @Test
    fun keyDeletedBackspaceClearsCurrentWord() {
        val controller = TypingController()
        "word".forEach { controller.append(it.toString()) }

        controller.applyBackspace(BackspaceResult.KeyDeleted)

        assertEquals(0, controller.currentWord.length)
    }

    @Test
    fun idleBackspaceLeavesCurrentWordUntouched() {
        val controller = TypingController()
        "stay".forEach { controller.append(it.toString()) }

        controller.applyBackspace(BackspaceResult.Idle)

        assertEquals("stay", controller.currentWord.toString())
    }

    @Test
    fun resetClearsBothWords() {
        val controller = TypingController()
        "typed".forEach { controller.append(it.toString()) }
        controller.advanceTo("earlier") // sets previousWord

        controller.reset()

        assertEquals(0, controller.currentWord.length)
        assertEquals(null, controller.previousWord)
        assertTrue(controller.currentWord.isEmpty())
    }
}
