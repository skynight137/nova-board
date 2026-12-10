package com.novaboard.ime.clipboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClipboardChipPolicyTest {

    private fun textItem(id: Long, text: String, createdAtMs: Long) =
        ClipboardItem(id, ClipType.TEXT, text = text, createdAtMs = createdAtMs)

    @Test
    fun offersNewestFreshTextClip() {
        val now = 10_000_000L
        val items =
            listOf(
                textItem(1, "older", now - 60_000),
                textItem(2, "newer", now - 5_000),
                ClipboardItem(3, ClipType.IMAGE, imageUri = "content://x", createdAtMs = now),
            )

        assertEquals(2L, ClipboardChipPolicy.chipItem(items, now)?.id)
    }

    @Test
    fun staleBlankAndDismissedClipsAreNotOffered() {
        val now = 10_000_000L
        val stale = textItem(1, "stale", now - ClipboardChipPolicy.MAX_AGE_MS - 1)
        val blank = textItem(2, "   ", now)
        val fresh = textItem(3, "fresh", now - 1_000)

        assertNull(ClipboardChipPolicy.chipItem(listOf(stale), now))
        assertNull(ClipboardChipPolicy.chipItem(listOf(blank), now))
        assertNull(
            ClipboardChipPolicy.chipItem(
                listOf(fresh),
                now,
                dismissedId = 3,
                dismissedCreatedAtMs = now - 1_000,
            )
        )
        // A re-copy is a new entry (new id), so it is offered again.
        val recopied = textItem(4, "fresh", now)
        assertEquals(
            4L,
            ClipboardChipPolicy.chipItem(
                listOf(fresh, recopied),
                now,
                dismissedId = 3,
                dismissedCreatedAtMs = now - 1_000,
            )?.id,
        )
    }

    @Test
    fun previewCollapsesWhitespaceAndTruncates() {
        assertEquals("hello world", ClipboardChipPolicy.preview("  hello\n  world  "))
        val long = ClipboardChipPolicy.preview("abcdefghijklmnopqrstuvwxyz0123456789")
        assertEquals(ClipboardChipPolicy.PREVIEW_MAX_CHARS, long.length)
        assertEquals(true, long.endsWith("…"))
    }
}
