package com.novaboard.ime.editing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditingContractsTest {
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
    fun quickDeleteCountSplitsOnAnySymbol() {
        // Words are split at every non-alphanumeric character, so URLs and punctuation are
        // removed segment by segment rather than all at once.
        assertEquals(4, quickDeleteCount("https://some.com/path/path")) // last "path"
        assertEquals(3, quickDeleteCount("https://some.com")) // "com"
        assertEquals(8, quickDeleteCount("https://")) // "https://"
        assertEquals(1, quickDeleteCount("a/b")) // "b"
        assertEquals(2, quickDeleteCount("a/b/")) // "b/"
        assertEquals(1, quickDeleteCount("/b")) // "b"
        assertEquals(3, quickDeleteCount("foo,bar")) // "bar"
        assertEquals(4, quickDeleteCount("foo,")) // "foo,"
        assertEquals(7, quickDeleteCount("hello. ")) // "hello. "
        assertEquals(1, quickDeleteCount("192.168.1.1")) // "1"
        assertEquals(2, quickDeleteCount("192.168.1.")) // "1."
    }

    @Test
    fun quickDeleteCountKeepsApostrophesInsideWords() {
        // The apostrophe is word-internal (standard-editor behavior): contractions delete as one
        // word; a lone apostrophe run is still removed with the preceding word.
        assertEquals(5, quickDeleteCount("don't")) // "don't"
        assertEquals(5, quickDeleteCount("it's ")) // "it's "
        assertEquals(6, quickDeleteCount("don't ")) // "don't "
        assertEquals(1, quickDeleteCount("'")) // "'"
        assertEquals(2, quickDeleteCount("a'")) // "a'"
    }

    @Test
    fun quickDeleteUnitsTreatsConnectionDeleteAsSingleInstantEvent() {
        assertEquals(1, quickDeleteUnits(QuickDeleteResult.Deleted(5)))
        assertEquals(0, quickDeleteUnits(QuickDeleteResult.KeyBurst(0)))
        assertEquals(10, quickDeleteUnits(QuickDeleteResult.KeyBurst(10)))
        // A no-op (empty normal-editor field) removes nothing: zero events keeps the hold-repeat
        // from ticking forever on an empty field.
        assertEquals(0, quickDeleteUnits(QuickDeleteResult.Idle))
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

    @Test
    fun ownWordBoundaryCommitDoesNotWipeThePromotedPreviousWord() {
        // Space, punctuation, double-space period and Enter commits all move the
        // selection with an empty tracked word; the promoted previous word must
        // survive while the cursor still sits right after it.
        assertFalse(shouldResetTrackedTyping(5, 5, 6, 6, "", "hello ", "hello"))
        assertFalse(shouldResetTrackedTyping(5, 5, 6, 6, "", "hello, ", "hello"))
        assertFalse(shouldResetTrackedTyping(5, 5, 7, 7, "", "hello. ", "hello"))
        assertFalse(shouldResetTrackedTyping(5, 5, 6, 6, "", "hello\n", "hello"))
        // Backspace removing the separator again also keeps the context.
        assertFalse(shouldResetTrackedTyping(6, 6, 5, 5, "", "hello", "hello"))
        // Cursor moved somewhere unrelated: the tracked context is stale.
        assertTrue(shouldResetTrackedTyping(5, 5, 6, 6, "", "say world ", "hello"))
        // No promotion in flight: legacy behavior.
        assertTrue(shouldResetTrackedTyping(5, 5, 6, 6, "", "hello ", null))
    }
}
