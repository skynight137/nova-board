package com.novaboard.ime.editing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditingContractsTest {
    @Test
    fun previousWordDeletionIncludesWhitespaceAndWord() {
        assertEquals(6, previousWordDeletionCount("hello "))
        assertEquals(5, previousWordDeletionCount("hello world"))
        assertEquals(5, previousWordDeletionCount("  hello"))
        assertEquals(5, previousWordDeletionCount("hello   world"))
        assertEquals(0, previousWordDeletionCount(""))
    }

    @Test
    fun previousWordDeletionHandlesPunctuationAndUnicode() {
        assertEquals(5, previousWordDeletionCount("hi!!!"))
        assertEquals(6, previousWordDeletionCount("hello, world!"))
        assertEquals("こんにちは".length, previousWordDeletionCount("こんにちは"))
        assertEquals("😀".length, previousWordDeletionCount("😀"))
        assertEquals("😀".length, previousWordDeletionCount("x 😀"))
    }

    @Test
    fun previousCodePointDeletionRemovesBothSurrogateUnitsForEmoji() {
        assertEquals(0, previousCodePointDeletionCount(""))
        assertEquals(1, previousCodePointDeletionCount("a"))
        assertEquals(2, previousCodePointDeletionCount("😀"))
        assertEquals(2, previousCodePointDeletionCount("a😀"))
    }

    @Test
    fun quickDeleteCountHandlesWordThenWhitespaceAndEmptyBuffer() {
        assertEquals(0, quickDeleteCount(""))
        assertEquals(3, quickDeleteCount("   "))
        assertEquals(6, quickDeleteCount("hello "))
        assertEquals(6, quickDeleteCount("hello world "))
        assertEquals(3, quickDeleteCount("abc"))
    }

    @Test
    fun quickDeleteCountSplitsOnPathSeparator() {
        // URLs are removed segment by segment rather than all at once.
        assertEquals(4, quickDeleteCount("https://some.com/path/path")) // last "path"
        assertEquals(5, quickDeleteCount("https://some.com/path/")) // "path/" (trailing slash)
        assertEquals(8, quickDeleteCount("https://some.com")) // "some.com"
        assertEquals(8, quickDeleteCount("https://")) // "https://"
        assertEquals(1, quickDeleteCount("a/b")) // "b"
        assertEquals(2, quickDeleteCount("a/b/")) // "b/"
        assertEquals(1, quickDeleteCount("/b")) // "b"
    }

    @Test
    fun quickDeleteUnitsTreatsConnectionDeleteAsSingleInstantEvent() {
        assertEquals(1, quickDeleteUnits(QuickDeleteResult.Deleted(5)))
        assertEquals(0, quickDeleteUnits(QuickDeleteResult.KeyBurst(0)))
        assertEquals(10, quickDeleteUnits(QuickDeleteResult.KeyBurst(10)))
    }

    @Test
    fun staleSessionOrRecognizerResultsAreRejected() {
        assertTrue(acceptsInputSessionResult(4L, 4L, 9L, 9L))
        assertFalse(acceptsInputSessionResult(3L, 4L, 9L, 9L))
        assertFalse(acceptsInputSessionResult(4L, 4L, 8L, 9L))
    }

    @Test
    fun selectionChangeOnlyResetsTrackedTypingWhenItNoLongerOwnsTheCursor() {
        assertFalse(shouldResetTrackedTyping(2, 2, 3, 3, "hello", "say hello"))
        assertTrue(shouldResetTrackedTyping(2, 2, 3, 3, "hello", "say world"))
        assertFalse(shouldResetTrackedTyping(2, 2, 2, 2, "hello", "say world"))
    }
}